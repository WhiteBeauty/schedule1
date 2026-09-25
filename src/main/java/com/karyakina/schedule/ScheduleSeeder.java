package com.karyakina.schedule;

import com.karyakina.model.SupportTask;
import com.karyakina.model.TaskType;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class ScheduleSeeder implements CommandLineRunner {

    private final Schedule schedule;

    public ScheduleSeeder(Schedule schedule) {
        this.schedule = schedule;
    }

    @Override
    public void run(String... args) {
        LocalDateTime today9am = LocalDateTime.now().withHour(9).withMinute(0).withSecond(0).withNano(0);

        schedule.addPlannedTask(new SupportTask(1, "Обновление ПО на серверах", TaskType.PLANNED, today9am, 60));
        schedule.addPlannedTask(new SupportTask(2, "Резервное копирование БД", TaskType.PLANNED, today9am.plusHours(1), 30));
        schedule.addPlannedTask(new SupportTask(3, "Профилактика сети", TaskType.PLANNED, today9am.plusHours(2), 45));
    }
}
