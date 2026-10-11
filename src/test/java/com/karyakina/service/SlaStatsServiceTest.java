package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.WeekSlaStats;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest
@Transactional
class SlaStatsServiceTest {

    @Autowired
    private SlaStatsService slaStatsService;

    @Autowired
    private SupportTaskRepository repository;

    @Autowired
    private UserRepository userRepository;

    private LocalDate referenceMonday;

    @BeforeEach
    void setUp() {
        referenceMonday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
    }

    @Test
    void computesBreachPercentageAndAverageReaction() {
        saveUrgent("A", referenceMonday.atTime(9, 0), 20);
        saveUrgent("B", referenceMonday.atTime(10, 0), 5);

        WeekSlaStats stats = slaStatsService.computeWeekStats(referenceMonday);

        assertEquals(2, stats.totalUrgent());
        assertEquals(1, stats.breachedCount());
        assertEquals(50.0, stats.breachPercentage(), 0.01);
        assertEquals(12.5, stats.averageReactionMinutes(), 0.01);
    }

    @Test
    void perDayBreakdownGroupsTasksByDay() {
        saveUrgent("A", referenceMonday.atTime(9, 0), 10);
        saveUrgent("B", referenceMonday.plusDays(1).atTime(9, 0), 2);

        WeekSlaStats stats = slaStatsService.computeWeekStats(referenceMonday);

        assertEquals(1, stats.days().get(0).total());
        assertEquals(1, stats.days().get(1).total());
        assertEquals(0, stats.days().get(2).total());
    }

    @Test
    void emptyWeekHasNullAverageAndZeroCounts() {
        WeekSlaStats stats = slaStatsService.computeWeekStats(referenceMonday);

        assertEquals(0, stats.totalUrgent());
        assertEquals(0, stats.breachedCount());
        assertEquals(0.0, stats.breachPercentage());
        assertNull(stats.averageReactionMinutes());
    }

    private void saveUrgent(String title, LocalDateTime startTime, int reactionMinutes) {
        User operator = userRepository.findAll().stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("В тестовой БД нет ни одного пользователя"));

        SupportTask task = new SupportTask(title, TaskType.URGENT, startTime, 10);
        task.setRequestedAt(startTime.minusMinutes(reactionMinutes));
        task.setOperator(operator);
        repository.save(task);
    }
}
