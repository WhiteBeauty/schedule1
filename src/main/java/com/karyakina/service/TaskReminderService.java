package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.TaskReminderRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Личные внутренние напоминания. Получатель всегда берётся из текущей учётной записи. */
@Service
public class TaskReminderService {
    private final TaskReminderRepository reminders;
    private final SupportTaskRepository tasks;
    private final UserRepository users;
    private final NotificationService notifications;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public TaskReminderService(TaskReminderRepository reminders, SupportTaskRepository tasks, UserRepository users,
                               NotificationService notifications, Clock clock, PlatformTransactionManager manager) {
        this.reminders = reminders;
        this.tasks = tasks;
        this.users = users;
        this.notifications = notifications;
        this.clock = clock;
        this.transactions = new TransactionTemplate(manager);
    }

    @Transactional
    public void create(Long taskId, User owner, LocalDateTime dueAt, String message) {
        SupportTask task = lockTask(taskId);
        requireAccess(task, owner);
        if (!isActive(task)) throw new IllegalArgumentException("Напоминание доступно только для активной заявки");
        LocalDateTime now = LocalDateTime.now(clock);
        if (dueAt == null || !dueAt.isAfter(now)) {
            throw new IllegalArgumentException("Укажите время напоминания позже текущего");
        }
        if (message == null || message.isBlank() || message.trim().length() > 1000) {
            throw new IllegalArgumentException("Текст напоминания должен содержать от 1 до 1000 символов");
        }
        reminders.save(new TaskReminder(taskId, owner.getId(), dueAt, message.trim(), now));
    }

    @Transactional(readOnly = true)
    public List<TaskReminder> forTask(SupportTask task, User owner) {
        requireAccess(task, owner);
        return reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(task.getId(), owner.getId());
    }

    @Transactional
    public void cancel(Long taskId, Long reminderId, User owner) {
        SupportTask task = lockTask(taskId);
        requireAccess(task, owner);
        TaskReminder reminder = reminders.findLockedById(reminderId)
                .filter(item -> item.getTaskId().equals(taskId) && item.getOwnerId().equals(owner.getId()))
                .orElseThrow(() -> new AccessDeniedException("Это не ваше напоминание"));
        reminder.cancel(LocalDateTime.now(clock), "Отменено пользователем");
    }

    @Transactional
    public void cancelForTask(Long taskId) {
        LocalDateTime now = LocalDateTime.now(clock);
        reminders.findAllByTaskIdAndState(taskId, TaskReminder.State.PENDING)
                .forEach(item -> item.cancel(now, "Заявка завершена, отменена или удалена"));
    }

    public void deliverDue() {
        LocalDateTime now = LocalDateTime.now(clock);
        transactions.executeWithoutResult(status -> reminders.cancelInactive(now));
        for (Long id : reminders.findDueIds(now, PageRequest.of(0, 100))) {
            transactions.executeWithoutResult(status -> deliverOne(id, now));
        }
    }

    private void deliverOne(Long id, LocalDateTime now) {
        Long taskId = reminders.findTaskId(id).orElse(null);
        if (taskId == null) return;
        // Общий порядок блокировок с завершением и созданием: заявка, затем напоминание.
        SupportTask task = tasks.findLockedById(taskId).orElse(null);
        TaskReminder reminder = reminders.findLockedById(id).orElse(null);
        if (reminder == null || reminder.getState() != TaskReminder.State.PENDING) return;
        User owner = users.findById(reminder.getOwnerId()).orElse(null);
        if (task == null || task.isDeleted() || !isActive(task) || owner == null || !hasAccess(task, owner)) {
            reminder.cancel(now, "Заявка недоступна или больше не активна");
            return;
        }
        boolean delivered = notifications.notify(owner, NotificationType.TASK_REMINDER,
                "Напоминание по заявке №" + task.getNumber() + " «" + task.getTitle() + "»: " + reminder.getMessage(),
                "/schedule/" + task.getId() + "/edit");
        if (delivered) reminder.sent(now);
        else reminder.skip(now);
    }

    public boolean isActive(SupportTask task) {
        return !task.isDeleted() && (task.getStatus() == TaskStatus.UNASSIGNED || task.getStatus() == TaskStatus.ASSIGNED);
    }

    public LocalDateTime suggestedTime() {
        return LocalDateTime.now(clock).plusHours(1).truncatedTo(ChronoUnit.MINUTES);
    }

    public String zoneId() { return clock.getZone().getId(); }

    public boolean isDeliveryEnabled(User owner) {
        return notifications.isEnabled(owner.getId(), NotificationType.TASK_REMINDER);
    }

    private SupportTask lockTask(Long id) {
        return tasks.findLockedById(id).filter(task -> !task.isDeleted())
                .orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
    }

    private void requireAccess(SupportTask task, User owner) {
        if (!hasAccess(task, owner)) throw new AccessDeniedException("Нет доступа к этой заявке");
    }

    private boolean hasAccess(SupportTask task, User owner) {
        if (task.isDeleted()) return false;
        if (owner.getRole() == User.Role.ADMIN) return true;
        if (owner.getRole() == User.Role.OPERATOR && task.getStatus() == TaskStatus.UNASSIGNED
                && task.getPriority() > owner.getMaxPriority()) return false;
        return task.getStatus() == TaskStatus.UNASSIGNED
                || task.getCreatedBy() != null && owner.getId().equals(task.getCreatedBy().getId())
                || task.getOperator() != null && owner.getId().equals(task.getOperator().getId())
                || task.getAddressedTo() != null && owner.getId().equals(task.getAddressedTo().getId());
    }
}
