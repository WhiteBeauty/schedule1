package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(indexes = {
        @Index(columnList = "taskId,ownerId"),
        @Index(columnList = "state,dueAt")
})
public class TaskReminder {
    public enum State {
        PENDING("Ожидает"), SENT("Отправлено"), CANCELLED("Отменено"), SKIPPED("Пропущено");
        private final String label;
        State(String label) { this.label = label; }
        public String getLabel() { return label; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long taskId;
    @Column(nullable = false)
    private Long ownerId;
    @Column(nullable = false)
    private LocalDateTime dueAt;
    @Column(nullable = false, length = 1000)
    private String message;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private State state = State.PENDING;
    @Column(nullable = false)
    private LocalDateTime createdAt;
    private LocalDateTime processedAt;
    private String cancellationReason;
    private Integer repeatEveryDays;
    private Long seriesId;
    private Long nextReminderId;
    @org.hibernate.annotations.ColumnDefault("false")
    private boolean repeatsStopped = false;

    public Integer getRepeatEveryDays() { return repeatEveryDays; }
    public void setRepeatEveryDays(Integer days) { repeatEveryDays = days; }
    public Long getSeriesKey() { return seriesId == null ? id : seriesId; }
    public void setSeriesId(Long id) { seriesId = id; }
    public Long getNextReminderId() { return nextReminderId; }
    public void setNextReminderId(Long id) { nextReminderId = id; }
    public boolean isRepeatsStopped() { return repeatsStopped; }
    public void stopRepeats() { repeatsStopped = true; }

    /** Первый будущий повтор, без пачки пропущенных за время простоя. */
    public LocalDateTime nextAfter(LocalDateTime now) {
        long elapsedDays = java.time.temporal.ChronoUnit.DAYS.between(dueAt.toLocalDate(), now.toLocalDate());
        long periods = Math.max(1, Math.max(0, elapsedDays) / repeatEveryDays);
        LocalDateTime next = dueAt.plusDays(Math.multiplyExact(periods, (long) repeatEveryDays));
        return next.isAfter(now) ? next : next.plusDays(repeatEveryDays);
    }

    protected TaskReminder() {}

    public TaskReminder(Long taskId, Long ownerId, LocalDateTime dueAt, String message, LocalDateTime createdAt) {
        this.taskId = taskId;
        this.ownerId = ownerId;
        this.dueAt = dueAt;
        this.message = message;
        this.createdAt = createdAt;
    }

    public void sent(LocalDateTime now) {
        state = State.SENT;
        processedAt = now;
    }

    public void cancel(LocalDateTime now, String reason) {
        if (state != State.PENDING) return;
        state = State.CANCELLED;
        processedAt = now;
        cancellationReason = reason;
    }

    public void skip(LocalDateTime now) {
        if (state != State.PENDING) return;
        state = State.SKIPPED;
        processedAt = now;
        cancellationReason = "Доставка личных напоминаний отключена в настройках";
    }

    public Long getId() { return id; }
    public Long getTaskId() { return taskId; }
    public Long getOwnerId() { return ownerId; }
    public LocalDateTime getDueAt() { return dueAt; }
    public String getMessage() { return message; }
    public State getState() { return state; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getProcessedAt() { return processedAt; }
    public String getCancellationReason() { return cancellationReason; }
}
