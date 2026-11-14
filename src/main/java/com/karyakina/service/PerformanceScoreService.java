package com.karyakina.service;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskOffer;
import com.karyakina.domain.TaskQualityReview;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskWorkPeriod;
import com.karyakina.dto.PerformanceScore;
import com.karyakina.repository.OperatorShiftRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.TaskOfferRepository;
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
    private final TaskOfferRepository offers;
    private final TaskWorkPeriodRepository periods;
    private final TaskQualityReviewRepository reviews;
    private final SupportTaskRepository tasks;
    private final Clock clock;

    public PerformanceScoreService(OperatorShiftRepository shifts, TaskOfferRepository offers,
                                   TaskWorkPeriodRepository periods, TaskQualityReviewRepository reviews,
                                   SupportTaskRepository tasks, Clock clock) {
        this.shifts = shifts;
        this.offers = offers;
        this.periods = periods;
        this.reviews = reviews;
        this.tasks = tasks;
        this.clock = clock;
    }

    public PerformanceScore compute(Long operatorId, List<SupportTask> completed) {
        LocalDateTime now = LocalDateTime.now(clock);
        var workDays = shifts.findAllByOperatorIdOrderByWorkDateDesc(operatorId).stream()
                .filter(shift -> shift.getStatus() == OperatorShift.Status.PRESENT)
                .filter(shift -> shift.getWorkDate().atTime(shift.getStartsAt()).isBefore(now))
                .toList();
        var shiftByDate = workDays.stream().collect(Collectors.toMap(OperatorShift::getWorkDate, shift -> shift));
        var eligibleOffers = offers.findAllByOperatorIdOrderByOfferedAtDesc(operatorId).stream()
                .filter(offer -> eligible(offer, shiftByDate, now))
                .toList();
        var work = new ArrayList<>(periods.findAllByOperatorId(operatorId));
        var tracked = work.stream().map(TaskWorkPeriod::getTaskId).collect(Collectors.toSet());
        var active = tasks.findAllByOperatorIdAndStatus(operatorId, TaskStatus.ASSIGNED);
        for (SupportTask task : active) {
            if (!tracked.contains(task.getId()) && task.getEndTime() != null) {
                work.add(legacyPeriod(task, false));
            }
        }
        for (SupportTask task : completed) {
            if (!tracked.contains(task.getId()) && task.getEndTime() != null && task.getCompletedAt() != null) {
                work.add(legacyPeriod(task, true));
            }
        }

        var offerDays = eligibleOffers.stream().map(offer -> offer.getOfferedAt().toLocalDate())
                .collect(Collectors.toSet());
        var recentWorkDays = workDays.stream()
                .filter(shift -> offerDays.contains(shift.getWorkDate()) || work.stream().anyMatch(period ->
                        overlaps(shift, period.getStartedAt(), period.getEndedAt() == null ? now : period.getEndedAt())))
                .limit(20)
                .toList();
        LocalDateTime cutoff = recentWorkDays.size() == 20
                ? recentWorkDays.getLast().getWorkDate().atStartOfDay() : LocalDateTime.MIN;

        var recentOffers = eligibleOffers.stream().filter(offer -> !offer.getOfferedAt().isBefore(cutoff))
                .filter(offer -> offer.getAcceptedAt() != null || offer.getDeclinedAt() != null
                        || !offer.getAnswerBy().isAfter(now)).toList();
        long accepted = recentOffers.stream().filter(offer -> offer.getAcceptedAt() != null
                && !offer.getAcceptedAt().isAfter(offer.getAnswerBy()) && offer.getDeclinedAt() == null).count();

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
                double hours = entry.getValue().stream().mapToDouble(period -> workingHours(workDays,
                        later(period.getStartedAt(), period.getDueAt()),
                        period.getEndedAt() == null ? now : period.getEndedAt())).sum();
                lateHours.put(entry.getKey(), hours);
            }
        }

        Map<Long, LocalDateTime> closingTimes = new HashMap<>();
        for (SupportTask task : completed) {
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
        int qualityCount = 0;
        int correct = 0;
        for (var closing : closingTimes.entrySet()) {
            TaskQualityReview review = decisions.get(closing.getKey());
            LocalDateTime maturity = review == null || Boolean.FALSE.equals(review.getOperatorFault())
                    ? qualityMaturity(closing.getValue()) : review.getReviewedAt();
            if (review != null && review.getReviewedAt() != null && maturity != null) {
                maturity = later(maturity, review.getReviewedAt());
            }
            if (maturity == null || maturity.isAfter(now) || maturity.isBefore(cutoff)) {
                continue;
            }
            qualityCount++;
            if (review == null || !Boolean.TRUE.equals(review.getOperatorFault())) {
                correct++;
            }
        }

        return PerformanceScore.calculate(lateHours.size(),
                lateHours.values().stream().mapToDouble(PerformanceScore::deadlineScore).sum(),
                recentOffers.size(), accepted, qualityCount, correct);
    }

    private static boolean eligible(TaskOffer offer, Map<LocalDate, OperatorShift> shifts, LocalDateTime now) {
        OperatorShift shift = shifts.get(offer.getOfferedAt().toLocalDate());
        return shift != null && !offer.getOfferedAt().toLocalTime().isBefore(shift.getStartsAt())
                && !offer.getAnswerBy().isAfter(shift.getWorkDate().atTime(shift.getEndsAt()))
                && offer.getExcusedAt() == null && !offer.getOfferedAt().isAfter(now);
    }

    private static TaskWorkPeriod legacyPeriod(SupportTask task, boolean completed) {
        return new TaskWorkPeriod(task.getId(), task.getOperator().getId(),
                task.getClaimedAt() != null ? task.getClaimedAt() : task.getStartTime(),
                task.getEndTime(), completed ? task.getCompletedAt() : null, completed);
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
