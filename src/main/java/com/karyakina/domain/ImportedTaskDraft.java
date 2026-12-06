package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** Нераспределённая строка импорта. Опубликованная строка сохраняется для защиты от повторной отправки. */
@Entity
public class ImportedTaskDraft {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long ownerId;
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
    private int durationMinutes;
    private LocalDateTime startTime;
    private Long publishedTaskId;
    protected ImportedTaskDraft() {}
    public ImportedTaskDraft(Long ownerId, String title, int durationMinutes, LocalDateTime startTime) {
        this.ownerId = ownerId; this.title = title; this.durationMinutes = durationMinutes; this.startTime = startTime;
    }
    public Long getId() { return id; }
    public Long getOwnerId() { return ownerId; }
    public String getTitle() { return title; }
    public int getDurationMinutes() { return durationMinutes; }
    public LocalDateTime getStartTime() { return startTime; }
    public Long getPublishedTaskId() { return publishedTaskId; }
    public void publishedAs(Long taskId) { this.publishedTaskId = taskId; }
}
