package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

/** Сервер задаёт исходный отсчёт; часовой пояс компьютера пользователя его не меняет. */
@Component("deadlineView")
public class DeadlineView {
    private final Clock clock;
    public DeadlineView(Clock clock) { this.clock = clock; }
    public State forTask(SupportTask task) {
        var due = task.getCompletionDeadline();
        if (due == null || task.getStatus() == TaskStatus.DUPLICATE
                || task.getStatus() == TaskStatus.CANCELLED || task.getStatus() == TaskStatus.REJECTED)
            return new State(null, false, "Нет активного срока", "inactive");
        boolean running = task.getStatus() != TaskStatus.DONE;
        var reference = running ? LocalDateTime.now(clock) : task.getCompletedAt();
        if (reference == null) return new State(null, false, "Нет данных о завершении", "inactive");
        long seconds = Duration.between(reference, due).getSeconds();
        return new State(seconds, running, label(seconds, running),
                seconds < 0 ? "overdue" : seconds <= 86400 && running ? "due-soon" : "within");
    }
    public static String label(long seconds, boolean running) {
        String prefix = seconds < 0 ? "Просрочка: " : running ? "До срока: " : "Завершена раньше на ";
        if (seconds == 0 && !running) return "Завершена точно в срок";
        long value = Math.abs(seconds);
        if (value < 60) return prefix + "менее 1 мин";
        long minutes = value / 60;
        return prefix + (minutes >= 1440 ? minutes / 1440 + " дн. " : "")
                + (minutes >= 60 ? minutes / 60 % 24 + " ч " : "") + minutes % 60 + " мин";
    }
    public record State(Long seconds, boolean running, String label, String state) {}
}
