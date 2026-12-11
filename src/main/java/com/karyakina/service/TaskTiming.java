package com.karyakina.service;
import com.karyakina.domain.SupportTask;
import com.karyakina.dto.TaskRequest;
import java.time.*;
import org.springframework.stereotype.Service;
@Service
public class TaskTiming {
    private final SettingsService settings;
    private final Clock clock;
    public TaskTiming(SettingsService settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }
    /** Срок и трудозатраты независимы. Сегодня является первым днём периода. */
    public static LocalDateTime relativeDeadline(LocalDateTime start, int minutes, Integer months) {
        return relativeDeadline(start, minutes, months,
            months != null ? com.karyakina.domain.RecurrenceUnit.MONTH
                           : com.karyakina.domain.RecurrenceUnit.MINUTE);
    }
    public static LocalDateTime relativeDeadline(
        LocalDateTime start, int minutes, Integer months, com.karyakina.domain.RecurrenceUnit unit) {
        if (months != null)
            return start.plusMonths(months).toLocalDate().minusDays(1).atTime(16, 0);
        if (unit == com.karyakina.domain.RecurrenceUnit.DAY)
            return start.toLocalDate().plusDays(minutes / 1440 - 1).atTime(16, 0);
        return start.plusMinutes(minutes);
    }
    public void initialize(SupportTask task, TaskRequest request) {
        var start = task.getStartTime() == null ? LocalDateTime.now(clock) : task.getStartTime();
        var due = request.getCompletionDueAt() != null
            ? request.getCompletionDueAt()
            : relativeDeadline(
                start, task.getDurationMinutes(), task.getDurationMonths(), request.getDurationUnit());
        task.setCompletionDueAt(due);
        task.setEstimatedWorkMinutes(request.getEstimatedWorkMinutes() == null
                ? settings.getDefaultWorkMinutes()
                : request.getEstimatedWorkMinutes());
    }
}
