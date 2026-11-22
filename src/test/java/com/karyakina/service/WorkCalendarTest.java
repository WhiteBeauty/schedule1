package com.karyakina.service;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkCalendarTest {

    private final LocalDateTime monday9am = LocalDateTime.now()
            .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            .withHour(9).withMinute(0).withSecond(0).withNano(0);

    @Test
    void timeInsideWorkingHoursStaysUnchanged() {
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindow(monday9am, 30);
        assertEquals(monday9am, result);
    }

    @Test
    void timeBeforeWorkStartSnapsToWorkStart() {
        LocalDateTime tooEarly = monday9am.withHour(7).withMinute(30);
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindow(tooEarly, 30);
        assertEquals(monday9am.withHour(8).withMinute(0), result);
    }

    @Test
    void taskThatWouldOverflowWorkEndMovesToNextDay() {
        LocalDateTime lateAfternoon = monday9am.withHour(15).withMinute(45);
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindow(lateAfternoon, 30);
        assertEquals(monday9am.plusDays(1).withHour(8).withMinute(0), result);
    }

    @Test
    void saturdaySnapsToNextMonday() {
        LocalDateTime saturday = monday9am.plusDays(5).withHour(10).withMinute(0);
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindow(saturday, 30);
        assertEquals(monday9am.plusDays(7).withHour(8).withMinute(0), result);
    }

    @Test
    void fridayOverflowSkipsWeekendToMonday() {
        LocalDateTime fridayLate = monday9am.plusDays(4).withHour(15).withMinute(45);
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindow(fridayLate, 30);
        assertEquals(monday9am.plusDays(7).withHour(8).withMinute(0), result);
    }

    @Test
    void taskLongerThanWorkingDayIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> WorkCalendar.fitIntoWorkingWindow(monday9am, 500));
    }

    @Test
    void anyDaySaturdayDuringWorkingHoursStaysOnSaturday() {
        LocalDateTime saturday = monday9am.plusDays(5).withHour(10).withMinute(0);
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindowAnyDay(saturday, 30);
        assertEquals(saturday, result);
    }

    @Test
    void anyDaySaturdayBeforeWorkStartSnapsToWorkStartSameDay() {
        LocalDateTime saturdayEarly = monday9am.plusDays(5).withHour(6).withMinute(0);
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindowAnyDay(saturdayEarly, 30);
        assertEquals(monday9am.plusDays(5).withHour(8).withMinute(0), result);
    }

    @Test
    void anyDaySaturdayWorkCanContinueOnSunday() {
        LocalDateTime saturdayLate = monday9am.plusDays(5).withHour(15).withMinute(45);
        LocalDateTime result = WorkCalendar.fitIntoWorkingWindowAnyDay(saturdayLate, 30);
        assertEquals(saturdayLate, result);
        assertEquals(monday9am.plusDays(6).withHour(8).withMinute(15), WorkCalendar.addWorkingMinutes(result, 30));
    }
}
