package com.karyakina.component;

import com.karyakina.service.ScheduleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Автоматическое назначение просроченных срочных заявок (день 38) — таймер
 * на взятие зависит от приоритета (см. ScheduleService.claimTimeoutMinutes),
 * самый короткий — 5 минут, поэтому проверяем часто. Кнопка на общем списке
 * — тот же вызов вручную, для демонстрации без ожидания минутного тика.
 */
@Component
public class UrgentAutoAssignScheduler {

    private static final Logger log = LoggerFactory.getLogger(UrgentAutoAssignScheduler.class);

    private final ScheduleService scheduleService;

    public UrgentAutoAssignScheduler(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @Scheduled(fixedRate = 60_000)
    public void autoAssignOverdueUrgentTasks() {
        int assigned = scheduleService.autoAssignOverdueUrgentTasks();
        if (assigned > 0) {
            log.info("Автоназначение просроченных срочных заявок: назначено {}", assigned);
        }
    }
}
