package com.karyakina.domain;
import jakarta.persistence.*;
import java.time.*;
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"taskId", "operatorId", "workDate"}))
public class TaskDailyWork {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long taskId;
    private Long operatorId;
    private LocalDate workDate;
    private LocalDateTime startedAt;
    private String title;
    private Long number;
    private int priority;
    @Enumerated(EnumType.STRING) private TaskType type;
    private String operatorName;
    public String getTitle() {
        return title;
    }
    public Long getNumber() {
        return number;
    }
    public int getPriority() {
        return priority;
    }
    public TaskType getType() {
        return type;
    }
    public String getOperatorName() {
        return operatorName;
    }
    protected TaskDailyWork() {}
    public TaskDailyWork(SupportTask task, LocalDateTime now) {
        taskId = task.getId();
        operatorId = task.getOperator().getId();
        workDate = now.toLocalDate();
        startedAt = now;
        title = task.getTitle();
        number = task.getNumber();
        priority = task.getPriority();
        type = task.getType();
        operatorName = task.getOperatorUsername();
    }
    public Long getTaskId() {
        return taskId;
    }
    public Long getOperatorId() {
        return operatorId;
    }
    public LocalDate getWorkDate() {
        return workDate;
    }
    public LocalDateTime getStartedAt() {
        return startedAt;
    }
}
