package com.karyakina.component;

import com.karyakina.service.ScheduleService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Переход к ручному пулу. Повторный запуск не меняет уже переведённые заявки. */
@Component
@Order(30)
public class PendingApprovalMigration implements CommandLineRunner {
    private final ScheduleService schedule;

    public PendingApprovalMigration(ScheduleService schedule) {
        this.schedule = schedule;
    }

    @Override
    public void run(String... args) {
        for (var task : schedule.getPendingApprovalTasks()) {
            schedule.releasePendingToPool(task.getId());
        }
    }
}
