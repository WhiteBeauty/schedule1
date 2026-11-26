package com.karyakina.service;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.SlaClock;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.repository.OperatorShiftRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CompletionSlaServiceTest {
    private final OperatorShiftRepository shifts = mock(OperatorShiftRepository.class);
    private final CompletionSlaService sla = new CompletionSlaService(shifts);
    private final LocalDateTime due = LocalDateTime.of(2026, 11, 21, 12, 0);

    @Test
    void calendarHasNoGracePeriodIncludingLessThanOneMinute() {
        var early = result(due.minusSeconds(30), SlaClock.CALENDAR);
        var exact = result(due, SlaClock.CALENDAR);
        var late = result(due.plusSeconds(30), SlaClock.CALENDAR);
        assertFalse(early.breached());
        assertFalse(exact.breached());
        assertTrue(late.breached());
        assertEquals("+менее 1 мин", late.getLabel());
        assertTrue(result(due.plusMinutes(1), SlaClock.CALENDAR).breached());
    }

    @Test
    void shiftClockCountsOnlyRecordedWorkingTimeWithoutGracePeriod() {
        OperatorShift shift = new OperatorShift(1L, due.toLocalDate());
        shift.update(OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        when(shifts.findAllByOperatorIdOrderByWorkDateDesc(1L)).thenReturn(List.of(shift));
        assertTrue(result(due.plusSeconds(1), SlaClock.OPERATOR_SHIFTS).breached());
        assertFalse(result(due, SlaClock.OPERATOR_SHIFTS).breached());

        shift.update(OperatorShift.Status.DAY_OFF, null, null);
        assertFalse(result(due.plusHours(1), SlaClock.OPERATOR_SHIFTS).breached());
        when(shifts.findAllByOperatorIdOrderByWorkDateDesc(1L)).thenReturn(List.of());
        assertNull(result(due.plusHours(1), SlaClock.OPERATOR_SHIFTS).minutes());
    }

    private com.karyakina.dto.CompletionSla.Result result(LocalDateTime finished, SlaClock clock) {
        SupportTask task = new SupportTask("SLA", TaskType.PLANNED, due.minusHours(1), 60);
        // Detached task ID is only used as the result map key in this unit test.
        org.springframework.test.util.ReflectionTestUtils.setField(task, "id", 1L);
        task.setCompletionDueAt(due);
        task.setCompletedAt(finished);
        return sla.calculate(1L, List.of(task), new SettingsService.SlaSettings(clock)).results().get(1L);
    }
}
