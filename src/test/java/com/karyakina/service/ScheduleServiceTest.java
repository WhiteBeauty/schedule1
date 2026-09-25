package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    @Test
    void plannedTasksWithoutOverlapKeepTheirTime() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 60);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm.plusHours(1), 30);

        scheduleService.addPlannedTask(taskA);
        scheduleService.addPlannedTask(taskB);

        assertEquals(nineAm, taskA.getStartTime());
        assertEquals(nineAm.plusHours(1), taskB.getStartTime());
    }

    @Test
    void overlappingPlannedTaskGetsPushedAfterThePreviousOne() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 60);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm.plusMinutes(30), 30);

        scheduleService.addPlannedTask(taskA);
        scheduleService.addPlannedTask(taskB);

        assertEquals(nineAm.plusHours(1), taskB.getStartTime());
    }

    @Test
    void urgentTaskPushesOverlappingPlannedTaskEvenIfPlannedStartedEarlier() {
        SupportTask planned = new SupportTask("Planned", TaskType.PLANNED, nineAm, 60);
        SupportTask urgent = new SupportTask("Urgent", TaskType.URGENT, nineAm.plusMinutes(20), 40);

        scheduleService.addPlannedTask(planned);
        scheduleService.addUrgentTask(urgent);

        assertEquals(nineAm.plusMinutes(20), urgent.getStartTime());
        assertEquals(urgent.getEndTime(), planned.getStartTime());
    }

    @Test
    void urgentTaskDoesNotPushAnAlreadyScheduledUrgentTask() {
        SupportTask first = new SupportTask("First urgent", TaskType.URGENT, nineAm, 40);
        SupportTask second = new SupportTask("Second urgent", TaskType.URGENT, nineAm.plusMinutes(20), 30);

        scheduleService.addUrgentTask(first);
        scheduleService.addUrgentTask(second);

        assertEquals(nineAm, first.getStartTime());
        assertEquals(first.getEndTime(), second.getStartTime());
    }
}
