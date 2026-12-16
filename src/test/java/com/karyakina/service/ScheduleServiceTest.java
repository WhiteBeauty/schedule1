package com.karyakina.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Интеграционный тест: ScheduleService теперь работает через реальный
 * SupportTaskRepository и настоящую БД, поэтому это уже не чистый юнит-тест,
 * а проверка с поднятым Spring-контекстом. @Transactional откатывает
 * изменения после каждого теста, чтобы не засорять базу тестовыми данными.
 */
@SpringBootTest
@Transactional
class ScheduleServiceTest {
    @Autowired private ScheduleService scheduleService;

    @Autowired private UserRepository userRepository;

    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private com.karyakina.repository.SupportTaskRepository tasks;

    @Autowired private TaskHistoryService history;
    @Autowired private DailyPlanningService dailyPlanning;

    @Autowired private org.springframework.transaction.PlatformTransactionManager transactions;

    private User fixtureOperator;

    @org.junit.jupiter.api.BeforeEach
    void isolateExistingAssignments() {
        fixtureOperator=userRepository.save(new User("schedule_fixture_"+UUID.randomUUID(),"unused",User.Role.OPERATOR));
        // Transactional fixture: restore other tests' assignments on rollback.
        tasks.findAll()
            .stream()
            .filter(task -> task.getStatus() == com.karyakina.domain.TaskStatus.ASSIGNED)
            .forEach(task -> task.setStatus(com.karyakina.domain.TaskStatus.UNASSIGNED));
    }

    @Test
    void unfinishedHoursCarryFirstIntoNextDayWithoutResettingDeadlineAndRetryIsIdempotent() {
        User operator = userRepository.save(
            new User("carry_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        LocalDateTime yesterday = LocalDateTime.of(2026, 11, 21, 15, 0);
        SupportTask unfinished = new SupportTask("Остаток", TaskType.PLANNED, yesterday, 180);
        unfinished.setOperator(operator);
        unfinished.setStatus(com.karyakina.domain.TaskStatus.ASSIGNED);
        tasks.save(unfinished);
        SupportTask following =
            new SupportTask("Следующая", TaskType.URGENT, yesterday.plusDays(1).withHour(8), 60);
        following.setOperator(operator);
        following.setStatus(com.karyakina.domain.TaskStatus.ASSIGNED);
        tasks.save(following);
        SupportTask overdueDays =
            new SupportTask("Пять дней", TaskType.PLANNED, yesterday.minusDays(6), 5 * 1440);
        overdueDays.setOperator(operator);
        overdueDays.setStatus(com.karyakina.domain.TaskStatus.ASSIGNED);
        tasks.save(overdueDays);
        LocalDateTime originalDeadline = unfinished.getEndTime();
        Clock nextMorning =
            Clock.fixed(yesterday.plusDays(1).withHour(8).atZone(ZoneId.systemDefault()).toInstant(),
                ZoneId.systemDefault());
        var carry = new TaskCarryoverService(
            tasks, userRepository, history, transactions, nextMorning, dailyPlanning);
        carry.carryOver();

        assertEquals(180, unfinished.getDurationMinutes());
        assertEquals(120, unfinished.getRemainingWorkMinutes());
        assertEquals(yesterday, unfinished.getStartTime());
        assertEquals(yesterday.plusDays(1).withHour(8).withMinute(30), unfinished.getScheduledStart());
        assertEquals(yesterday.plusDays(1).withHour(10).withMinute(30), following.getScheduledStart());
        assertEquals(originalDeadline, unfinished.getCompletionDeadline());
        assertEquals(yesterday.minusDays(6), overdueDays.getStartTime());
        assertEquals(5 * 1440, overdueDays.getDurationMinutes());
        carry.carryOver();
        assertEquals(120, unfinished.getRemainingWorkMinutes());
        assertEquals(yesterday.plusDays(1).withHour(10).withMinute(30), following.getScheduledStart());
    }

    /**
     * Фиксированные часы — иначе тесты на SLA были бы недетерминированными в зависимости от реального
     * времени запуска.
     */
    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedTestClock() {
            LocalDateTime mondayTenAm = LocalDateTime.now()
                                            .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                                            .withHour(10)
                                            .withMinute(0)
                                            .withSecond(0)
                                            .withNano(0);
            return Clock.fixed(
                mondayTenAm.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    private LocalDateTime nineAm;
    private Long adminId;

    @BeforeEach
    void setUp() {
        nineAm = LocalDateTime.now()
                     .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                     .withHour(9)
                     .withMinute(0)
                     .withSecond(0)
                     .withNano(0);
        // Задачи в этом тесте создаются системным (auto-assign) путём без createdBy —
        // управлять ими в updateTask/deleteTask может только админ (см. canEditOrDelete).
        adminId = userRepository
                      .save(new User("admin_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"),
                          User.Role.ADMIN))
                      .getId();
    }

    @Test
    void plannedTasksWithoutOverlapKeepTheirTime() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 20);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm.plusMinutes(20), 15);

        addPlannedForFixture(taskA);
        addPlannedForFixture(taskB);

        assertEquals(nineAm, taskA.getStartTime());
        assertEquals(nineAm.plusMinutes(20), taskB.getStartTime());
    }

    @Test
    void overlappingPlannedTaskGetsPushedAfterThePreviousOne() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 20);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm.plusMinutes(10), 15);

        addPlannedForFixture(taskA);
        addPlannedForFixture(taskB);

        assertEquals(nineAm.plusMinutes(20), taskB.getStartTime());
    }

    @Test
    void urgentTaskPushesOverlappingPlannedTaskEvenIfPlannedStartedEarlier() {
        SupportTask planned = new SupportTask("Planned", TaskType.PLANNED, nineAm, 20);
        SupportTask urgent = new SupportTask("Urgent", TaskType.URGENT, nineAm.plusMinutes(10), 15);

        addPlannedForFixture(planned);
        addUrgentForFixture(urgent);

        assertEquals(nineAm.plusMinutes(10), urgent.getStartTime());
        assertEquals(urgent.getEndTime(), planned.getStartTime());
    }

    @Test
    void plannedTaskZeroDurationIsRejected() {
        SupportTask zero = new SupportTask("Нулевая длительность", TaskType.PLANNED, nineAm, 0);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(zero));
    }

    /** День 48: старого 20-минутного норматива больше нет, длинные задачи теперь разрешены. */
    @Test
    void plannedTaskLongerThanOldTwentyMinuteLimitIsNowAllowed() {
        SupportTask long4Hours = new SupportTask("Длинная плановая", TaskType.PLANNED, nineAm, 240);

        addPlannedForFixture(long4Hours);

        assertEquals(240, long4Hours.getDurationMinutes());
    }

    @Test
    void urgentTaskDoesNotPushAnAlreadyScheduledUrgentTask() {
        SupportTask first = new SupportTask("First urgent", TaskType.URGENT, nineAm, 15);
        SupportTask second = new SupportTask("Second urgent", TaskType.URGENT, nineAm.plusMinutes(10), 10);

        addUrgentForFixture(first);
        addUrgentForFixture(second);

        assertEquals(nineAm, first.getStartTime());
        assertEquals(first.getEndTime(), second.getStartTime());
    }

    @Test
    void urgentTaskZeroDurationIsRejected() {
        SupportTask zero = new SupportTask("Нулевая длительность", TaskType.URGENT, null, 0);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addUrgentTask(zero));
    }

    /**
     * День 48: три новые отметки времени (создание/одобрение/взятие исполнителя)
     * заменяют старый 15-минутный SLA. Для админского прямого создания (без
     * модерации) все три стадии наступают в один момент.
     */
    @Test
    void directAdminCreationSetsAllThreeStageTimestampsAtOnce() {
        SupportTask urgent = new SupportTask("Быстрый фикс", TaskType.URGENT, null, 10);

        addUrgentForFixture(urgent);

        assertEquals(urgent.getSubmittedAt(), urgent.getApprovedAt());
        assertEquals(urgent.getApprovedAt(), urgent.getClaimedAt());
        assertEquals(0L, urgent.getApprovalStageMinutes());
        assertEquals(0L, urgent.getClaimStageMinutes());
    }

    @Test
    void blankTitleIsRejected() {
        SupportTask blank = new SupportTask("   ", TaskType.PLANNED, nineAm, 15);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(blank));
    }

    @Test
    void updateTaskChangesFieldsAndResolvesNewOverlaps() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 15);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm.plusMinutes(15), 15);
        addPlannedForFixture(taskA);
        addPlannedForFixture(taskB);

        scheduleService.updateTask(taskA.getId(), "A (испр.)", 20, null, "IT", 0, null, null, adminId);

        SupportTask reloadedA = scheduleService.getTask(taskA.getId());
        SupportTask reloadedB = scheduleService.getTask(taskB.getId());

        assertEquals("A (испр.)", reloadedA.getTitle());
        assertEquals(20, reloadedA.getDurationMinutes());
        // A теперь занимает 15 мин дольше — B должна была уступить место
        assertEquals(reloadedA.getEndTime(), reloadedB.getStartTime());
    }

    @Test
    void updateTaskRejectsZeroDuration() {
        SupportTask task = new SupportTask("A", TaskType.PLANNED, nineAm, 15);
        addPlannedForFixture(task);

        assertThrows(IllegalArgumentException.class,
            () -> scheduleService.updateTask(task.getId(), "A", 0, null, "IT", 0, null, null, adminId));
    }

    @Test
    void updateTaskAllowsWeekendStartTime() {
        SupportTask task = new SupportTask("A", TaskType.PLANNED, nineAm, 15);
        addPlannedForFixture(task);
        // Проверяем разрешение выходного, без пересечений с задачами демонстрационного оператора.
        task.setOperator(
            userRepository.save(new User("weekend_" + UUID.randomUUID(), "unused", User.Role.OPERATOR)));
        LocalDateTime saturday = nineAm.minusDays(2);

        scheduleService.updateTask(task.getId(), "A", 15, saturday, "IT", 0, null, "Перенос", adminId);
        assertEquals(saturday, scheduleService.getTask(task.getId()).getStartTime());
    }

    @Test
    void deleteTaskSoftDeletesIt() {
        SupportTask task = new SupportTask("Удалить меня", TaskType.PLANNED, nineAm, 15);
        addPlannedForFixture(task);
        Long taskId = task.getId();

        scheduleService.deleteTask(taskId, adminId);

        // Soft-delete (день 53) — заявка больше не видна ни через один обычный
        // запрос (@SQLRestriction), но физически остаётся в таблице с историей.
        assertThrows(IllegalArgumentException.class, () -> scheduleService.getTask(taskId));
        assertTrue(scheduleService.getHistory(taskId).stream().anyMatch(
            h -> h.getAction() == com.karyakina.domain.TaskHistoryAction.DELETED));
    }

    @Test
    void deletingMissingTaskThrows() {
        assertThrows(IllegalArgumentException.class, () -> scheduleService.deleteTask(999_999L, adminId));
    }
    private void addPlannedForFixture(SupportTask task) {
        task.setBackdateComment("Фиксированная дата тестового расписания");
        if(task.getDepartment()==null)task.setDepartment("Test fixture");
        scheduleService.addPlannedTask(task,fixtureOperator.getId());
    }
    private void addUrgentForFixture(SupportTask task) {
        task.setBackdateComment("Фиксированная дата тестового расписания");
        if(task.getDepartment()==null)task.setDepartment("Test fixture");
        scheduleService.createAddressedOrQueue(task,fixtureOperator.getId());
    }

}
