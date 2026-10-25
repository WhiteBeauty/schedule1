package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorStat;
import com.karyakina.dto.UserCreatorStat;
import com.karyakina.dto.WeekSlaStats;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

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

    @Autowired
    private PasswordEncoder passwordEncoder;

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
    void pendingApprovalUrgentTaskDoesNotBreakAverageReaction() {
        // День 36: заявка на рассмотрении ещё не имеет requestedAt (SLA-таймер
        // стартует только при одобрении) — раньше это роняло computeWeekStats
        // NPE при подсчёте средней реакции (unboxing null Long).
        saveUrgent("A", referenceMonday.atTime(9, 0), 10);
        SupportTask pending = new SupportTask("Pending", TaskType.URGENT, referenceMonday.atTime(10, 0), 10);
        pending.setStatus(TaskStatus.PENDING_APPROVAL);
        repository.save(pending);

        WeekSlaStats stats = slaStatsService.computeWeekStats(referenceMonday);

        assertEquals(1, stats.totalUrgent());
    }

    @Test
    void emptyWeekHasNullAverageAndZeroCounts() {
        WeekSlaStats stats = slaStatsService.computeWeekStats(referenceMonday);

        assertEquals(0, stats.totalUrgent());
        assertEquals(0, stats.breachedCount());
        assertEquals(0.0, stats.breachPercentage());
        assertNull(stats.averageReactionMinutes());
    }

    @Test
    void operatorStatsCountCompletedAndBreachedPerOperator() {
        User operatorA = userRepository.save(new User("opA_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        User operatorB = userRepository.save(new User("opB_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        saveCompleted(operatorA, referenceMonday.atTime(9, 0));
        saveCompleted(operatorA, referenceMonday.atTime(10, 0));
        saveCompleted(operatorB, referenceMonday.atTime(9, 0));
        saveBreachedUrgentForOperator(operatorA, referenceMonday.atTime(11, 0));

        List<OperatorStat> stats = slaStatsService.computeOperatorStats(referenceMonday);

        OperatorStat statA = stats.stream().filter(s -> s.username().equals(operatorA.getUsername())).findFirst().orElseThrow();
        OperatorStat statB = stats.stream().filter(s -> s.username().equals(operatorB.getUsername())).findFirst().orElseThrow();
        assertEquals(2, statA.completedCount());
        assertEquals(1, statA.breachedCount());
        assertEquals(1, statB.completedCount());
        assertEquals(0, statB.breachedCount());
    }

    @Test
    void singleOperatorStatMatchesOwnRowInFullList() {
        User operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        saveCompleted(operator, referenceMonday.atTime(9, 0));

        OperatorStat stat = slaStatsService.computeOperatorStat(referenceMonday, operator.getId());

        assertEquals(operator.getUsername(), stat.username());
        assertEquals(1, stat.completedCount());
    }

    @Test
    void userStatsCountCreatedAndBreachedPerUser() {
        User user = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));

        SupportTask task = new SupportTask("Заявка пользователя", TaskType.URGENT, referenceMonday.atTime(9, 0), 10);
        task.setRequestedAt(referenceMonday.atTime(9, 0).minusMinutes(20));
        task.setCreatedBy(user);
        repository.save(task);

        List<UserCreatorStat> stats = slaStatsService.computeUserStats(referenceMonday);
        UserCreatorStat stat = stats.stream().filter(s -> s.username().equals(user.getUsername())).findFirst().orElseThrow();

        assertEquals(1, stat.createdCount());
        assertEquals(1, stat.breachedCount());
    }

    private void saveCompleted(User operator, LocalDateTime startTime) {
        SupportTask task = new SupportTask("Выполненная", TaskType.PLANNED, startTime, 10);
        task.setOperator(operator);
        task.setStatus(TaskStatus.DONE);
        repository.save(task);
    }

    private void saveBreachedUrgentForOperator(User operator, LocalDateTime startTime) {
        SupportTask task = new SupportTask("Нарушенная", TaskType.URGENT, startTime, 10);
        task.setRequestedAt(startTime.minusMinutes(30));
        task.setOperator(operator);
        repository.save(task);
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
