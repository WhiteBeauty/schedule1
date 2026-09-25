package com.karyakina.model;

import java.time.LocalDateTime;

public class SupportTask {

    private final int id;
    private final String title;
    private final TaskType type;
    private LocalDateTime startTime;
    private final int durationMinutes;

    public SupportTask(int id, String title, TaskType type, LocalDateTime startTime, int durationMinutes) {
        this.id = id;
        this.title = title;
        this.type = type;
        this.startTime = startTime;
        this.durationMinutes = durationMinutes;
    }

    public int getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public TaskType getType() {
        return type;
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

    public LocalDateTime getEndTime() {
        return startTime.plusMinutes(durationMinutes);
    }

    @Override
    public String toString() {
        return String.format("[%s] #%d %s (%s - %s, %d мин)",
                type, id, title, startTime, getEndTime(), durationMinutes);
    }
}
