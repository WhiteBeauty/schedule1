package com.karyakina.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Transient;

import java.time.Duration;
import java.time.LocalDateTime;

@Entity
public class SupportTask {

    /** Правило колл-центра: один человек на линии тратит максимум 20 минут на любое обращение — и плановое, и срочное. */
    public static final int MAX_TASK_DURATION_MINUTES = 20;

    /** Целевое время реакции: заявка должна встать в расписание не позже, чем через столько минут после поступления. */
    public static final int URGENT_REACTION_TARGET_MINUTES = 15;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;

    @Enumerated(EnumType.STRING)
    private TaskType type;

    private LocalDateTime startTime;

    private int durationMinutes;

    /** Момент поступления заявки — только для URGENT, чтобы потом посчитать реальное время реакции. */
    private LocalDateTime requestedAt;

    /**
     * Кто из операторов ведёт эту задачу — назначается автоматически при создании
     * (см. ScheduleService). @JsonIgnore — иначе в REST API утёк бы весь User
     * целиком, включая хеш пароля; наружу отдаём только имя через getOperatorUsername().
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operator_id", nullable = false)
    @JsonIgnore
    private User operator;

    protected SupportTask() {
    }

    public SupportTask(String title, TaskType type, LocalDateTime startTime, int durationMinutes) {
        this.title = title;
        this.type = type;
        this.startTime = startTime;
        this.durationMinutes = durationMinutes;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public TaskType getType() {
        return type;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalDateTime startTime) {
        this.startTime = startTime;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(int durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public LocalDateTime getRequestedAt() {
        return requestedAt;
    }

    public void setRequestedAt(LocalDateTime requestedAt) {
        this.requestedAt = requestedAt;
    }

    public User getOperator() {
        return operator;
    }

    public void setOperator(User operator) {
        this.operator = operator;
    }

    @Transient
    public String getOperatorUsername() {
        return operator != null ? operator.getUsername() : null;
    }

    @Transient
    public LocalDateTime getEndTime() {
        return startTime.plusMinutes(durationMinutes);
    }

    /** Сколько минут реально прошло от заявки до фактического места в расписании. Null, если requestedAt не задан (плановые задачи). */
    @Transient
    public Long getReactionMinutes() {
        if (requestedAt == null) {
            return null;
        }
        return Duration.between(requestedAt, startTime).toMinutes();
    }

    @Transient
    public boolean isSlaBreached() {
        Long reaction = getReactionMinutes();
        return reaction != null && reaction > URGENT_REACTION_TARGET_MINUTES;
    }

    @Override
    public String toString() {
        return String.format("[%s] #%d %s (%s - %s, %d мин)",
                type, id, title, startTime, getEndTime(), durationMinutes);
    }
}
