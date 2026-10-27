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

    public static final int MIN_PRIORITY = 0;
    public static final int MAX_PRIORITY = 7;

    public static final int MIN_COMPLEXITY = 1;
    public static final int MAX_COMPLEXITY = 7;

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

    /** Отдел, от которого заявка. */
    private String department;

    /** Необязательное описание — подробности, которые не поместились в название. */
    private String description;

    /** Приоритет 0 (низший) — 7 (высший), у каждого своя цветовая легенда в интерфейсе (день 25). Ставит создатель. */
    private int priority;

    /**
     * Сложность 1 (низшая) — 7 (высшая) — субъективная оценка САМОГО ОПЕРАТОРА, который
     * ведёт задачу (день 33), в отличие от приоритета, который ставит создатель. Null —
     * ещё не оценена. Можно менять и после завершения, если оператор "не угадал" заранее.
     */
    private Integer complexity;

    @Enumerated(EnumType.STRING)
    private TaskStatus status = TaskStatus.UNASSIGNED;

    /**
     * Кто завёл заявку. Null для задач, которые завела сама система (повторяющиеся
     * по расписанию, импорт из файла) — у них нет человека-создателя.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_id")
    @JsonIgnore
    private User createdBy;

    /**
     * Кому адресована заявка при создании (плановая — всегда, срочная — по желанию
     * создателя). Пока адресат совпадает с operator в момент создания, но это два
     * разных понятия: addressedTo — осознанный выбор создателя, operator — кто
     * реально ведёт задачу сейчас (может стать тем же оператором через "Взять",
     * если задача не была адресована).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "addressed_to_id")
    @JsonIgnore
    private User addressedTo;

    /**
     * Кто из операторов ведёт эту задачу. Null, пока неадресованная срочная заявка
     * висит в общем списке (status=UNASSIGNED) и её ещё никто не взял.
     * @JsonIgnore — иначе в REST API утёк бы весь User целиком, включая хеш
     * пароля; наружу отдаём только имя через getOperatorUsername().
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operator_id")
    @JsonIgnore
    private User operator;

    private LocalDateTime completedAt;

    /** Завершить может либо оператор, который ведёт задачу, либо создатель заявки. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "completed_by_id")
    @JsonIgnore
    private User completedBy;

    /** Комментарий админа при отклонении создания (день 36) — null, пока не REJECTED. */
    private String rejectionComment;

    /** Запрос на отмену/отказ, ожидающий решения админа — null, если такого запроса нет (день 37). */
    @Enumerated(EnumType.STRING)
    private PendingActionType pendingAction;

    /** Причина — обязательна для отказа оператора, необязательна для запроса отмены создателем. */
    private String pendingActionReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pending_action_requested_by_id")
    @JsonIgnore
    private User pendingActionRequestedBy;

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

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public Integer getComplexity() {
        return complexity;
    }

    public void setComplexity(Integer complexity) {
        this.complexity = complexity;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        this.status = status;
    }

    public User getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(User createdBy) {
        this.createdBy = createdBy;
    }

    @Transient
    public String getCreatedByUsername() {
        return createdBy != null ? createdBy.getUsername() : null;
    }

    public User getAddressedTo() {
        return addressedTo;
    }

    public void setAddressedTo(User addressedTo) {
        this.addressedTo = addressedTo;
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

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public User getCompletedBy() {
        return completedBy;
    }

    public void setCompletedBy(User completedBy) {
        this.completedBy = completedBy;
    }

    public String getRejectionComment() {
        return rejectionComment;
    }

    public void setRejectionComment(String rejectionComment) {
        this.rejectionComment = rejectionComment;
    }

    public PendingActionType getPendingAction() {
        return pendingAction;
    }

    public void setPendingAction(PendingActionType pendingAction) {
        this.pendingAction = pendingAction;
    }

    public String getPendingActionReason() {
        return pendingActionReason;
    }

    public void setPendingActionReason(String pendingActionReason) {
        this.pendingActionReason = pendingActionReason;
    }

    public User getPendingActionRequestedBy() {
        return pendingActionRequestedBy;
    }

    public void setPendingActionRequestedBy(User pendingActionRequestedBy) {
        this.pendingActionRequestedBy = pendingActionRequestedBy;
    }

    @Transient
    public String getCompletedByUsername() {
        return completedBy != null ? completedBy.getUsername() : null;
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
