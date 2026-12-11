package com.karyakina.domain;
import jakarta.persistence.*;
import java.time.*;
@Entity
public class AbsenceReturnRequest {
    public enum State { PENDING, APPROVED, REJECTED }
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long operatorId;
    private String operatorName;
    private LocalDate workDate;
    private LocalTime startsAt;
    private LocalTime endsAt;
    private String requestedBy;
    private LocalDateTime requestedAt;
    @Enumerated(EnumType.STRING) private State state;
    private String decidedBy;
    private LocalDateTime decidedAt;
    @Column(columnDefinition = "text") private String reason;
    private LocalDate effectiveDate;
    private LocalTime effectiveStart;
    private LocalTime effectiveEnd;
    protected AbsenceReturnRequest() {}
    public AbsenceReturnRequest(
        User operator, User actor, LocalDate date, LocalTime start, LocalTime end, LocalDateTime now) {
        operatorId = operator.getId();
        operatorName = operator.getUsername();
        requestedBy = actor.getUsername();
        workDate = date;
        startsAt = start;
        endsAt = end;
        requestedAt = now;
        state = State.PENDING;
    }
    public Long getId() {
        return id;
    }
    public Long getOperatorId() {
        return operatorId;
    }
    public String getOperatorName() {
        return operatorName;
    }
    public LocalDate getWorkDate() {
        return workDate;
    }
    public LocalTime getStartsAt() {
        return startsAt;
    }
    public LocalTime getEndsAt() {
        return endsAt;
    }
    public State getState() {
        return state;
    }
    public String getReason() {
        return reason;
    }
    public String getDecidedBy() {
        return decidedBy;
    }
    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }
    public LocalTime getEffectiveStart() {
        return effectiveStart;
    }
    public LocalTime getEffectiveEnd() {
        return effectiveEnd;
    }
    public void decide(User actor, boolean approved, String reason, LocalDate date, LocalTime start,
        LocalTime end, LocalDateTime now) {
        state = approved ? State.APPROVED : State.REJECTED;
        decidedBy = actor.getUsername();
        decidedAt = now;
        this.reason = reason;
        if (approved) {
            effectiveDate = date;
            effectiveStart = start;
            effectiveEnd = end;
        }
    }
}
