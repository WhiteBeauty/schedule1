package com.karyakina.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** Временное вложение принадлежит автору; после отправки — заявке или шаблону повторения. */
@Entity
public class TaskAttachment {
    @Id private String id;
    private Long ownerId;
    private Long taskId;
    private Long recurringDefinitionId;
    private String filename;
    private String contentType;
    private long size;
    private LocalDateTime expiresAt;
    @Basic(fetch = FetchType.LAZY) @Column(nullable = false) private byte[] content;
    protected TaskAttachment() {}
    public TaskAttachment(
        String id, Long ownerId, String filename, String type, byte[] content, LocalDateTime expiresAt) {
        this.id = id;
        this.ownerId = ownerId;
        this.filename = filename;
        this.contentType = type;
        this.content = content;
        this.size = content.length;
        this.expiresAt = expiresAt;
    }
    public String getId() {
        return id;
    }
    public Long getOwnerId() {
        return ownerId;
    }
    public Long getTaskId() {
        return taskId;
    }
    public Long getRecurringDefinitionId() {
        return recurringDefinitionId;
    }
    public String getFilename() {
        return filename;
    }
    public String getContentType() {
        return contentType;
    }
    public long getSize() {
        return size;
    }
    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }
    public byte[] getContent() {
        return content;
    }
    public boolean isImage() {
        return contentType.startsWith("image/");
    }
    public boolean isDraft() {
        return taskId == null && recurringDefinitionId == null;
    }
    public void attach(Long taskId, Long definitionId) {
        this.taskId = taskId;
        this.recurringDefinitionId = definitionId;
        this.expiresAt = null;
    }
}
