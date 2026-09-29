package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Интеграционный тест: ScheduleService теперь работает через реальный
 * SupportTaskRepository и настоящую БД, поэтому это уже не чистый юнит-тест,
 * а проверка с поднятым Spring-контекстом. @Transactional откатывает
 * изменения после каждого теста, чтобы не засорять базу тестовыми данными.
 */
@SpringBootTest
@Transactional
class ScheduleServiceTest {

    @Autowired
    private ScheduleService scheduleService;

    /** Фиксированные часы — иначе тесты на SLA были бы недетерминированными в зависимости от реального времени запуска. */
    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedTestClock() {
            LocalDateTime mondayTenAm = LocalDateTime.now()
                    .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                    .withHour(10).withMinute(0).withSecond(0).withNano(0);
            return Clock.fixed(mondayTenAm.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    @Test
    void plannedTasksWithoutOverlapKeepTheirTime() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 20);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm.plusMinutes(20), 15);

        scheduleService.addPlannedTask(taskA);
        scheduleService.addPlannedTask(taskB);

        assertEquals(nineAm, taskA.getStartTime());
        assertEquals(nineAm.plusMinutes(20), taskB.getStartTime());
    }

    @Test
    void overlappingPlannedTaskGetsPushedAfterThePreviousOne() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 20);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm.plusMinutes(10), 15);

        scheduleService.addPlannedTask(taskA);
        scheduleService.addPlannedTask(taskB);

        assertEquals(nineAm.plusMinutes(20), taskB.getStartTime());
    }

    @Test
    void urgentTaskPushesOverlappingPlannedTaskEvenIfPlannedStartedEarlier() {
        SupportTask planned = new SupportTask("Planned", TaskType.PLANNED, nineAm, 20);
        SupportTask urgent = new SupportTask("Urgent", TaskType.URGENT, nineAm.plusMinutes(10), 15);

        scheduleService.addPlannedTask(planned);
        scheduleService.addUrgentTask(urgent);

        assertEquals(nineAm.plusMinutes(10), urgent.getStartTime());
        assertEquals(urgent.getEndTime(), planned.getStartTime());
    }

    @Test
    void plannedTaskLongerThanTwentyMinutesIsRejected() {
        SupportTask tooLong = new SupportTask("Слишком долго", TaskType.PLANNED, nineAm, 25);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(tooLong));
    }

    @Test
    void urgentTaskDoesNotPushAnAlreadyScheduledUrgentTask() {
        SupportTask first = new SupportTask("First urgent", TaskType.URGENT, nineAm, 15);
        SupportTask second = new SupportTask("Second urgent", TaskType.URGENT, nineAm.plusMinutes(10), 10);

        scheduleService.addUrgentTask(first);
        scheduleService.addUrgentTask(second);

        assertEquals(nineAm, first.getStartTime());
        assertEquals(first.getEndTime(), second.getStartTime());
    }

    @Test
    void urgentTaskLongerThanTwentyMinutesIsRejected() {
        SupportTask tooLong = new SupportTask("Слишком долго", TaskType.URGENT, null, 25);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addUrgentTask(tooLong));
    }

    @Test
    void urgentTaskWithoutBacklogHasNoSlaBreach() {
        SupportTask urgent = new SupportTask("Быстрый фикс", TaskType.URGENT, null, 10);

        scheduleService.addUrgentTask(urgent);

        assertEquals(0L, urgent.getReactionMinutes());
        assertFalse(urgent.isSlaBreached());
    }

    @Test
    void secondUrgentTaskQueuedBehindFirstBreachesSla() {
        SupportTask first = new SupportTask("Первая", TaskType.URGENT, null, 20);
        SupportTask second = new SupportTask("Вторая", TaskType.URGENT, null, 10);

        scheduleService.addUrgentTask(first);
        scheduleService.addUrgentTask(second);

        assertFalse(first.isSlaBreached());
        assertEquals(20L, second.getReactionMinutes());
        assertTrue(second.isSlaBreached());
    }
}
