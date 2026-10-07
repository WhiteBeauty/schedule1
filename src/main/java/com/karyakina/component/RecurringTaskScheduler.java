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

    /** Каждый день в 02:00 — до начала рабочего дня, чтобы к 8:00 расписание было уже готово. */
    @Scheduled(cron = "0 0 2 * * *")
    public void distributeDueRecurringTasks() {
        int placed = recurringPlacementService.placeDueRecurringTasks();
        log.info("Автораспределение повторяющихся задач: размещено {}", placed);
    }
}
