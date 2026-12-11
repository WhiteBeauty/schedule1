package com.karyakina.dto;

import com.karyakina.domain.RecurrenceUnit;
import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;

public class TaskRequest {
    private Integer estimatedWorkMinutes;
    @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
    private java.time.LocalDateTime completionDueAt;
    public Integer getEstimatedWorkMinutes(){return estimatedWorkMinutes;}
    public void setEstimatedWorkMinutes(Integer minutes){estimatedWorkMinutes=minutes;}
    public java.time.LocalDateTime getCompletionDueAt(){return completionDueAt;}
    public void setCompletionDueAt(java.time.LocalDateTime due){completionDueAt=due;}
    private String changeComment;
    public String getChangeComment() {
        return changeComment;
    }
    public void setChangeComment(String value) {
        changeComment = value;
    }

    private java.util.List<org.springframework.web.multipart.MultipartFile> attachments = java.util.List.of();
    private java.util.List<String> attachmentIds = java.util.List.of();
    @com.fasterxml.jackson.annotation.JsonIgnore
    public java.util.List<org.springframework.web.multipart.MultipartFile> getAttachments() {
        return attachments;
    }
    public void setAttachments(java.util.List<org.springframework.web.multipart.MultipartFile> value) {
        attachments = value == null ? java.util.List.of() : value;
    }
    @com.fasterxml.jackson.annotation.JsonIgnore
    public java.util.List<String> getAttachmentIds() {
        return attachmentIds;
    }
    public void setAttachmentIds(java.util.List<String> value) {
        attachmentIds = value == null ? java.util.List.of() : value;
    }

    private String title;

    @DateTimeFormat(pattern = "yyyy-MM-dd'T'HH:mm") private LocalDateTime startTime;

    @DateTimeFormat(pattern = "yyyy-MM-dd'T'HH:mm") private LocalDateTime completedAt;

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    private int durationMinutes = 15;
    private RecurrenceUnit durationUnit = RecurrenceUnit.MINUTE;

    public RecurrenceUnit getDurationUnit() {
        return durationUnit;
    }
    public void setDurationUnit(RecurrenceUnit durationUnit) {
        this.durationUnit = durationUnit;
    }

    public int durationInMinutes() {
        if (durationMinutes < 1)
            throw new IllegalArgumentException("Длительность должна быть положительной");
        if (durationUnit == null || durationUnit == RecurrenceUnit.MINUTE)
            return durationMinutes;
        if (durationUnit != RecurrenceUnit.HOUR && durationUnit != RecurrenceUnit.DAY
            && durationUnit != RecurrenceUnit.MONTH) {
            throw new IllegalArgumentException("Укажите длительность в минутах, часах, днях или месяцах");
        }
        int multiplier = switch (durationUnit) {
            case HOUR -> 60;
            case DAY -> 1440;
            case MONTH -> 43200;
            default -> throw new IllegalArgumentException("Неподдерживаемая единица длительности");
        };
        long minutes = (long) durationMinutes * multiplier;
        if (minutes > Integer.MAX_VALUE) throw new IllegalArgumentException("Слишком большая длительность");
        return (int) minutes;
    }

    public Integer durationMonths() {
        return durationUnit == RecurrenceUnit.MONTH ? durationMinutes :
                null;
        }

        private String department;

        /** Необязательные подробности к заявке. */
        private String description;

        /**
         * Обязателен, только если startTime в прошлом — причина, почему задачу ставят задним числом (день
         * 49).
         */
        private String backdateComment;

        private int priority;

        /** Кому адресована заявка — null для срочной означает "в общий список, без адресата". */
        private Long addressedToId;

        /** Чекбокс «Цикличная» в форме плановой задачи — только для плановой заявки. */
        private boolean recurring;

        private int intervalAmount = 1;

        private RecurrenceUnit recurrenceUnit = RecurrenceUnit.MONTH;

        public boolean isRecurring() {
            return recurring;
        }

        public void setRecurring(boolean recurring) {
            this.recurring = recurring;
        }

        public int getIntervalAmount() {
            return intervalAmount;
        }

        public void setIntervalAmount(int intervalAmount) {
            this.intervalAmount = intervalAmount;
        }

        public RecurrenceUnit getRecurrenceUnit() {
            return recurrenceUnit;
        }

        public void setRecurrenceUnit(RecurrenceUnit recurrenceUnit) {
            this.recurrenceUnit = recurrenceUnit;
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

        public String getBackdateComment() {
            return backdateComment;
        }

        public void setBackdateComment(String backdateComment) {
            this.backdateComment = backdateComment;
        }

        public int getPriority() {
            return priority;
        }

        public void setPriority(int priority) {
            this.priority = priority;
        }

        public Long getAddressedToId() {
            return addressedToId;
        }

        public void setAddressedToId(Long addressedToId) {
            this.addressedToId = addressedToId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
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
    }
