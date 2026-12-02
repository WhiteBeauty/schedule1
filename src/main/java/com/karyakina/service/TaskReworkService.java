package com.karyakina.service;

import com.karyakina.domain.NotificationType;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistoryAction;
import com.karyakina.domain.TaskQualityReview;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.TaskQualityReviewRepository;
import com.karyakina.repository.TaskWorkPeriodRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;

/** Самостоятельное решение администратора по завершённой работе. */
@Service
public class TaskReworkService {
    public enum Destination { POOL, SAME_OPERATOR }
    public enum DeadlineMode { KEEP, NEW }

    private final SupportTaskRepository tasks;
    private final TaskQualityReviewRepository reviews;
    private final TaskWorkPeriodRepository periods;
    private final PerformanceEvidenceService evidence;
    private final PerformanceAdjustmentService adjustments;
    private final OperatorWorkPolicy workPolicy;
    private final TaskHistoryService history;
    private final NotificationService notifications;
    private final Clock clock;

    public TaskReworkService(SupportTaskRepository tasks, TaskQualityReviewRepository reviews,
                             TaskWorkPeriodRepository periods, PerformanceEvidenceService evidence,
                             PerformanceAdjustmentService adjustments, OperatorWorkPolicy workPolicy,
                             TaskHistoryService history, NotificationService notifications, Clock clock) {
        this.tasks = tasks;
        this.reviews = reviews;
        this.periods = periods;
        this.evidence = evidence;
        this.adjustments = adjustments;
        this.workPolicy = workPolicy;
        this.history = history;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional
    public void reopen(Long id, User admin, String reason, Destination destination,
                       DeadlineMode deadlineMode, LocalDateTime newDeadline) {
        if (admin.getRole() != User.Role.ADMIN) {
            throw new IllegalArgumentException("Отправить на переделку может только администратор");
        }
        if (reason == null || reason.isBlank() || destination == null || deadlineMode == null) {
            throw new IllegalArgumentException("Укажите причину, получателя и правило срока переделки");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        SupportTask task = tasks.findLockedById(id).filter(item -> !item.isDeleted())
                .orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
        if (task.getStatus() != TaskStatus.DONE || task.getOperator() == null || task.getCompletedAt() == null) {
            throw new IllegalArgumentException("Переделка доступна для завершённой заявки с исполнителем");
        }
        User previousOperator = task.getOperator();
        LocalDateTime deadline = selectDeadline(task, deadlineMode, newDeadline, now);
        if (destination == Destination.SAME_OPERATOR) {
            workPolicy.requireCanTakeWork(previousOperator);
            if (task.getPriority() > previousOperator.getMaxPriority()) {
                throw new IllegalArgumentException("Приоритет выше текущего допуска исполнителя; верните заявку в пул");
            }
        }

        preserveCompletedPeriod(task);
        TaskQualityReview review = reviews.findById(id)
                .orElseGet(() -> new TaskQualityReview(id, admin.getUsername(), now, reason.trim()));
        review.setEvaluatedOperatorId(previousOperator.getId());
        review.decide(admin.getUsername(), now, true, reason.trim());
        reviews.save(review);
        adjustments.refresh(previousOperator.getId());

        history.record(task, TaskHistoryAction.UPDATED,
                "Отправлена на переделку: " + reason.trim() + ". Предыдущее завершение: " + task.getCompletedAt()
                        + ". Исполнитель: " + previousOperator.getUsername() + ". Назначение: " + destination
                        + ". Срок: " + deadline, admin);
        task.reopen();
        task.setCompletionDueAt(deadline);
        task.setStartTime(WorkCalendar.fitIntoWorkingWindowAnyDay(now, task.getDurationMinutes()));
        task.setClaimedAt(destination == Destination.SAME_OPERATOR ? now : null);
        task.setOperator(destination == Destination.SAME_OPERATOR ? previousOperator : null);
        task.setAddressedTo(destination == Destination.SAME_OPERATOR ? previousOperator : null);
        task.setStatus(destination == Destination.SAME_OPERATOR ? TaskStatus.ASSIGNED : TaskStatus.UNASSIGNED);
        if (destination == Destination.SAME_OPERATOR) evidence.onAssigned(task, now);

        var recipients = new LinkedHashMap<Long, User>();
        recipients.put(previousOperator.getId(), previousOperator);
        if (task.getCreatedBy() != null) recipients.put(task.getCreatedBy().getId(), task.getCreatedBy());
        recipients.remove(admin.getId());
        String message = "Заявка №" + task.getNumber() + " отправлена администратором на переделку. "
                + (destination == Destination.POOL ? "Возвращена в общий пул. " : "Возвращена прежнему исполнителю. ")
                + "Причина: " + reason.trim();
        recipients.values().forEach(user -> notifications.notify(user, NotificationType.QUALITY_REVIEW_DECIDED,
                message, "/schedule/" + id + "/edit"));
    }

    private LocalDateTime selectDeadline(SupportTask task, DeadlineMode mode,
                                         LocalDateTime requested, LocalDateTime now) {
        if (mode == DeadlineMode.KEEP) return task.getCompletionDeadline();
        if (requested == null || !requested.isAfter(now)) {
            throw new IllegalArgumentException("Новый срок переделки должен быть позже текущего времени");
        }
        return requested;
    }

    private void preserveCompletedPeriod(SupportTask task) {
        boolean tracked = periods.findAllByOperatorId(task.getOperator().getId()).stream()
                .anyMatch(period -> task.getId().equals(period.getTaskId()) && period.isCompleted());
        if (!tracked) {
            evidence.onAssigned(task, task.getClaimedAt() != null ? task.getClaimedAt() : task.getStartTime());
            evidence.onReleased(task, task.getCompletedAt(), true);
        }
    }
}
