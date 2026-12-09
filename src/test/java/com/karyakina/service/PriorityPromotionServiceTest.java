package com.karyakina.service;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.karyakina.domain.*;
import com.karyakina.dto.*;
import com.karyakina.repository.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
class PriorityPromotionServiceTest {
    @Test
    void exactSixIsEligibleButFivePointNineNineIsNot() {
        var now = LocalDateTime.of(2026, 12, 9, 12, 0);
        var clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        var users = mock(UserRepository.class);
        var tasks = mock(SupportTaskRepository.class);
        var shifts = mock(OperatorShiftRepository.class);
        var reviews = mock(TaskQualityReviewRepository.class);
        var history = mock(PriorityPromotionRepository.class);
        var scores = mock(PerformanceScoreService.class);
        var adjustments = mock(PerformanceAdjustmentService.class);
        var service =
            new PriorityPromotionService(users, tasks, shifts, reviews, history, scores, adjustments, clock);
        var operator = mock(User.class);
        when(operator.getId()).thenReturn(1L);
        when(operator.getRole()).thenReturn(User.Role.OPERATOR);
        when(operator.getMaxPriority()).thenReturn(5);
        when(operator.getUsername()).thenReturn("operator");
        var shift = new OperatorShift(1L, now.minusDays(1).toLocalDate());
        shift.update(OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        when(shifts.findAllByOperatorIdOrderByWorkDateDesc(1L)).thenReturn(List.of(shift));
        var completed = new ArrayList<SupportTask>();
        var details = new ArrayList<PerformanceTaskScore>();
        for (long id = 1; id <= 10; id++) {
            var task = mock(SupportTask.class);
            when(task.getId()).thenReturn(id);
            when(task.getCompletedAt()).thenReturn(now.minusDays(1));
            completed.add(task);
            details.add(new PerformanceTaskScore(
                id, id, "Test", true, true, 5, 5, 8, true, 0.0, 1.0, 1.0, "Quality"));
        }
        when(tasks.findAllByOperatorIdAndStatus(1L, TaskStatus.DONE)).thenReturn(completed);
        var score = new PerformanceScore(1, 1, 10, 10, 6, details);
        when(scores.computeWithin(eq(1L), anyList(), any())).thenReturn(score);
        when(adjustments.summarize(1L, score)).thenReturn(new AdjustmentSummary(0, 0, 6, List.of()));
        assertTrue(service.evaluate(operator).isPresent());
        when(adjustments.summarize(1L, score)).thenReturn(new AdjustmentSummary(0, 0, 5.99, List.of()));
        assertTrue(service.evaluate(operator).isEmpty());
        verifyNoInteractions(history);
    }
}
