package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(indexes = @Index(columnList = "operatorId"))
public class TaskWorkPeriod {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long taskId;
    private Long operatorId;
    private LocalDateTime startedAt;
    private LocalDateTime dueAt;
    private LocalDateTime endedAt;
    private boolean completed;

    protected TaskWorkPeriod() {}

    public TaskWorkPeriod(Long taskId, Long operatorId, LocalDateTime startedAt,
                          LocalDateTime dueAt, LocalDateTime endedAt, boolean completed) {
        this.taskId = taskId;
        this.operatorId = operatorId;
        this.startedAt = startedAt;
        this.dueAt = dueAt;
        this.endedAt = endedAt;
        this.completed = completed;
    }

    public void finish(LocalDateTime now, boolean completed) {
        this.endedAt = now;
        this.completed = completed;
    }

    public Long getTaskId() { return taskId; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public LocalDateTime getDueAt() { return dueAt; }
    public LocalDateTime getEndedAt() { return endedAt; }
    public boolean isCompleted() { return completed; }
}
