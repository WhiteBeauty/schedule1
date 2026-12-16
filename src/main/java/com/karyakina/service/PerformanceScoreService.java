package com.karyakina.service;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskQualityReview;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskWorkPeriod;
import com.karyakina.dto.PerformanceScore;
import com.karyakina.dto.PerformanceTaskScore;
import java.util.Comparator;
import java.util.HashSet;
import com.karyakina.repository.OperatorShiftRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.TaskQualityReviewRepository;
import com.karyakina.repository.TaskWorkPeriodRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class PerformanceScoreService {
    private final OperatorShiftRepository shifts;
    private final TaskWorkPeriodRepository periods;
    private final TaskQualityReviewRepository reviews;
    private final SupportTaskRepository tasks;
    private final Clock clock;
    private final com.karyakina.repository.UserRepository users;
    private final SettingsService settings;

    public PerformanceScoreService(OperatorShiftRepository shifts,
                                   TaskWorkPeriodRepository periods, TaskQualityReviewRepository reviews,
                                   SupportTaskRepository tasks, Clock clock, SettingsService settings, com.karyakina.repository.UserRepository users) {
        this.users=users;
        this.shifts = shifts;
        this.periods = periods;
        this.reviews = reviews;
        this.tasks = tasks;
        this.clock = clock;
        this.settings=settings;
    }

    public PerformanceScore compute(Long operatorId, List<SupportTask> completed) {
        return computeWithin(operatorId, completed, null);
    }

    /** Для предложения допуска используется явное окно последних подтверждённых смен. */
    public PerformanceScore computeWithin(
        Long operatorId, List<SupportTask> completed, LocalDateTime windowStart) {
        LocalDateTime now = LocalDateTime.now(clock);
        var workDays =
            shifts.findAllByOperatorIdOrderByWorkDateDesc(operatorId)
                .stream()
                .filter(shift -> shift.getStatus() == OperatorShift.Status.PRESENT)
                .filter(
                    shift -> windowStart == null || !shift.getWorkDate().isBefore(windowStart.toLocalDate()))
                .filter(shift -> shift.getWorkDate().atTime(shift.getStartsAt()).isBefore(now))
                .toList();
        var reset=users.findById(operatorId).map(com.karyakina.domain.User::getPerformanceResetAt).orElse(null);
        var work = new ArrayList<>(periods.findAllByOperatorId(operatorId));
        if(reset!=null)work.removeIf(period->period.getStartedAt().isBefore(reset));
        // Подтверждённый дубль не является второй работой и не влияет на оценку.
        var duplicateIds = tasks.findAllById(work.stream().map(TaskWorkPeriod::getTaskId).toList())
                               .stream()
                               .filter(task -> task.getStatus() == TaskStatus.DUPLICATE)
                               .map(SupportTask::getId)
                               .collect(Collectors.toSet());
        work.removeIf(period -> duplicateIds.contains(period.getTaskId()));
        if (windowStart != null)
            work.removeIf(period -> period.getEndedAt() != null && period.getEndedAt().isBefore(windowStart));
        var tracked = work.stream().map(TaskWorkPeriod::getTaskId).collect(Collectors.toSet());
        var active = tasks.findAllByOperatorIdAndStatus(operatorId, TaskStatus.ASSIGNED);
        for (SupportTask task : active) {
            if(reset!=null && (task.getClaimedAt()==null || task.getClaimedAt().isBefore(reset)))continue;
            if (!tracked.contains(task.getId()) && task.getEndTime() != null) {
                work.add(legacyPeriod(task, false));
            }
        }
        for (SupportTask task : completed) {
            if(reset!=null && (task.getClaimedAt()==null || task.getClaimedAt().isBefore(reset)))continue;
            if (!tracked.contains(task.getId()) && task.getEndTime() != null
                && task.getCompletedAt() != null) {
                work.add(legacyPeriod(task, true));
            }
        }

        var recentWorkDays = workDays.stream()
                                 .filter(shift
                                     -> work.stream().anyMatch(period
                                         -> overlaps(shift, period.getStartedAt(),
                                             period.getEndedAt() == null ? now : period.getEndedAt())))
                                 .limit(20)
                                 .toList();
        LocalDateTime cutoff = windowStart != null ? windowStart
            : recentWorkDays.size() == 20          ? recentWorkDays.getLast().getWorkDate().atStartOfDay()
                                                   : LocalDateTime.MIN;

        // Несколько периодов у одного исполнителя дают одну оценку срока на заявку.
        Map<Long, Double> lateHours = new HashMap<>();
        var workByTask = work.stream().collect(Collectors.groupingBy(TaskWorkPeriod::getTaskId));
        for (var entry : workByTask.entrySet()) {
            var relevant = entry.getValue().stream().anyMatch(period -> {
                LocalDateTime end = period.getEndedAt();
                if (end == null) {
                    return workingHours(workDays, later(period.getStartedAt(), period.getDueAt()), now) > 0;
                }
                return !end.isBefore(cutoff) && (period.isCompleted() || end.isAfter(period.getDueAt()))
                    && workDays.stream().anyMatch(day -> overlaps(day, period.getStartedAt(), end));
            });
            if (relevant) {
                double hours =
                    entry.getValue()
                        .stream()
                        .mapToDouble(period
                            -> workingHours(workDays, later(period.getStartedAt(), period.getDueAt()),
                                period.getEndedAt() == null ? now : period.getEndedAt()))
                        .sum();
                lateHours.put(entry.getKey(), hours);
            }
        }

        Map<Long, LocalDateTime> closingTimes = new HashMap<>();
        for (SupportTask task : completed) {
            if(reset!=null && (task.getClaimedAt()==null || task.getClaimedAt().isBefore(reset)))continue;
            if (task.getCompletedAt() != null) {
                closingTimes.put(task.getId(), task.getCompletedAt());
            }
        }
        for (TaskWorkPeriod period : work) {
            if (period.isCompleted() && period.getEndedAt() != null) {
                closingTimes.merge(period.getTaskId(), period.getEndedAt(), PerformanceScoreService::later);
            }
        }
        var completedIds = closingTimes.keySet();
        Map<Long, TaskQualityReview> decisions = reviews.findAllById(completedIds).stream()
                .collect(Collectors.toMap(TaskQualityReview::getTaskId, review -> review));
        Map<Long, Double> qualityResults = new HashMap<>();
        Map<Long, String> qualityStatuses = new HashMap<>();
        for (var closing : closingTimes.entrySet()) {
            TaskQualityReview review = decisions.get(closing.getKey());
            if (review != null && review.getEvaluatedOperatorId() != null
                    && !operatorId.equals(review.getEvaluatedOperatorId())) {
                review = null;
            }
            LocalDateTime maturity = review == null ? configuredQualityMaturity(closing.getValue()) : review.getReviewedAt();
            if (review != null && review.getReviewedAt() != null && maturity != null) {
                maturity = later(maturity, review.getReviewedAt());
            }
            if (maturity == null || maturity.isAfter(now)) {
                qualityStatuses.put(closing.getKey(), review != null && review.getOperatorFault() == null
                        ? "Ожидает решения по переделке" : "Ожидает " + settings.getQualityWaitDays() + " рабочих дней после закрытия");
                continue;
            }
            if (maturity.isBefore(cutoff)) {
                qualityStatuses.put(closing.getKey(), "За пределами окна оценки");
                continue;
            }
            boolean passed = review == null || !Boolean.TRUE.equals(review.getOperatorFault());
            qualityResults.put(closing.getKey(), passed ? 1.0 : 0.0);
            qualityStatuses.put(closing.getKey(), passed ? "Качество зачтено" : "Подтверждена переделка по вине исполнителя");
        }

        var ids = new HashSet<>(lateHours.keySet());
        ids.addAll(closingTimes.keySet());
        var visibleTasks = tasks.findAllById(ids).stream().collect(Collectors.toMap(SupportTask::getId, task -> task));
        List<PerformanceTaskScore> details = ids.stream().map(id -> {
            SupportTask task = visibleTasks.get(id);
            Double hours = lateHours.get(id);
            TaskWorkPeriod firstPeriod = workByTask.getOrDefault(id, List.of()).stream()
                    .min(Comparator.comparing(TaskWorkPeriod::getStartedAt)).orElse(null);
            boolean captured = firstPeriod != null && firstPeriod.getPriorityAtAssignment() != null
                    && firstPeriod.getMaxPriorityAtAssignment() != null;
            Integer priority = captured ? firstPeriod.getPriorityAtAssignment() : task != null ? task.getPriority() : null;
            int maximum = captured ? firstPeriod.getMaxPriorityAtAssignment() : 7;
            double weight = priority != null ? PerformanceScore.priorityWeight(priority, maximum) : 1;
            return new PerformanceTaskScore(id, task != null ? task.getNumber() : null,
                    task != null ? task.getTitle() : "Заявка недоступна", task != null,
                    task != null && (task.getStatus() == TaskStatus.UNASSIGNED
                            || (task.getOperator() != null && operatorId.equals(task.getOperator().getId()))
                            || (task.getAddressedTo() != null && operatorId.equals(task.getAddressedTo().getId()))
                            || (task.getCreatedBy() != null && operatorId.equals(task.getCreatedBy().getId()))),
                    priority, maximum, weight, captured, hours,
                    hours != null ? PerformanceScore.deadlineScore(hours) : null, qualityResults.get(id),
                    qualityStatuses.getOrDefault(id, "Этот исполнитель не закрывал заявку"));
        }).sorted(Comparator.comparing(PerformanceTaskScore::number, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(PerformanceTaskScore::taskId)).toList();
        var deadlineDetails = details.stream().filter(detail -> detail.deadlineScore() != null).toList();
        var qualityDetails = details.stream().filter(detail -> detail.qualityScore() != null).toList();
        var score = PerformanceScore.calculateWeighted(deadlineDetails.size(),
                deadlineDetails.stream().mapToDouble(detail -> detail.weight() * detail.deadlineScore()).sum(),
                deadlineDetails.stream().mapToDouble(PerformanceTaskScore::weight).sum(),
                qualityDetails.size(),
                qualityDetails.stream().mapToDouble(detail -> detail.weight() * detail.qualityScore()).sum(),
                qualityDetails.stream().mapToDouble(PerformanceTaskScore::weight).sum());
        return new PerformanceScore(score.deadlines(), score.quality(), score.deadlineCount(), score.qualityCount(),
                score.coefficient(), details);
    }

    private static TaskWorkPeriod legacyPeriod(SupportTask task, boolean completed) {
        return new TaskWorkPeriod(task.getId(), task.getOperator().getId(),
                task.getClaimedAt() != null ? task.getClaimedAt() : task.getStartTime(),
                task.getCompletionDeadline(), completed ? task.getCompletedAt() : null, completed);
    }

    private static boolean overlaps(OperatorShift shift, LocalDateTime from, LocalDateTime to) {
        return from.isBefore(shift.getWorkDate().atTime(shift.getEndsAt()))
                && !to.isBefore(shift.getWorkDate().atTime(shift.getStartsAt()));
    }

    private static double workingHours(List<OperatorShift> shifts, LocalDateTime from, LocalDateTime to) {
        if (!from.isBefore(to)) {
            return 0;
        }
        return shifts.stream().mapToDouble(shift -> {
            LocalDateTime start = later(from, shift.getWorkDate().atTime(shift.getStartsAt()));
            LocalDateTime end = shift.getWorkDate().atTime(shift.getEndsAt());
            if (to.isBefore(end)) {
                end = to;
            }
            return start.isBefore(end) ? Duration.between(start, end).toSeconds() / 3600.0 : 0;
        }).sum();
    }

    private static LocalDateTime later(LocalDateTime first, LocalDateTime second) {
        return first.isAfter(second) ? first : second;
    }

    public LocalDateTime configuredQualityMaturity(LocalDateTime completedAt){return qualityMaturity(completedAt,settings.getQualityWaitDays());}
    private static LocalDateTime qualityMaturity(LocalDateTime completedAt,int days){
        var result=completedAt;
        for(int count=0;count<days;){result=result.plusDays(1);if(WorkCalendar.isWorkingDay(result))count++;}
        return result;
    }
    static LocalDateTime qualityMaturity(LocalDateTime completedAt) {
        LocalDateTime day = completedAt;
        for (int workDays = 0; workDays < 5; ) {
            day = day.plusDays(1);
            if (WorkCalendar.isWorkingDay(day)) {
                workDays++;
            }
        }
        return day;
    }
}
