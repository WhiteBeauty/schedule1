package com.karyakina.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import java.time.LocalDateTime;

/**
 * Один пункт истории заявки (день 53, API-требование "нужна история") — не
 * связан с {@link SupportTask} через {@code @ManyToOne}, а хранит снимок
 * названия и имени актёра как простые строки: запись должна остаться читаемой
 * даже после soft-delete заявки или переименования/удаления пользователя.
 * {@code actorUsername == null} означает системное действие (автоназначение,
 * импорт, цикл) — никто конкретно не нажимал кнопку.
 */
@Entity
public class TaskHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long taskId;

    private String taskTitle;

    @Enumerated(EnumType.STRING)
    private TaskHistoryAction action;

    @Column(columnDefinition = "text")
    private String details;

    private String actorUsername;

    private LocalDateTime changedAt;

    protected TaskHistory() {
    }

    public TaskHistory(Long taskId, String taskTitle, TaskHistoryAction action, String details,
                        String actorUsername, LocalDateTime changedAt) {
        this.taskId = taskId;
        this.taskTitle = taskTitle;
        this.action = action;
        this.details = details;
        this.actorUsername = actorUsername;
        this.changedAt = changedAt;
    }

    public Long getId() {
        return id;
    }

    public Long getTaskId() {
        return taskId;
    }

    public String getTaskTitle() {
        return taskTitle;
    }

    public TaskHistoryAction getAction() {
        return action;
    }

    public String getDetails() {
        return details;
    }

    public String getActorUsername() {
        return actorUsername;
    }

    public LocalDateTime getChangedAt() {
        return changedAt;
    }
}
