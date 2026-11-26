package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistoryAction;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** Внесение уже выполненной работы без помещения в рабочую очередь. */
@Service
public class HistoricalTaskService {
    private final SupportTaskRepository tasks;
    private final UserRepository users;
    private final PerformanceEvidenceService evidence;
    private final CompletionShiftService completionShifts;
    private final TaskHistoryService history;
    private final Clock clock;

    public HistoricalTaskService(SupportTaskRepository tasks, UserRepository users,
                                 PerformanceEvidenceService evidence, CompletionShiftService completionShifts,
                                 TaskHistoryService history, Clock clock) {
        this.tasks = tasks;
        this.users = users;
        this.evidence = evidence;
        this.completionShifts = completionShifts;
        this.history = history;
        this.clock = clock;
    }

    @Transactional
    public void create(SupportTask task, Long operatorId, boolean requiresApproval) {
        LocalDateTime now = LocalDateTime.now(clock);
        validateDates(task, now);
        User operator = requireOperator(operatorId, task.getPriority());
        task.setAddressedTo(operator);
        task.setSubmittedAt(now);
        task.setStatus(TaskStatus.PENDING_APPROVAL);
        task.assignNumber(tasks.nextPublicNumber());
        tasks.save(task);
        history.record(task, TaskHistoryAction.CREATED,
                "Внесена выполненная работа. Фактическое завершение: " + task.getReportedCompletedAt()
                        + ". Исполнитель: " + operator.getUsername() + ". Причина: " + task.getBackdateComment(),
                task.getCreatedBy());
        if (!requiresApproval) {
            approve(task);
        }
    }

    /** Сохраняет исторические даты; сегодняшнее расписание не пересчитывается. */
    @Transactional
    public void approve(SupportTask task) {
        if (task.getStatus() != TaskStatus.PENDING_APPROVAL) {
            throw new IllegalArgumentException("Историческая заявка уже рассмотрена");
        }
        validateDates(task, LocalDateTime.now(clock));
        User operator = requireOperator(task.getAddressedTo() == null ? null : task.getAddressedTo().getId(),
                task.getPriority());
        task.setOperator(operator);
        task.setApprovedAt(LocalDateTime.now(clock));
        task.setClaimedAt(task.getStartTime());
        task.setCompletionDueAt(task.getEndTime());
        task.setCompletedAt(task.getReportedCompletedAt());
        task.setCompletedBy(operator);
        task.setStatus(TaskStatus.DONE);
        completionShifts.record(task, task.getCompletedAt());
        evidence.onAssigned(task, task.getStartTime());
        evidence.onReleased(task, task.getCompletedAt(), true);
        history.record(task, TaskHistoryAction.COMPLETED,
                "Историческая запись; завершение указано при создании: " + task.getCompletedAt(),
                task.getCreatedBy());
    }

    private void validateDates(SupportTask task, LocalDateTime now) {
        LocalDateTime start = task.getStartTime();
        LocalDateTime completed = task.getReportedCompletedAt();
        if (start == null || !start.isBefore(now.truncatedTo(ChronoUnit.MINUTES))) {
            throw new IllegalArgumentException("Для выполненной работы укажите начало в прошлом");
        }
        if (completed == null) {
            throw new IllegalArgumentException("Для заявки задним числом укажите фактическое завершение");
        }
        if (completed.isBefore(start) || completed.isAfter(now)) {
            throw new IllegalArgumentException("Завершение должно быть не раньше начала и не позже текущего времени");
        }
        if (task.getBackdateComment() == null || task.getBackdateComment().isBlank()) {
            throw new IllegalArgumentException("Укажите причину внесения заявки задним числом");
        }
        task.setBackdateComment(task.getBackdateComment().trim());
    }

    private User requireOperator(Long id, int priority) {
        if (id == null) {
            throw new IllegalArgumentException("Для выполненной работы обязательно укажите оператора");
        }
        User operator = users.findById(id).filter(user -> user.getRole() == User.Role.OPERATOR)
                .orElseThrow(() -> new IllegalArgumentException("Исполнителем должен быть оператор"));
        if (priority > operator.getMaxPriority()) {
            throw new IllegalArgumentException("Приоритет заявки превышает допуск оператора");
        }
        return operator;
    }
}
