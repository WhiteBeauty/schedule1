package com.karyakina.schedule;

import com.karyakina.model.SupportTask;
import com.karyakina.model.TaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ScheduleTest {

    private Schedule schedule;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        schedule = new Schedule();
        nineAm = LocalDateTime.of(2026, 1, 1, 9, 0);
    }

    @Test
    void plannedTasksWithoutOverlapKeepTheirTime() {
        schedule.addPlannedTask(new SupportTask(1, "A", TaskType.PLANNED, nineAm, 60));
        schedule.addPlannedTask(new SupportTask(2, "B", TaskType.PLANNED, nineAm.plusHours(1), 30));

        assertEquals(nineAm, schedule.getTasks().get(0).getStartTime());
        assertEquals(nineAm.plusHours(1), schedule.getTasks().get(1).getStartTime());
    }

    @Test
    void overlappingPlannedTaskGetsPushedAfterThePreviousOne() {
        schedule.addPlannedTask(new SupportTask(1, "A", TaskType.PLANNED, nineAm, 60));
        schedule.addPlannedTask(new SupportTask(2, "B", TaskType.PLANNED, nineAm.plusMinutes(30), 30));

        SupportTask taskB = schedule.getTasks().get(1);
        assertEquals(nineAm.plusHours(1), taskB.getStartTime());
    }

    @Test
    void urgentTaskPushesOverlappingPlannedTaskEvenIfPlannedStartedEarlier() {
        schedule.addPlannedTask(new SupportTask(1, "Planned", TaskType.PLANNED, nineAm, 60));
        schedule.addUrgentTask(new SupportTask(2, "Urgent", TaskType.URGENT, nineAm.plusMinutes(20), 40));

        SupportTask urgent = findById(2);
        SupportTask planned = findById(1);

        assertEquals(nineAm.plusMinutes(20), urgent.getStartTime());
        assertEquals(urgent.getEndTime(), planned.getStartTime());
        assertFalse(intervalsOverlap(urgent, planned));
    }

    @Test
    void urgentTaskDoesNotPushAnAlreadyScheduledUrgentTask() {
        schedule.addUrgentTask(new SupportTask(1, "First urgent", TaskType.URGENT, nineAm, 40));
        schedule.addUrgentTask(new SupportTask(2, "Second urgent", TaskType.URGENT, nineAm.plusMinutes(20), 30));

        SupportTask first = findById(1);
        SupportTask second = findById(2);

        assertEquals(nineAm, first.getStartTime());
        assertEquals(first.getEndTime(), second.getStartTime());
    }

    private SupportTask findById(int id) {
        return schedule.getTasks().stream()
                .filter(t -> t.getId() == id)
                .findFirst()
                .orElseThrow();
    }

    private boolean intervalsOverlap(SupportTask a, SupportTask b) {
        return a.getStartTime().isBefore(b.getEndTime()) && b.getStartTime().isBefore(a.getEndTime());
    }
}
