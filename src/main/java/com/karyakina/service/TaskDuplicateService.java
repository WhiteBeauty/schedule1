package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/** Связь подтверждает человек; совпадение отдела само по себе не означает дубль. */
@Service
@Transactional(readOnly = true)
public class TaskDuplicateService {
    private final SupportTaskRepository tasks;
    private final UserRepository users;
    private final TaskHistoryService history;
    private final TaskReminderService reminders;
    private final PerformanceEvidenceService evidence;
    private final NotificationService notifications;
    private final Clock clock;

    public TaskDuplicateService(SupportTaskRepository tasks, UserRepository users, TaskHistoryService history,
                                TaskReminderService reminders, PerformanceEvidenceService evidence,
                                NotificationService notifications, Clock clock) {
        this.tasks = tasks;
        this.users = users;
        this.history = history;
        this.reminders = reminders;
        this.evidence = evidence;
        this.notifications = notifications;
        this.clock = clock;
    }

    public boolean canLink(SupportTask task) {
        return task.getDuplicateOfId() == null && isOpen(task) && !tasks.existsByDuplicateOfId(task.getId());
    }

    public List<SupportTask> candidates(SupportTask task) {
        String department = normalizedDepartment(task);
        if (department.isEmpty() || !canLink(task)) return List.of();
        return tasks.findDuplicateCandidates(task.getId(),
                List.of(TaskStatus.UNASSIGNED, TaskStatus.ASSIGNED, TaskStatus.DONE,TaskStatus.PLACEMENT_PENDING)).stream()
                .filter(candidate -> department.equals(normalizedDepartment(candidate))).toList();
    }

    public java.util.Map<String,List<SupportTask>> groupsForReview(){
        var groups=tasks.findAll().stream().filter(task->canLink(task) || task.getStatus()==TaskStatus.DONE)
                .filter(task->!normalizedDepartment(task).isBlank())
                .collect(java.util.stream.Collectors.groupingBy(this::normalizedDepartment,java.util.TreeMap::new,java.util.stream.Collectors.toList()));
        groups.entrySet().removeIf(entry->entry.getValue().size()<2);
        groups.values().forEach(list->list.sort(java.util.Comparator.comparing(SupportTask::getId)));
        return groups;
    }
    /** Только краткий статус: связь не даёт автору доступ к полному чужому описанию. */
    public record MainStatus(Long number, TaskStatus status, LocalDateTime deadline, LocalDateTime completedAt) {}

    public MainStatus mainStatus(SupportTask duplicate) {
        if (duplicate.getDuplicateOfId() == null) return null;
        return tasks.findById(duplicate.getDuplicateOfId())
                .map(main -> new MainStatus(main.getNumber(), main.getStatus(), main.getCompletionDeadline(), main.getCompletedAt()))
                .orElse(null);
    }

    @Transactional
    public void link(Long duplicateId, Long mainId, Long actorId, String reason) {
        User admin = users.findById(actorId).orElseThrow();
        if (admin.getRole() != User.Role.ADMIN) throw new AccessDeniedException("Требуется роль администратора");
        if (duplicateId.equals(mainId)) throw new IllegalArgumentException("Нельзя связать заявку с самой собой");
        if (reason == null || reason.isBlank() || reason.length() > 1000) {
            throw new IllegalArgumentException("Укажите причину подтверждения дубля, до 1000 символов");
        }
        // Единый порядок двух блокировок защищает от встречного связывания A→B и B→A.
        SupportTask first = lock(Math.min(duplicateId, mainId));
        SupportTask second = lock(Math.max(duplicateId, mainId));
        SupportTask duplicate = first.getId().equals(duplicateId) ? first : second;
        SupportTask main = first.getId().equals(mainId) ? first : second;
        if (!canLink(duplicate)) throw new IllegalArgumentException("Связать можно только незавершённую заявку без связанных дублей");
        if (main.getDuplicateOfId() != null || !(isOpen(main) || main.getStatus() == TaskStatus.DONE)) {
            throw new IllegalArgumentException("Основная заявка должна быть действующей или завершённой и не быть дублем");
        }
        String department = normalizedDepartment(duplicate);
        if (department.isEmpty() || !department.equals(normalizedDepartment(main))) {
            throw new IllegalArgumentException("У заявок должен быть указан один и тот же отдел");
        }
        User previousOperator = duplicate.getOperator();
        evidence.onReleased(duplicate, LocalDateTime.now(clock), false);
        duplicate.setDuplicateOfId(main.getId());
        duplicate.setStatus(TaskStatus.DUPLICATE);
        duplicate.setOperator(null);
        duplicate.setAddressedTo(null);
        reminders.cancelForTask(duplicateId);
        history.record(duplicate, TaskHistoryAction.DUPLICATE_LINKED,
                "Основная заявка №" + main.getNumber() + ". " + reason.trim(), admin);
        history.record(main, TaskHistoryAction.DUPLICATE_LINKED,
                "Присоединена заявка №" + duplicate.getNumber() + ". " + reason.trim(), admin);
        notifyAuthor(duplicate, "Ваша заявка №" + duplicate.getNumber() + " связана с основной №" + main.getNumber());
        notifyAuthor(main, "К вашей заявке №" + main.getNumber() + " присоединён дубль №" + duplicate.getNumber());
        if (previousOperator != null) {
            notifications.notify(previousOperator, NotificationType.TASK_LINKED,
                    "Заявка №" + duplicate.getNumber() + " снята с работы как дубль основной №" + main.getNumber(), null);
        }
    }

    private void notifyAuthor(SupportTask task, String message) {
        if (task.getCreatedBy() != null) {
            notifications.notify(task.getCreatedBy(), NotificationType.TASK_LINKED, message,
                    "/schedule/" + task.getId() + "/edit");
        }
    }

    private SupportTask lock(Long id) {
        return tasks.findLockedById(id).orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
    }

    private boolean isOpen(SupportTask task) {
        return task.getStatus() == TaskStatus.UNASSIGNED || task.getStatus() == TaskStatus.ASSIGNED
                || task.getStatus() == TaskStatus.PENDING_APPROVAL || task.getStatus()==TaskStatus.PLACEMENT_PENDING;
    }

    public String normalizedDepartment(SupportTask task) {
        return task.getDepartment() == null ? "" : java.text.Normalizer.normalize(task.getDepartment(),java.text.Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
    }
}
