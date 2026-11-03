package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorStat;
import com.karyakina.dto.StageStat;
import com.karyakina.dto.UserCreatorStat;
import com.karyakina.dto.WeekStageStats;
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

/**
 * День 48: разбор по стадиям жизненного цикла заявки (создание→одобрение,
 * одобрение→взятие, факт.завершение vs план) заменяет старую еженедельную
 * SLA-статистику (15 минут реакции).
 */
@SpringBootTest
@Transactional
class WorkflowStatsServiceTest {

    @Autowired
    private WorkflowStatsService statsService;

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
    void approvalStageMeasuresOnlyApprovedTasksSubmittedThatWeek() {
        // В норме (240 мин по умолчанию) и за её пределами.
        saveWithApproval(referenceMonday.atTime(9, 0), 60);
        saveWithApproval(referenceMonday.atTime(10, 0), 300);

        WeekStageStats stats = statsService.computeWeekStageStats(referenceMonday);
        StageStat approval = findStage(stats, "Создание → одобрение");

        assertEquals(2, approval.measured());
        assertEquals(1, approval.onTarget());
        assertEquals(180.0, approval.averageMinutes(), 0.01);
    }

    @Test
    void claimStageMeasuresTimeFromApprovalToClaim() {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, referenceMonday.atTime(9, 0), 10);
        LocalDateTime approvedAt = referenceMonday.atTime(9, 0);
        task.setSubmittedAt(approvedAt.minusMinutes(30));
        task.setApprovedAt(approvedAt);
        task.setClaimedAt(approvedAt.plusHours(10));
        repository.save(task);

        WeekStageStats stats = statsService.computeWeekStageStats(referenceMonday);
        StageStat claim = findStage(stats, "Одобрение → взятие");

        assertEquals(1, claim.measured());
        assertEquals(1, claim.onTarget());
        assertEquals(600.0, claim.averageMinutes(), 0.01);
    }

    @Test
    void completionStageMeasuresDeltaFromTheoreticalEnd() {
        SupportTask onTime = new SupportTask("Вовремя", TaskType.PLANNED, referenceMonday.atTime(9, 0), 10);
        onTime.setStatus(TaskStatus.DONE);
        onTime.setCompletedAt(referenceMonday.atTime(9, 10));
        repository.save(onTime);

        SupportTask late = new SupportTask("Опоздала", TaskType.PLANNED, referenceMonday.atTime(9, 0), 10);
        late.setStatus(TaskStatus.DONE);
        late.setCompletedAt(referenceMonday.atTime(14, 10));
        repository.save(late);

        WeekStageStats stats = statsService.computeWeekStageStats(referenceMonday);
        StageStat completion = findStage(stats, "Факт.завершение vs план");

        assertEquals(2, completion.measured());
        assertEquals(1, completion.onTarget());
    }

    @Test
    void emptyWeekHasZeroMeasuredAndNullAverage() {
        WeekStageStats stats = statsService.computeWeekStageStats(referenceMonday);

        for (StageStat stage : stats.stages()) {
            assertEquals(0, stage.measured());
            assertEquals(0, stage.onTarget());
            assertNull(stage.averageMinutes());
        }
    }

    @Test
    void operatorStatsCountCompletedAndOverduePerOperator() {
        User operatorA = userRepository.save(new User("opA_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        User operatorB = userRepository.save(new User("opB_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        saveCompletedForOperator(operatorA, referenceMonday.atTime(9, 0), false);
        saveCompletedForOperator(operatorA, referenceMonday.atTime(10, 0), false);
        saveCompletedForOperator(operatorA, referenceMonday.atTime(11, 0), true);
        saveCompletedForOperator(operatorB, referenceMonday.atTime(9, 0), false);

        List<OperatorStat> stats = statsService.computeOperatorStats(referenceMonday);

        OperatorStat statA = stats.stream().filter(s -> s.username().equals(operatorA.getUsername())).findFirst().orElseThrow();
        OperatorStat statB = stats.stream().filter(s -> s.username().equals(operatorB.getUsername())).findFirst().orElseThrow();
        assertEquals(3, statA.completedCount());
        assertEquals(1, statA.overdueCount());
        assertEquals(1, statB.completedCount());
        assertEquals(0, statB.overdueCount());
    }

    @Test
    void userStatsCountCreatedAndOverduePerUser() {
        User user = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));

        SupportTask task = new SupportTask("Заявка пользователя", TaskType.PLANNED, referenceMonday.atTime(9, 0), 10);
        task.setCreatedBy(user);
        task.setSubmittedAt(referenceMonday.atTime(8, 0));
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(referenceMonday.atTime(14, 0));
        repository.save(task);

        List<UserCreatorStat> stats = statsService.computeUserStats(referenceMonday);
        UserCreatorStat stat = stats.stream().filter(s -> s.username().equals(user.getUsername())).findFirst().orElseThrow();

        assertEquals(1, stat.createdCount());
        assertEquals(1, stat.overdueCount());
    }

    @Test
    void userStatsCountBySubmissionMomentNotPlannedStartTime() {
        User user = userRepository.save(new User("usr2_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));

        // Подана на этой неделе, но запланирована на следующую — должна попасть в счётчик.
        SupportTask submittedThisWeek = new SupportTask("На будущее", TaskType.PLANNED,
                referenceMonday.plusDays(7).atTime(9, 0), 10);
        submittedThisWeek.setCreatedBy(user);
        submittedThisWeek.setSubmittedAt(referenceMonday.atTime(9, 0));
        repository.save(submittedThisWeek);

        // Подана давно (на прошлой неделе), но её startTime сдвинулся пересчётом на эту неделю — не должна попасть.
        SupportTask submittedLastWeek = new SupportTask("Сдвинутая", TaskType.PLANNED,
                referenceMonday.atTime(10, 0), 10);
        submittedLastWeek.setCreatedBy(user);
        submittedLastWeek.setSubmittedAt(referenceMonday.minusDays(7).atTime(9, 0));
        repository.save(submittedLastWeek);

        List<UserCreatorStat> stats = statsService.computeUserStats(referenceMonday);
        UserCreatorStat stat = stats.stream().filter(s -> s.username().equals(user.getUsername())).findFirst().orElseThrow();

        assertEquals(1, stat.createdCount());
    }

    private StageStat findStage(WeekStageStats stats, String label) {
        return stats.stages().stream().filter(s -> s.label().equals(label)).findFirst().orElseThrow();
    }

    private void saveWithApproval(LocalDateTime submittedAt, int approvalMinutes) {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, submittedAt, 10);
        task.setSubmittedAt(submittedAt);
        task.setApprovedAt(submittedAt.plusMinutes(approvalMinutes));
        repository.save(task);
    }

    private void saveCompletedForOperator(User operator, LocalDateTime startTime, boolean overdue) {
        SupportTask task = new SupportTask("Выполненная", TaskType.PLANNED, startTime, 10);
        task.setOperator(operator);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(overdue ? startTime.plusHours(5) : startTime.plusMinutes(10));
        repository.save(task);
    }
}
