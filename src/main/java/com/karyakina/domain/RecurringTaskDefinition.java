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

import java.time.LocalDate;

@Entity
public class RecurringTaskDefinition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;

    private int durationMinutes;
    private Integer durationMonths;

    public Integer getDurationMonths() { return durationMonths; }
    public void setDurationMonths(Integer durationMonths) { this.durationMonths = durationMonths; }

    private int intervalAmount;

    @Enumerated(EnumType.STRING)
    private RecurrenceUnit recurrenceUnit;

    /** Отдел и приоритет — как у обычной заявки (день 24), чтобы размещаемые экземпляры их наследовали. */
    private String department;

    private int priority;

    /**
     * Кому адресовать каждый размещаемый экземпляр. Null — для системных источников
     * (импорт из файла): там нет человека, который выбирает оператора, система сама
     * берёт наименее загруженного (см. RecurringPlacementService).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "addressed_to_id")
    @JsonIgnore
    private User addressedTo;

    /** Кто завёл цикл — null для импортированных из файла. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_id")
    @JsonIgnore
    private User createdBy;

    /**
     * Дата, начиная с которой в следующий раз нужно искать место для этой
     * задачи. Null означает "ещё ни разу не распределялась".
     */
    private LocalDate nextDueDate;
    private java.time.LocalDateTime nextDueAt;

    public java.time.LocalDateTime getNextDueAt() { return nextDueAt; }
    public void setNextDueAt(java.time.LocalDateTime nextDueAt) { this.nextDueAt = nextDueAt; }

    public boolean isSubdaily() {
        return recurrenceUnit == RecurrenceUnit.MINUTE || recurrenceUnit == RecurrenceUnit.HOUR;
    }

    public boolean isDue(java.time.LocalDateTime now) {
        if (nextDueAt != null) return !nextDueAt.isAfter(now);
        return nextDueDate == null || !nextDueDate.isAfter(now.toLocalDate());
    }

    protected RecurringTaskDefinition() {
    }

    public RecurringTaskDefinition(String title, int durationMinutes, int intervalAmount, RecurrenceUnit recurrenceUnit) {
        this.title = title;
        this.durationMinutes = durationMinutes;
        this.intervalAmount = intervalAmount;
        this.recurrenceUnit = recurrenceUnit;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public int getIntervalAmount() {
        return intervalAmount;
    }

    public RecurrenceUnit getRecurrenceUnit() {
        return recurrenceUnit;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public User getAddressedTo() {
        return addressedTo;
    }

    public void setAddressedTo(User addressedTo) {
        this.addressedTo = addressedTo;
    }

    public User getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(User createdBy) {
        this.createdBy = createdBy;
    }

    public LocalDate getNextDueDate() {
        return nextDueDate;
    }

    public void setNextDueDate(LocalDate nextDueDate) {
        this.nextDueDate = nextDueDate;
    }

    /**
     * Следующая дата после {@code from} с учётом периодичности. Распределение само
     * запускается не чаще раза в день (ночная джоба/кнопка), поэтому MINUTE и HOUR
     * физически не могут сработать чаще раза в сутки — честно округляем их до
     * "на следующий день", а не делаем вид, что секундная точность достижима.
     */
    @Transient
    public LocalDate advanceDate(LocalDate from) {
        return switch (recurrenceUnit) {
            case MINUTE, HOUR -> from.plusDays(1);
            case DAY -> from.plusDays(intervalAmount);
            case MONTH -> from.plusMonths(intervalAmount);
            case YEAR -> from.plusYears(intervalAmount);
        };
    }

    @Transient
    public String getUnitLabel() {
        return switch (recurrenceUnit) {
            case MINUTE -> "мин.";
            case HOUR -> "ч.";
            case DAY -> "дн.";
            case MONTH -> "мес.";
            case YEAR -> "г.";
        };
    }
}
