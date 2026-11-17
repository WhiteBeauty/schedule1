package com.karyakina.component;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.service.ScheduleService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@org.springframework.core.annotation.Order(20)
public class ScheduleSeeder implements CommandLineRunner {

    private final SupportTaskRepository repository;
    private final ScheduleService scheduleService;

    public ScheduleSeeder(SupportTaskRepository repository, ScheduleService scheduleService) {
        this.repository = repository;
        this.scheduleService = scheduleService;
    }

    @Override
    public void run(String... args) {
        if (repository.count() > 0) {
            return;
        }

        LocalDateTime today9am = LocalDateTime.now().withHour(9).withMinute(0).withSecond(0).withNano(0);

        scheduleService.addPlannedTask(new SupportTask("Проверка сервера обновлений", TaskType.PLANNED, today9am, 20));
        scheduleService.addPlannedTask(new SupportTask("Резервное копирование БД", TaskType.PLANNED, today9am.plusMinutes(20), 15));
        scheduleService.addPlannedTask(new SupportTask("Профилактика сети", TaskType.PLANNED, today9am.plusMinutes(35), 20));
    }
}
