package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.repository.OperatorShiftRepository;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CompletionShiftServiceTest {
    final OperatorShiftRepository shifts=mock(OperatorShiftRepository.class);
    final CompletionShiftService service=new CompletionShiftService(shifts);
    final LocalDate day=LocalDate.of(2026,11,28); // суббота
    SupportTask task(TaskType type) {
        var task=new SupportTask("Работа",type,day.atTime(12,0),30);
        User op=mock(User.class); when(op.getId()).thenReturn(7L); task.setOperator(op);
        return task;
    }
    @Test void shortenedShiftUsesExactBoundaries() {
        var shift=new OperatorShift(7L,day); shift.update(OperatorShift.Status.PRESENT,LocalTime.of(9,0),LocalTime.of(13,0));
        when(shifts.findByOperatorIdAndWorkDate(7L,day)).thenReturn(Optional.of(shift));
        for(var time:List.of(LocalTime.of(9,0),LocalTime.of(13,0))) {
            var task=task(TaskType.PLANNED); service.record(task,day.atTime(time));
            assertEquals(false,task.getCompletedOutsideShift()); assertEquals("CONFIRMED",task.getCompletionShiftSource());
        }
        var task=task(TaskType.PLANNED); service.record(task,day.atTime(13,0,1));
        assertEquals(true,task.getCompletedOutsideShift()); assertEquals(day.atTime(13,0),task.getCompletionShiftEndAt());
    }
    @Test void missingMarkUsesDefaultAlsoOnWeekend() {
        when(shifts.findByOperatorIdAndWorkDate(7L,day)).thenReturn(Optional.empty());
        var task=task(TaskType.PLANNED); service.record(task,day.atTime(15,0));
        assertEquals(false,task.getCompletedOutsideShift()); assertEquals("DEFAULT",task.getCompletionShiftSource());
        service.record(task,day.atTime(7,59)); assertEquals(true,task.getCompletedOutsideShift());
        service.record(task,day.atTime(16,0,1)); assertEquals(true,task.getCompletedOutsideShift());
    }
    @Test void absenceAndExplicitDayOffAreOutsideShift() {
        for(var status:List.of(OperatorShift.Status.SICK,OperatorShift.Status.VACATION,OperatorShift.Status.DAY_OFF)) {
            var shift=new OperatorShift(7L,day); shift.update(status,null,null);
            when(shifts.findByOperatorIdAndWorkDate(7L,day)).thenReturn(Optional.of(shift));
            var task=task(TaskType.PLANNED); service.record(task,day.atTime(12,0));
            assertEquals(true,task.getCompletedOutsideShift()); assertEquals(status.name(),task.getCompletionShiftSource());
            assertNull(task.getCompletionShiftStartAt());
        }
    }
    @Test void nextDayUsesThatDaysShiftAndBeforeStartIsOutside() {
        var next=day.plusDays(1);
        var shift=new OperatorShift(7L,next); shift.update(OperatorShift.Status.PRESENT,LocalTime.of(10,0),LocalTime.of(14,0));
        when(shifts.findByOperatorIdAndWorkDate(7L,next)).thenReturn(Optional.of(shift));
        var task=task(TaskType.PLANNED); service.record(task,next.atTime(0,0));
        assertEquals(true,task.getCompletedOutsideShift()); assertEquals(next.atTime(10,0),task.getCompletionShiftStartAt());
    }
    @Test void urgentAndLegacyClosuresDoNotGetInventedMarks() {
        var task=task(TaskType.URGENT); service.record(task,day.atTime(20,0));
        assertNull(task.getCompletedOutsideShift());
        assertNull(task(TaskType.PLANNED).getCompletedOutsideShift());
        verifyNoInteractions(shifts);
    }
}
