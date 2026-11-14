package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"taskId", "operatorId"}))
public class TaskOffer {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long taskId;
    private Long operatorId;
    private LocalDateTime offeredAt;
    private LocalDateTime answerBy;
    private LocalDateTime acceptedAt;
    private LocalDateTime declinedAt;
    private LocalDateTime excusedAt;
    @Column(columnDefinition = "text")
    private String excuse;
    private String excusedBy;

    protected TaskOffer() {}

    public TaskOffer(Long taskId, Long operatorId, LocalDateTime offeredAt, LocalDateTime answerBy) {
        this.taskId = taskId;
        this.operatorId = operatorId;
        this.offeredAt = offeredAt;
        this.answerBy = answerBy;
    }

    public boolean isPendingAt(LocalDateTime now) {
        return acceptedAt == null && declinedAt == null && excusedAt == null && answerBy.isAfter(now);
    }

    public void accept(LocalDateTime now) { acceptedAt = now; }
    public void decline(LocalDateTime now) { declinedAt = now; }

    public void excuse(LocalDateTime now, String reason, String admin) {
        excusedAt = now;
        excuse = reason;
        excusedBy = admin;
    }

    public Long getId() { return id; }
    public Long getTaskId() { return taskId; }
    public Long getOperatorId() { return operatorId; }
    public LocalDateTime getOfferedAt() { return offeredAt; }
    public LocalDateTime getAnswerBy() { return answerBy; }
    public LocalDateTime getAcceptedAt() { return acceptedAt; }
    public LocalDateTime getDeclinedAt() { return declinedAt; }
    public LocalDateTime getExcusedAt() { return excusedAt; }
    public String getExcuse() { return excuse; }
    public String getExcusedBy() { return excusedBy; }
}
