package com.karyakina.dto;
import com.karyakina.domain.TaskType;
import java.time.*;
import java.time.format.DateTimeFormatter;
/** Одна активная карточка либо историческая отметка. Это не новая заявка. */
public record CalendarEntry(Long id, Long number, String title, int priority, TaskType type,
    String operatorName, LocalDateTime start, LocalDateTime end, LocalDateTime deadline, boolean history,
    boolean done, boolean canOpen, boolean started, boolean overdue, boolean dueSoon, String conflict) {
    public String getTimeLabel() {
        var format = DateTimeFormatter.ofPattern("HH:mm");
        if (history)
            return "В работе с " + start.format(format);
        if (done)
            return "Завершена " + start.format(format);
        return start.format(format) + (end == null ? "" : "–" + end.format(format));
    }
}
