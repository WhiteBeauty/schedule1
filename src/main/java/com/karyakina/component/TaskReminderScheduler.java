package com.karyakina.component;

import com.karyakina.service.TaskReminderService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class TaskReminderScheduler {
    private final TaskReminderService reminders;

    public TaskReminderScheduler(TaskReminderService reminders) { this.reminders = reminders; }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void deliver() { reminders.deliverDue(); }
}
