package com.karyakina.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"operatorId", "taskId", "kind"}))
public class PerformanceAdjustment {
    public enum Kind { BONUS, PENALTY }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long operatorId;
    private Long taskId;
    private Long taskNumber;
    private String taskTitle;
    @Enumerated(EnumType.STRING) private Kind kind;
    @Column(precision = 6, scale = 2, nullable = false) private BigDecimal amount;
    @Column(columnDefinition = "text") private String reason;
    private LocalDateTime awardedAt;
    private LocalDateTime cancelledAt;
    private String cancelledBy;
    @Column(columnDefinition = "text") private String cancellationReason;

    protected PerformanceAdjustment() {}

    public PerformanceAdjustment(Long operatorId, Long taskId, Long taskNumber, String taskTitle, Kind kind,
        BigDecimal amount, String reason, LocalDateTime awardedAt) {
        this.operatorId = operatorId;
        this.taskId = taskId;
        this.taskNumber = taskNumber;
        this.taskTitle = taskTitle;
        this.kind = kind;
        this.amount = amount;
        this.reason = reason;
        this.awardedAt = awardedAt;
    }

    public void revisePositiveAmount(BigDecimal amount, String reason) {
        if (kind == Kind.BONUS && cancelledAt == null) {
            this.amount = amount;
            this.reason = reason;
        }
    }
    public Long getId() {
        return id;
    }
    public Long getOperatorId() {
        return operatorId;
    }
    public Long getTaskId() {
        return taskId;
    }
    public Long getTaskNumber() {
        return taskNumber;
    }
    public String getTaskTitle() {
        return taskTitle;
    }
    public Kind getKind() {
        return kind;
    }
    public BigDecimal getAmount() {
        return amount;
    }
    public String getReason() {
        return reason;
    }
    public LocalDateTime getAwardedAt() {
        return awardedAt;
    }
    public LocalDateTime getCancelledAt() {
        return cancelledAt;
    }
    public String getCancelledBy() {
        return cancelledBy;
    }
    public String getCancellationReason() {
        return cancellationReason;
    }
}
