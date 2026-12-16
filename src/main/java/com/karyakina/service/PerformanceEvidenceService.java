package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class PerformanceEvidenceService {
    private final OperatorShiftRepository shifts;
    private final OperatorResponsibilityClock responsibility;
    private final TaskWorkPeriodRepository periods;
    private final TaskQualityReviewRepository reviews;
    private final UserRepository users;
    private final SupportTaskRepository tasks;
    private final Clock clock;
    private final NotificationService notifications;
    private final PerformanceAdjustmentService adjustments;

    public PerformanceEvidenceService(OperatorShiftRepository shifts, TaskWorkPeriodRepository periods,
        TaskQualityReviewRepository reviews, UserRepository users, SupportTaskRepository tasks, Clock clock,
        NotificationService notifications, PerformanceAdjustmentService adjustments,
        OperatorResponsibilityClock responsibility) {
        this.responsibility = responsibility;
        this.shifts = shifts;
        this.periods = periods;
        this.reviews = reviews;
        this.users = users;
        this.tasks = tasks;
        this.clock = clock;
        this.notifications = notifications;
        this.adjustments = adjustments;
    }

    @Transactional(readOnly = true)
    public List<OperatorShift> shiftsFor(Long operatorId) {
        return shifts.findAllByOperatorIdOrderByWorkDateDesc(operatorId);
    }

    @Transactional(readOnly = true)
    public List<TaskQualityReview> pendingReviews() {
        return reviews.findAllByOperatorFaultIsNullOrderByRequestedAtAsc();
    }

    @Transactional(readOnly = true)
    public TaskQualityReview reviewFor(Long taskId) {
        return reviews.findById(taskId).orElse(null);
    }

    public void setShift(
        Long operatorId, LocalDate date, OperatorShift.Status status, LocalTime start, LocalTime end) {
        lockOperator(operatorId);
        if (start != null) {
            start = start.withNano(0);
        }
        if (end != null) {
            end = end.withNano(0);
        }
        if (status == OperatorShift.Status.PRESENT
            && (start == null || end == null || !start.isBefore(end))) {
            throw new IllegalArgumentException("Укажите начало и конец смены в пределах одного дня");
        }
        OperatorShift shift = shifts.findByOperatorIdAndWorkDate(operatorId, date)
                                  .orElseGet(() -> new OperatorShift(operatorId, date));
        shift.update(status, status == OperatorShift.Status.PRESENT ? start : null,
            status == OperatorShift.Status.PRESENT ? end : null);
        shifts.save(shift);
    }

    @Transactional(readOnly = true)
    public String absenceWarning(Long operatorId) {
        return shifts.findByOperatorIdAndWorkDate(operatorId, LocalDate.now(clock))
            .filter(shift
                -> shift.getStatus() == OperatorShift.Status.VACATION
                    || shift.getStatus() == OperatorShift.Status.SICK)
            .map(shift
                -> "У оператора отмечен " + shift.getStatus().getLabel().toLowerCase()
                    + ". Заявка будет взята в работу во время отсутствия.")
            .orElse(null);
    }

    @Transactional(readOnly = true)
    public LocalDateTime personalDeadlineFor(Long taskId) {
        return periods.findByTaskIdAndEndedAtIsNull(taskId)
            .map(TaskWorkPeriod::getPersonalDueAt)
            .orElse(null);
    }

    public void onAssigned(SupportTask task, LocalDateTime now) {
        if (task.getOperator() != null && task.getEndTime() != null
            && periods.findByTaskIdAndEndedAtIsNull(task.getId()).isEmpty()) {
            var period = new TaskWorkPeriod(task.getId(), task.getOperator().getId(), now,
                task.getCompletionDeadline(), null, false, task.getPriority(),
                task.getOperator().getMaxPriority());
            period.setPersonalDueAt(responsibility.deadline(task, now));
            periods.save(period);
        }
    }

    public void reviseActiveDeadline(SupportTask task) {
        if (task.getStatus() == TaskStatus.ASSIGNED)
            periods.findByTaskIdAndEndedAtIsNull(task.getId())
                .ifPresent(period -> period.reviseDueAt(task.getCompletionDeadline()));
    }
    public void onReleased(SupportTask task, LocalDateTime now, boolean completed) {
        if (task.getOperator() == null || task.getEndTime() == null) {
            return;
        }
        TaskWorkPeriod period =
            periods.findByTaskIdAndEndedAtIsNull(task.getId())
                .orElseGet(()
                               -> new TaskWorkPeriod(task.getId(), task.getOperator().getId(),
                                   task.getClaimedAt() != null ? task.getClaimedAt() : task.getStartTime(),
                                   task.getCompletionDeadline(), null, false));
        period.finish(now, completed);
        periods.save(period);
        if (completed)
            adjustments.refresh(task.getOperator().getId());
    }

    public void onDeleted(SupportTask task, LocalDateTime now) {
        if (task.getStatus() == TaskStatus.ASSIGNED) {
            onReleased(task, now, false);
        } else if (task.getStatus() == TaskStatus.DONE && task.getCompletedAt() != null
            && task.getOperator() != null && task.getEndTime() != null) {
            boolean tracked =
                periods.findAllByOperatorId(task.getOperator().getId())
                    .stream()
                    .anyMatch(period -> task.getId().equals(period.getTaskId()) && period.isCompleted());
            if (!tracked) {
                onReleased(task, task.getCompletedAt(), true);
            }
        }
    }

    public void requestReview(Long taskId, User requester, String reason) {
        SupportTask task = lockTask(taskId);
        boolean creator =
            task.getCreatedBy() != null && task.getCreatedBy().getId().equals(requester.getId());
        if (!creator && requester.getRole() != User.Role.ADMIN) {
            throw new IllegalArgumentException("Запросить проверку может автор заявки или администратор");
        }
        if (task.getStatus() != TaskStatus.DONE || task.getOperator() == null
            || task.getCompletedAt() == null) {
            throw new IllegalArgumentException("Проверка доступна для закрытой заявки с исполнителем");
        }
        if (reviews.existsById(taskId)) {
            throw new IllegalArgumentException("Проверка этой заявки уже зарегистрирована");
        }
        if (LocalDateTime.now(clock).isAfter(
                PerformanceScoreService.qualityMaturity(task.getCompletedAt()))) {
            throw new IllegalArgumentException("Пять рабочих дней на запрос о переделке уже прошли");
        }
        reviews.save(new TaskQualityReview(
            taskId, requester.getUsername(), LocalDateTime.now(clock), requiredReason(reason)));
        var recipients = new java.util.LinkedHashMap<Long, User>();
        users.findByRole(User.Role.ADMIN).forEach(user -> recipients.put(user.getId(), user));
        recipients.put(task.getOperator().getId(), task.getOperator());
        recipients.remove(requester.getId());
        String message = requester.getUsername() + " запросил проверку качества заявки №" + task.getNumber()
            + ". Причина: " + reason.trim();
        recipients.values().forEach(user
            -> notifications.notify(
                user, NotificationType.QUALITY_REVIEW_REQUESTED, message, "/schedule/" + taskId + "/edit"));
    }

    public void decideReview(Long taskId, User admin, boolean fault, String reason) {
        SupportTask task = lockTask(taskId);
        if (admin.getRole() != User.Role.ADMIN) {
            throw new IllegalArgumentException("Решение по переделке принимает администратор");
        }
        TaskQualityReview review =
            reviews.findById(taskId)
                .filter(record -> record.getOperatorFault() == null)
                .orElseThrow(() -> new IllegalArgumentException("Нет проверки, ожидающей решения"));
        review.setEvaluatedOperatorId(task.getOperator().getId());
        review.decide(admin.getUsername(), LocalDateTime.now(clock), fault, requiredReason(reason));
        adjustments.refresh(task.getOperator().getId());
        var recipients = new java.util.LinkedHashMap<Long, User>();
        users.findByUsername(review.getRequestedBy()).ifPresent(user -> recipients.put(user.getId(), user));
        if (task.getCreatedBy() != null)
            recipients.put(task.getCreatedBy().getId(), task.getCreatedBy());
        if (task.getOperator() != null)
            recipients.put(task.getOperator().getId(), task.getOperator());
        recipients.remove(admin.getId());
        String message = "Решение по проверке качества заявки №" + task.getNumber() + ": "
            + (fault ? "переделка по вине оператора" : "вина оператора не подтверждена") + ". "
            + reason.trim();
        recipients.values().forEach(user
            -> notifications.notify(
                user, NotificationType.QUALITY_REVIEW_DECIDED, message, "/schedule/" + taskId + "/edit"));
    }

    private SupportTask lockTask(Long taskId) {
        return tasks.findLockedById(taskId)
            .filter(task -> !task.isDeleted())
            .orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
    }

    private User lockOperator(Long operatorId) {
        return users.findLockedById(operatorId)
            .filter(user -> user.getRole() == User.Role.OPERATOR)
            .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
    }

    private String requiredReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Укажите причину");
        }
        return reason.trim();
    }
}
