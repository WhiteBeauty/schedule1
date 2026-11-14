package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"operatorId", "workDate"}))
public class OperatorShift {
    public enum Status {
        PRESENT("Подтверждённая смена"), VACATION("Отпуск"), SICK("Больничный"), DAY_OFF("Выходной");

        private final String label;

        Status(String label) { this.label = label; }

        public String getLabel() { return label; }
    }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long operatorId;
    private LocalDate workDate;
    @Enumerated(EnumType.STRING)
    private Status status;
    private LocalTime startsAt;
    private LocalTime endsAt;

    protected OperatorShift() {}

    public OperatorShift(Long operatorId, LocalDate workDate) {
        this.operatorId = operatorId;
        this.workDate = workDate;
    }

    public void update(Status status, LocalTime startsAt, LocalTime endsAt) {
        this.status = status;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    public LocalDate getWorkDate() { return workDate; }
    public Status getStatus() { return status; }
    public LocalTime getStartsAt() { return startsAt; }
    public LocalTime getEndsAt() { return endsAt; }
}
