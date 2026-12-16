package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(indexes = @Index(columnList = "operatorId"))
public class TaskWorkPeriod {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long taskId;
    private Long operatorId;
    private LocalDateTime startedAt;
    private LocalDateTime dueAt;
    private LocalDateTime originalDueAt;
    private LocalDateTime personalDueAt;
    public LocalDateTime getPersonalDueAt() {
        return personalDueAt;
    }
    public void setPersonalDueAt(LocalDateTime due) {
        personalDueAt = due;
    }

    public LocalDateTime getOriginalDueAt() {
        return originalDueAt == null ? dueAt : originalDueAt;
    }
    public void reviseDueAt(LocalDateTime due) {
        if (originalDueAt == null)
            originalDueAt = dueAt;
        dueAt = due;
    }
    private LocalDateTime endedAt;
    private boolean completed;
    private Integer priorityAtAssignment;
    private Integer maxPriorityAtAssignment;

    protected TaskWorkPeriod() {}

    public TaskWorkPeriod(Long taskId, Long operatorId, LocalDateTime startedAt, LocalDateTime dueAt,
        LocalDateTime endedAt, boolean completed) {
        this.taskId = taskId;
        this.operatorId = operatorId;
        this.startedAt = startedAt;
        this.dueAt = dueAt;
        this.endedAt = endedAt;
        this.completed = completed;
    }

    public TaskWorkPeriod(Long taskId, Long operatorId, LocalDateTime startedAt, LocalDateTime dueAt,
        LocalDateTime endedAt, boolean completed, int priorityAtAssignment, int maxPriorityAtAssignment) {
        this(taskId, operatorId, startedAt, dueAt, endedAt, completed);
        this.priorityAtAssignment = priorityAtAssignment;
        this.maxPriorityAtAssignment = maxPriorityAtAssignment;
    }

    public Integer getPriorityAtAssignment() {
        return priorityAtAssignment;
    }
    public Integer getMaxPriorityAtAssignment() {
        return maxPriorityAtAssignment;
    }

    public void finish(LocalDateTime now, boolean completed) {
        this.endedAt = now;
        this.completed = completed;
    }

    public Long getTaskId() {
        return taskId;
    }
    public LocalDateTime getStartedAt() {
        return startedAt;
    }
    public LocalDateTime getDueAt() {
        return personalDueAt == null ? dueAt : personalDueAt;
    }
    public LocalDateTime getEndedAt() {
        return endedAt;
    }
    public boolean isCompleted() {
        return completed;
    }
}
