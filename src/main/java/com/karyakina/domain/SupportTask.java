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
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.SQLRestriction;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * {@code @jakarta.persistence.Table(uniqueConstraints = @jakarta.persistence.UniqueConstraint(
        name = "uk_task_recurring_occurrence", columnNames = {"recurringDefinitionId", "recurrenceScheduledAt"}))
@SQLRestriction("deleted = false")} (день 53, API-требование "нельзя
 * удалять БД") — удалённая заявка никуда физически не девается, просто
 * перестаёт попадать в любой стандартный запрос Hibernate по этой сущности
 * (включая {@code findById}), как если бы её правда удалили. Единственное
 * место, которое это не покрывает само — bulk-запрос {@code claim()} в
 * {@link com.karyakina.repository.SupportTaskRepository}, там условие
 * добавлено явно в JPQL.
 */
@Entity
@SQLRestriction("deleted = false")
public class SupportTask {

    public static final int MIN_PRIORITY = 0;
    public static final int MAX_PRIORITY = 7;

    public static final int MIN_COMPLEXITY = 1;
    public static final int MAX_COMPLEXITY = 7;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @jakarta.persistence.Column(unique = true)
    private Long number;

    public Long getNumber() { return number; }
    public void assignNumber(Long number) {
        if (this.number == null) this.number = number;
    }

    /** Подтверждённый администратором дубль. Связь всегда ведёт прямо на основную заявку. */
    private Long duplicateOfId;

    public String getAddressedToUsername() { return addressedTo == null ? null : addressedTo.getUsername(); }

    public Long getDuplicateOfId() { return duplicateOfId; }
    public void setDuplicateOfId(Long duplicateOfId) { this.duplicateOfId = duplicateOfId; }

    private Long recurringDefinitionId;
    private LocalDateTime recurrenceScheduledAt;

    public Long getRecurringDefinitionId() { return recurringDefinitionId; }
    public LocalDateTime getRecurrenceScheduledAt() { return recurrenceScheduledAt; }
    public void setRecurringOccurrence(Long definitionId, LocalDateTime scheduledAt) {
        this.recurringDefinitionId = definitionId;
        this.recurrenceScheduledAt = scheduledAt;
    }

    @jakarta.persistence.Column(columnDefinition = "text")
    private String placementFailure;
    private java.time.LocalDateTime placementAttemptAt;

    public String getPlacementFailure() { return placementFailure; }
    public java.time.LocalDateTime getPlacementAttemptAt() { return placementAttemptAt; }
    public void placementFailed(String reason, java.time.LocalDateTime now) {
        placementFailure = reason;
        placementAttemptAt = now;
    }
    public void placementSucceeded() { placementFailure = null; }

    private String title;
    private LocalDateTime contentEditedAt;
    private String contentEditedBy;

    public LocalDateTime getContentEditedAt() { return contentEditedAt; }
    public String getContentEditedBy() { return contentEditedBy; }
    @Transient
    public String getDisplayTitle() { return title + (contentEditedAt == null ? "" : " (изм.)"); }
    public void markContentEdited(LocalDateTime at, String username) {
        contentEditedAt = at;
        contentEditedBy = username;
    }

    @Enumerated(EnumType.STRING) private TaskType type;

    private LocalDateTime startTime;

    private Integer estimatedWorkMinutes;
    private Integer remainingWorkMinutes;
    private java.time.LocalDate scheduledDay;
    private LocalDateTime scheduledStart;
    private LocalDateTime scheduledEnd;
    private String planningConflict;
    public Integer getEstimatedWorkMinutes() {
        return estimatedWorkMinutes;
    }
    public Integer getRemainingWorkMinutes() {
        return remainingWorkMinutes;
    }
    public java.time.LocalDate getScheduledDay() {
        return scheduledDay;
    }
    public LocalDateTime getScheduledStart() {
        return scheduledStart;
    }
    public LocalDateTime getScheduledEnd() {
        return scheduledEnd;
    }
    public String getPlanningConflict() {
        if (planningConflict != null)
            return planningConflict;
        if (status == TaskStatus.ASSIGNED && operator == null)
            return "У заявки в работе не указан исполнитель. Требуется исправление администратором";
        if (status == TaskStatus.ASSIGNED && startTime == null)
            return "Не задано исходное начало. Укажите дату в карточке";
        return null;
    }
    public void setPlanningConflict(String reason) {
        planningConflict = reason;
    }
    public void setEstimatedWorkMinutes(Integer minutes) {
        if (minutes != null && minutes < 1)
            throw new IllegalArgumentException("Трудозатраты должны быть положительными");
        if (!java.util.Objects.equals(estimatedWorkMinutes, minutes))
            remainingWorkMinutes = minutes;
        estimatedWorkMinutes = minutes;
    }
    public void plan(LocalDateTime start, LocalDateTime end, int remaining) {
        scheduledDay = start.toLocalDate();
        scheduledStart = start;
        scheduledEnd = end;
        remainingWorkMinutes = remaining;
    }
    public String getEstimatedWorkLabel() {
        return estimatedWorkMinutes == null ? "Не заданы" : estimatedWorkMinutes + " мин";
    }
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING) private RecurrenceUnit requestedDurationUnit;
    public RecurrenceUnit getRequestedDurationUnit(){
        if(durationMonths!=null)return RecurrenceUnit.MONTH;
        if(requestedDurationUnit!=null && requestedDurationUnit!=RecurrenceUnit.MONTH)return requestedDurationUnit;
        return durationMinutes>=1440&&durationMinutes%1440==0?RecurrenceUnit.DAY:RecurrenceUnit.MINUTE;
    }
    public void setRequestedDurationUnit(RecurrenceUnit unit){requestedDurationUnit=unit;}
    private int durationMinutes;
    private Integer durationMonths;

    public Integer getDurationMonths() {
        return durationMonths;
    }
    public void setDurationMonths(Integer durationMonths) {
        this.durationMonths = durationMonths;
    }

    @Transient
    public String getDurationLabel() {
        return switch(getRequestedDurationUnit()){
            case MONTH -> durationMonths+" мес.";
            case DAY -> durationMinutes/1440+" дн.";
            case HOUR -> durationMinutes/60+" ч";
            default -> durationMinutes+" мин";
        };
    }

    /** Момент поступления срочной заявки. */
    private LocalDateTime requestedAt;

    /**
     * Три отметки времени жизненного цикла заявки (день 48, замена старого
     * SLA 15/20 минут на метрику по реальным стадиям): когда заявку впервые
     * подали ({@code submittedAt}), когда она прошла одобрение/стала реальной
     * ({@code approvedAt} — для заявок без модерации, т.е. от самого админа
     * или системных источников, совпадает с submittedAt), и когда у неё
     * появился оператор-исполнитель ({@code claimedAt} — для адресованных
     * заявок совпадает с approvedAt, для висящих в общем списке — момент
     * "Взять" или автоназначения). Null, пока соответствующая стадия не
     * наступила.
     */
    private LocalDateTime submittedAt;
    private LocalDateTime approvedAt;
    private LocalDateTime claimedAt;

    /** Отдел, от которого заявка. */
    private String department;

    /** Необязательное описание — подробности, которые не поместились в название. */
    private String description;

    /**
     * Приоритет 0 (низший) — 7 (высший), у каждого своя цветовая легенда в интерфейсе (день 25). Ставит
     * создатель.
     */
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

    /** Факт завершения, сообщённый при внесении исторической заявки. */
    private LocalDateTime reportedCompletedAt;

    public LocalDateTime getReportedCompletedAt() {
        return reportedCompletedAt;
    }

    public void reopen() {
        completedAt = null;
        completedBy = null;
        reportedCompletedAt = null;
        completedOutsideShift = null;
        completionShiftStartAt = null;
        completionShiftEndAt = null;
        completionShiftSource = null;
    }

    public void setReportedCompletedAt(LocalDateTime reportedCompletedAt) {
        this.reportedCompletedAt = reportedCompletedAt;
    }

    @Transient
    public boolean isHistoricalEntry() {
        return reportedCompletedAt != null;
    }
    private LocalDateTime completionDueAt;
    private Boolean completedOutsideShift;
    private LocalDateTime completionShiftStartAt;
    private LocalDateTime completionShiftEndAt;
    private String completionShiftSource;

    public Boolean getCompletedOutsideShift() { return completedOutsideShift; }
    public LocalDateTime getCompletionShiftStartAt() { return completionShiftStartAt; }
    public LocalDateTime getCompletionShiftEndAt() { return completionShiftEndAt; }
    public String getCompletionShiftSource() { return completionShiftSource; }
    public void recordCompletionShift(boolean outside, LocalDateTime start, LocalDateTime end, String source) {
        completedOutsideShift = outside; completionShiftStartAt = start; completionShiftEndAt = end; completionShiftSource = source;
    }
    @Transient
    public String getCompletionShiftLabel() {
        if (completionShiftSource == null) return "Отметка смены при завершении не сохранялась";
        return switch (completionShiftSource) {
            case "CONFIRMED" -> "По сохранённой смене оператора";
            case "DEFAULT" -> "Без отметки смены: использовано 08:00–16:00";
            case "VACATION" -> "В день завершения отмечен отпуск";
            case "SICK" -> "В день завершения отмечен больничный";
            case "DAY_OFF" -> "В день завершения отмечен выходной";
            default -> "Источник смены неизвестен";
        };
    }


    /** Завершить может либо оператор, который ведёт задачу, либо создатель заявки. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "completed_by_id")
    @JsonIgnore
    private User completedBy;

    /** Комментарий админа при отклонении создания (день 36) — null, пока не REJECTED. */
    private String rejectionComment;

    /**
     * Обязательный комментарий, если плановую задачу ставят задним числом —
     * startTime в прошлом на момент создания/редактирования (день 49). Null,
     * если задача никогда не ставилась задним числом.
     */
    private String backdateComment;

    /**
     * Soft-delete (день 53) — true, если заявку "удалили"; физически строка
     * остаётся в БД. {@code @ColumnDefault} обязателен: это NOT NULL-поле
     * (примитивный boolean), а таблица на её стороне уже не пустая — без
     * дефолта `ddl-auto=update` упал бы на ALTER TABLE, как уже бывало с
     * другими обязательными полями (см. workflow-conventions).
     */
    @ColumnDefault("false")
    private boolean deleted = false;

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

    public void setType(TaskType type) { this.type = type; }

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

    public LocalDateTime getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(LocalDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }

    public LocalDateTime getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(LocalDateTime approvedAt) {
        this.approvedAt = approvedAt;
    }

    public LocalDateTime getClaimedAt() {
        return claimedAt;
    }

    public void setClaimedAt(LocalDateTime claimedAt) {
        this.claimedAt = claimedAt;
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
        TaskStatus previous=this.status;
        this.status=status;
        if(status!=TaskStatus.ASSIGNED && status!=TaskStatus.DONE){scheduledDay=null;scheduledStart=null;scheduledEnd=null;planningConflict=null;}
        if(status==TaskStatus.DONE)remainingWorkMinutes=0;
        if(status==TaskStatus.ASSIGNED && previous==TaskStatus.DONE){scheduledDay=null;scheduledStart=null;scheduledEnd=null;remainingWorkMinutes=estimatedWorkMinutes;}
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

    @Transient
    public LocalDateTime getCompletionDeadline() {
        return completionDueAt != null ? completionDueAt : getEndTime();
    }

    @Transient
    public boolean isCarriedOver() {
        return completionDueAt != null && status == TaskStatus.ASSIGNED;
    }

    public void setCompletionDueAt(LocalDateTime completionDueAt) {
        this.completionDueAt = completionDueAt;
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

    public String getBackdateComment() {
        return backdateComment;
    }

    public void setBackdateComment(String backdateComment) {
        this.backdateComment = backdateComment;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public void setDeleted(boolean deleted) {
        this.deleted = deleted;
    }

    @Transient
    public String getCompletedByUsername() {
        return completedBy != null ? completedBy.getUsername() : null;
    }

    @Transient
    public LocalDateTime getEndTime() {
        if (startTime == null) return null;
        if (durationMonths != null) return startTime.plusMonths(durationMonths);
        return durationMinutes < 1440
                ? com.karyakina.service.WorkCalendar.addWorkingMinutes(startTime, durationMinutes)
                : startTime.plusMinutes(durationMinutes);
    }

    /** Стадия 1: создание → одобрение, в минутах. Null, пока submittedAt или approvedAt не заданы. */
    @Transient
    public Long getApprovalStageMinutes() {
        if (submittedAt == null || approvedAt == null) {
            return null;
        }
        return Duration.between(submittedAt, approvedAt).toMinutes();
    }

    /** Стадия 2: одобрение → появление исполнителя, в минутах. 0 для адресованных заявок (approvedAt==claimedAt). */
    @Transient
    public Long getClaimStageMinutes() {
        if (isHistoricalEntry() || approvedAt == null || claimedAt == null) {
            return null;
        }
        return Duration.between(approvedAt, claimedAt).toMinutes();
    }

    /**
     * Стадия 3: насколько факт.завершение разошлось с теоретическим концом
     * (startTime + durationMinutes) — положительное число значит завершили
     * позже плана, отрицательное — раньше. Null, пока не завершена.
     */
    @Transient
    public Long getCompletionDeltaMinutes() {
        if (completedAt == null || getCompletionDeadline() == null) {
            return null;
        }
        return Duration.between(getCompletionDeadline(), completedAt).toMinutes();
    }

    @Override
    public String toString() {
        return String.format("[%s] #%d %s (%s - %s, %d мин)",
                type, id, title, startTime, getEndTime(), durationMinutes);
    }
}
