package com.karyakina.service;

import com.karyakina.domain.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import com.karyakina.repository.SupportTaskRepository;

class OverallSlaTest {
    private final LocalDateTime now = LocalDateTime.of(2026,12,9,12,0);
    private final Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    private final OverallSlaService sla = new OverallSlaService(mock(SupportTaskRepository.class), clock);
    private SupportTask task(TaskStatus status, LocalDateTime due) {
        var task = new SupportTask("SLA",TaskType.PLANNED,null,30);
        task.setCompletionDueAt(due); task.setStatus(status); return task;
    }
    @Test void fourGroupsUseActualCompletionForDoneAndNowForOpen() {
        var onTime=task(TaskStatus.DONE,now); onTime.setCompletedAt(now);
        var late=task(TaskStatus.DONE,now); late.setCompletedAt(now.plusSeconds(1));
        var overdue=task(TaskStatus.UNASSIGNED,now.minusSeconds(1));
        var within=task(TaskStatus.ASSIGNED,now);
        var result=sla.classify(List.of(onTime,late,overdue,within),now);
        assertEquals(List.of(onTime),result.completedOnTime());
        assertEquals(List.of(late),result.completedLate());
        assertEquals(List.of(overdue),result.openOverdue());
        assertEquals(List.of(within),result.openWithinDeadline());
        assertEquals(4,result.total());
    }
    @Test void excludesCancelledRejectedAndConfirmedDuplicates() {
        var linked=task(TaskStatus.ASSIGNED,now); linked.setDuplicateOfId(1L);
        assertEquals(0,sla.classify(List.of(task(TaskStatus.CANCELLED,now),task(TaskStatus.REJECTED,now),
                task(TaskStatus.DUPLICATE,now),linked),now).total());
    }
    @Test void missingDataDoesNotBecomeOnTimeAndPlacementFailureIsStillOpen() {
        var missing=task(TaskStatus.ASSIGNED,null);
        var noFinish=task(TaskStatus.DONE,now);
        var queued=task(TaskStatus.PLACEMENT_PENDING,now.minusDays(1));
        var result=sla.classify(List.of(missing,noFinish,queued),now);
        assertEquals(List.of(missing,noFinish),result.unknown());
        assertEquals(List.of(queued),result.openOverdue());
    }
    @Test void passingDeadlineMovesOneExistingTaskBetweenGroups() {
        var task=task(TaskStatus.UNASSIGNED,now);
        assertEquals(1,sla.classify(List.of(task),now).openWithinDeadline().size());
        assertEquals(1,sla.classify(List.of(task),now.plusSeconds(1)).openOverdue().size());
        assertEquals(now,task.getCompletionDeadline());
    }
    @Test void countdownUsesOriginalDeadlineAfterStartWasMoved() {
        var task=task(TaskStatus.ASSIGNED,now.minusDays(1));task.setStartTime(now.plusDays(2));
        var state=new DeadlineView(clock).forTask(task);
        assertEquals(-86400L,state.seconds());assertTrue(state.running());
        assertEquals("overdue",state.state());assertTrue(state.label().contains("1 дн."));
    }
    @Test void countdownForDoneIsFrozenAtActualCompletion() {
        var task=task(TaskStatus.DONE,now);task.setCompletedAt(now.minusMinutes(15));
        var first=new DeadlineView(clock).forTask(task);
        var later=new DeadlineView(Clock.offset(clock,Duration.ofDays(30))).forTask(task);
        assertEquals(first,later);assertFalse(first.running());assertEquals(900L,first.seconds());
    }
    @Test void countdownHasDayHourMinuteAndSubminuteBoundaries() {
        assertEquals("До срока: 15 дн. 0 ч 0 мин",DeadlineView.label(15*86400L,true));
        assertEquals("Просрочка: менее 1 мин",DeadlineView.label(-1,true));
        assertEquals("До срока: 2 ч 1 мин",DeadlineView.label(7260,true));
        assertEquals("Завершена точно в срок",DeadlineView.label(0,false));
    }
    @Test void terminalAndMissingDatesDoNotRunCountdown() {
        for (var status:List.of(TaskStatus.CANCELLED,TaskStatus.REJECTED,TaskStatus.DUPLICATE))
            assertFalse(new DeadlineView(clock).forTask(task(status,now)).running());
        assertNull(new DeadlineView(clock).forTask(task(TaskStatus.ASSIGNED,null)).seconds());
    }
}
