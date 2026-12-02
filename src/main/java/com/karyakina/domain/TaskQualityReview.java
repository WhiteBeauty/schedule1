package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
public class TaskQualityReview {
    @Id
    private Long taskId;
    private String requestedBy;
    private LocalDateTime requestedAt;
    @Column(columnDefinition = "text")
    private String requestReason;
    private String reviewedBy;
    private LocalDateTime reviewedAt;
    private Boolean operatorFault;
    private Long evaluatedOperatorId;

    public Long getEvaluatedOperatorId() { return evaluatedOperatorId; }
    public void setEvaluatedOperatorId(Long id) { evaluatedOperatorId = id; }
    @Column(columnDefinition = "text")
    private String decisionReason;

    protected TaskQualityReview() {}

    public TaskQualityReview(Long taskId, String requestedBy, LocalDateTime requestedAt, String reason) {
        this.taskId = taskId;
        this.requestedBy = requestedBy;
        this.requestedAt = requestedAt;
        this.requestReason = reason;
    }

    public void decide(String admin, LocalDateTime now, boolean fault, String reason) {
        this.reviewedBy = admin;
        this.reviewedAt = now;
        this.operatorFault = fault;
        this.decisionReason = reason;
    }

    public Long getTaskId() { return taskId; }
    public String getRequestedBy() { return requestedBy; }
    public LocalDateTime getRequestedAt() { return requestedAt; }
    public String getRequestReason() { return requestReason; }
    public String getReviewedBy() { return reviewedBy; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public Boolean getOperatorFault() { return operatorFault; }
    public String getDecisionReason() { return decisionReason; }
}
