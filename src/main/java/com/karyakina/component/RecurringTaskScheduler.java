package com.karyakina.component;

import com.karyakina.service.RecurringPlacementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Автоматический запуск распределения повторяющихся задач — чтобы не
 * нажимать кнопку "Распределить по расписанию" руками каждый день.
 * Кнопка на странице никуда не делась (удобна для демонстрации и ручного
 * запуска вне расписания), это просто тот же вызов по таймеру.
 */
@Component
public class RecurringTaskScheduler {

    private static final Logger log = LoggerFactory.getLogger(RecurringTaskScheduler.class);

    private final RecurringPlacementService recurringPlacementService;

    public RecurringTaskScheduler(RecurringPlacementService recurringPlacementService) {
        this.recurringPlacementService = recurringPlacementService;
    }

    /** Проверяет наступившие повторы раз в минуту, включая повторы с минутным интервалом. */
    @Scheduled(fixedDelay = 60_000)
    public void distributeDueRecurringTasks() {
        int placed = recurringPlacementService.placeDueRecurringTasks();
        if (placed > 0) {
            log.info("Автораспределение повторяющихся задач: размещено {}", placed);
        }
    }
}
