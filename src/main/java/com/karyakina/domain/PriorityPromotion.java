package com.karyakina.domain;
import jakarta.persistence.*;
import java.time.LocalDateTime;
@Entity
public class PriorityPromotion {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long operatorId;
    private String approvedBy;
    private int previousPriority;
    private int newPriority;
    private double coefficient;
    private long qualifyingTasks;
    private LocalDateTime approvedAt;
    protected PriorityPromotion() {}
    public PriorityPromotion(
        Long operatorId, String admin, int previous, double coefficient, long count, LocalDateTime at) {
        this.operatorId = operatorId;
        this.approvedBy = admin;
        this.previousPriority = previous;
        this.newPriority = previous + 1;
        this.coefficient = coefficient;
        this.qualifyingTasks = count;
        this.approvedAt = at;
    }
    public Long getId() {
        return id;
    }
    public Long getOperatorId() {
        return operatorId;
    }
    public String getApprovedBy() {
        return approvedBy;
    }
    public int getPreviousPriority() {
        return previousPriority;
    }
    public int getNewPriority() {
        return newPriority;
    }
    public double getCoefficient() {
        return coefficient;
    }
    public long getQualifyingTasks() {
        return qualifyingTasks;
    }
    public LocalDateTime getApprovedAt() {
        return approvedAt;
    }
}
