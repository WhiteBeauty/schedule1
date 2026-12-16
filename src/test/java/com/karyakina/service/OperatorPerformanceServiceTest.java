package com.karyakina.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.SlaClock;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskQualityReview;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorPerformance;
import com.karyakina.dto.PerformanceScore;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.TaskQualityReviewRepository;
import com.karyakina.repository.UserRepository;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class OperatorPerformanceServiceTest {
    @Autowired private OperatorPerformanceService performanceService;

    @Autowired private SupportTaskRepository taskRepository;

    @Autowired private UserRepository userRepository;

    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private PerformanceEvidenceService evidence;

    @Autowired private SettingsService settings;

    @Autowired private TaskQualityReviewRepository reviews;

    @Autowired private ScheduleService schedule;

    @Autowired private OperatorAbsenceService absences;

    @Autowired private com.karyakina.repository.OperatorShiftRepository shiftRepository;

    @Test
    void absencePeriodReplacesMarksReleasesOldWorkAndKeepsNewWorkTakenWithWarning() {
        User operator = newOperator("absence");
        var today = java.time.LocalDate.now();
        evidence.setShift(
            operator.getId(), today, OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        SupportTask task =
            new SupportTask("Возврат на время отпуска", TaskType.PLANNED, today.atTime(9, 0), 60);
        task.setOperator(operator);
        task.setAddressedTo(operator);
        task.setClaimedAt(today.minusDays(1).atTime(9, 0));
        task.setStatus(TaskStatus.ASSIGNED);
        taskRepository.save(task);
        Long taskId = task.getId();

        absences.setPeriod(operator.getId(), today, today.plusDays(2), OperatorShift.Status.VACATION);
        for (int day = 0; day <= 2; day++) {
            var shift = shiftRepository.findByOperatorIdAndWorkDate(operator.getId(), today.plusDays(day))
                            .orElseThrow();
            assertEquals(OperatorShift.Status.VACATION, shift.getStatus());
            assertNull(shift.getStartsAt());
            assertNull(shift.getEndsAt());
        }
        assertEquals(TaskStatus.UNASSIGNED, schedule.getTask(taskId).getStatus());
        assertNull(schedule.getTask(taskId).getOperator());
        assertTrue(schedule.absenceWarning(operator.getId()).contains("отпуск"));
        schedule.claimTask(taskId, operator.getId());
        assertEquals(TaskStatus.ASSIGNED, schedule.getTask(taskId).getStatus());
        absences.releaseAtAbsenceStart();
        absences.setPeriod(operator.getId(), today, today.plusDays(2), OperatorShift.Status.VACATION);
        assertEquals(TaskStatus.ASSIGNED, schedule.getTask(taskId).getStatus());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
            () -> absences.setPeriod(operator.getId(), today.plusDays(4), today, OperatorShift.Status.SICK));
        assertEquals(OperatorShift.Status.VACATION,
            shiftRepository.findByOperatorIdAndWorkDate(operator.getId(), today).orElseThrow().getStatus());
    }

    @Test
    void futureAbsenceReleasesEarlierAssignmentsAtItsStart() {
        User operator = newOperator("future_absence");
        var tomorrow = java.time.LocalDate.now().plusDays(1);
        SupportTask task =
            new SupportTask("Назначена до больничного", TaskType.PLANNED, tomorrow.atTime(8, 0), 60);
        task.setOperator(operator);
        task.setClaimedAt(tomorrow.minusDays(1).atTime(9, 0));
        task.setStatus(TaskStatus.ASSIGNED);
        taskRepository.save(task);
        absences.setPeriod(operator.getId(), tomorrow, tomorrow.plusDays(2), OperatorShift.Status.SICK);
        assertEquals(TaskStatus.ASSIGNED, task.getStatus());
        var clock =
            java.time.Clock.fixed(tomorrow.atTime(8, 0).atZone(java.time.ZoneId.systemDefault()).toInstant(),
                java.time.ZoneId.systemDefault());
        var processor =
            new OperatorAbsenceService(shiftRepository, userRepository, schedule, clock, transactions);
        processor.releaseAtAbsenceStart();
        assertEquals(TaskStatus.UNASSIGNED, task.getStatus());
    }

    @Autowired private org.springframework.transaction.PlatformTransactionManager transactions;

    @Autowired private UserAdminService userAdmin;

    @Autowired private com.karyakina.repository.TaskWorkPeriodRepository workPeriods;

    @Test
    void relativePriorityWeightsRespectEachOperatorsAllowedRange() {
        assertEquals(8.0, PerformanceScore.priorityWeight(5, 5));
        assertEquals(8.0, PerformanceScore.priorityWeight(7, 7));
        assertEquals(1.0, PerformanceScore.priorityWeight(0, 0));
        assertEquals(5.33, PerformanceScore.calculateWeighted(5, 40, 40, 5, 40, 40).coefficient());
        assertEquals(4.36, PerformanceScore.calculateWeighted(1, 8, 8, 1, 8, 8).coefficient());
        assertEquals(4.24, PerformanceScore.calculateWeighted(5, 8, 12, 5, 12, 12).coefficient());
    }

    @Test
    void priorityLimitAppliesToClaimAndAssignmentAndSnapshotsSurviveLimitChanges() {
        User operator = newOperator("priority_cap");
        userAdmin.setPriorityLimit(operator.getId(), 5);
        SupportTask forbidden = new SupportTask("Выше допуска", TaskType.URGENT, LocalDateTime.now(), 60);
        forbidden.setPriority(6);
        taskRepository.save(forbidden);
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalArgumentException.class, () -> schedule.claimTask(forbidden.getId(), operator.getId()));
        assertEquals(TaskStatus.UNASSIGNED, forbidden.getStatus());
        User admin = userRepository.save(new User(
            "cap_admin_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
            () -> schedule.assignTask(forbidden.getId(), operator.getId(), admin));

        SupportTask allowed = new SupportTask("В пределах допуска", TaskType.URGENT, LocalDateTime.now(), 60);
        allowed.setPriority(5);
        allowed.setDepartment("IT");
        schedule.addUrgentTask(allowed, operator.getId());
        var period = workPeriods.findByTaskIdAndEndedAtIsNull(allowed.getId()).orElseThrow();
        assertEquals(5, period.getPriorityAtAssignment());
        assertEquals(5, period.getMaxPriorityAtAssignment());
        userAdmin.setPriorityLimit(operator.getId(), 7);
        allowed.setPriority(0);
        allowed.setCompletedAt(LocalDateTime.now());
        allowed.setStatus(TaskStatus.DONE);
        evidence.onReleased(allowed, allowed.getCompletedAt(), true);
        var details = performanceService.computeFor(operator.getId()).score().details();
        var detail =
            details.stream().filter(item -> allowed.getId().equals(item.taskId())).findFirst().orElseThrow();
        assertEquals(5, detail.priority());
        assertEquals(5, detail.maximumPriority());
        assertEquals(8, detail.weight());
        assertTrue(detail.capturedPriority());
    }

    @Test
    void historicalScoreDoesNotOfferAccessToAnotherOperatorsCurrentTask() {
        User former = newOperator("former");
        User current = newOperator("current");
        SupportTask task = new SupportTask("Передана другому исполнителю", TaskType.PLANNED, baseTime, 60);
        task.setOperator(current);
        task.setStatus(TaskStatus.ASSIGNED);
        taskRepository.save(task);
        workPeriods.save(new com.karyakina.domain.TaskWorkPeriod(task.getId(), former.getId(), baseTime,
            baseTime.plusHours(1), baseTime.plusHours(3), false, 3, 7));
        evidence.setShift(former.getId(), baseTime.toLocalDate(), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(16, 0));
        var details = performanceService.computeFor(former.getId()).score().details();
        var detail =
            details.stream().filter(item -> task.getId().equals(item.taskId())).findFirst().orElseThrow();
        assertTrue(detail.available());
        org.junit.jupiter.api.Assertions.assertFalse(detail.ownAccess());
    }

    @Autowired private PerformanceAdjustmentService automaticAdjustments;

    @Autowired private com.karyakina.repository.PerformanceAdjustmentRepository adjustmentRepository;

    @Test
    void automaticBonusIsAwardedOnceAndCancellationRemainsEffective() {
        User operator = newOperator("bonus");
        evidence.setShift(operator.getId(), baseTime.toLocalDate(), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(16, 0));
        saveCompleted(operator, TaskType.PLANNED, 7, null, baseTime);
        automaticAdjustments.refresh(operator.getId());
        automaticAdjustments.refresh(operator.getId());
        var result = performanceService.computeFor(operator.getId());
        assertEquals(4.36, result.score().coefficient());
        assertEquals(0.02, result.adjustments().applied());
        assertEquals(4.38, result.coefficient());
        var entries = adjustmentRepository.findAllByOperatorIdOrderByAwardedAtDescIdDesc(operator.getId());
        assertEquals(1, entries.size());
        Long adjustmentId = entries.getFirst().getId();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
            () -> automaticAdjustments.cancel(adjustmentId, operator, "Не администратор"));
        User admin = userRepository.save(new User(
            "cancel_admin_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalArgumentException.class, () -> automaticAdjustments.cancel(adjustmentId, admin, " "));
        automaticAdjustments.cancel(adjustmentId, admin, "Ошибочное начисление");
        automaticAdjustments.cancel(adjustmentId, admin, "Повтор запроса");
        automaticAdjustments.refresh(operator.getId());
        var after = performanceService.computeFor(operator.getId());
        assertEquals(4.36, after.coefficient());
        assertEquals(0.0, after.adjustments().applied());
        var cancelled = adjustmentRepository.findById(adjustmentId).orElseThrow();
        assertEquals("Ошибочное начисление", cancelled.getCancellationReason());
        assertEquals(
            1, adjustmentRepository.findAllByOperatorIdOrderByAwardedAtDescIdDesc(operator.getId()).size());
    }

    @Test
    void automaticAdjustmentTotalsAndFinalScoreStayWithinAgreedLimits() {
        User rewarded = newOperator("rewarded");
        User penalized = newOperator("penalized");
        for (User operator : List.of(rewarded, penalized)) {
            evidence.setShift(operator.getId(), baseTime.toLocalDate(), OperatorShift.Status.PRESENT,
                LocalTime.of(8, 0), LocalTime.of(16, 0));
        }
        for (int index = 0; index < 12; index++) {
            saveCompleted(rewarded, TaskType.PLANNED, 7, null, baseTime.plusMinutes(index));
        }
        for (int index = 0; index < 9; index++) {
            saveCompleted(penalized, TaskType.PLANNED, 0, null, baseTime.plusMinutes(index));
        }
        for (SupportTask task : performanceService.completedTasksFor(penalized.getId())) {
            var review = new TaskQualityReview(task.getId(), "author", baseTime.plusHours(1), "Дефект");
            review.decide("admin", LocalDateTime.now().minusMinutes(1), true, "Вина подтверждена");
            reviews.save(review);
        }
        automaticAdjustments.refresh(rewarded.getId());
        automaticAdjustments.refresh(penalized.getId());
        var bonus = performanceService.computeFor(rewarded.getId());
        var penalty = performanceService.computeFor(penalized.getId());
        assertEquals(0.24, bonus.adjustments().raw());
        assertEquals(0.10, bonus.adjustments().applied());
        assertEquals(6.28, bonus.coefficient());
        assertEquals(-2.25, penalty.adjustments().raw());
        assertEquals(-2.0, penalty.adjustments().applied());
        assertEquals(2.24, penalty.coefficient(), 0.001);
    }

    private final LocalDateTime baseTime =
        LocalDateTime.now()
            .minusDays(14)
            .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
            .toLocalDate()
            .atTime(9, 0);

    private User newOperator(String prefix) {
        return userRepository.save(new User(
            prefix + "_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
    }

    @Test
    void priorityIsInformationalAndNoShiftsMeansNoDeadlineObservations() {
        User cheater = newOperator("cheater");
        for (int i = 0; i < 10; i++) {
            saveCompleted(cheater, TaskType.PLANNED, 0, null, baseTime.plusMinutes(i));
        }

        User honest = newOperator("honest");
        saveCompleted(honest, TaskType.PLANNED, 7, null, baseTime);
        saveCompleted(honest, TaskType.PLANNED, 7, null, baseTime.plusMinutes(1));

        OperatorPerformance cheaterStat = performanceService.computeFor(cheater.getId());
        OperatorPerformance honestStat = performanceService.computeFor(honest.getId());

        assertEquals(10, cheaterStat.completedCount());
        assertEquals(2, honestStat.completedCount());
        assertEquals(0, cheaterStat.score().deadlineCount());
        assertEquals(0, honestStat.score().deadlineCount());
    }

    @Test
    void avgPriorityDoesNotAddOne() {
        User operator = newOperator("avgtest");
        saveCompleted(operator, TaskType.PLANNED, 0, null, baseTime);
        saveCompleted(operator, TaskType.PLANNED, 7, null, baseTime.plusMinutes(1));

        OperatorPerformance stat = performanceService.computeFor(operator.getId());

        // (0 + 7) / 2 = 3.5
        assertEquals(3.5, stat.avgPriority(), 0.001);
    }

    /**
     * День 48: "просроченность" теперь считается по отклонению факт.завершения
     * от теоретического плана (настраиваемый порог, по умолчанию 4 часа), а не
     * по старому 15-минутному SLA реакции срочных — и это применимо к ЛЮБОМУ
     * типу задачи, не только к срочным.
     */
    @Test
    void completionOverdueReducesCoefficient() {
        User late = newOperator("late");
        saveCompletedWithDelay(late, 5, baseTime, 300);
        User onTime = newOperator("onTime");
        saveCompletedWithDelay(onTime, 5, baseTime, 5);

        OperatorPerformance lateStat = performanceService.computeFor(late.getId());
        OperatorPerformance onTimeStat = performanceService.computeFor(onTime.getId());

        assertEquals(lateStat.avgPriority(), onTimeStat.avgPriority(), 0.001);
        assertTrue(lateStat.coefficient() < onTimeStat.coefficient(),
            "Завершение сильно позже плана должно снижать коэффициент при равном среднем приоритете");
    }

    @Test
    void avgComplexityIgnoresUnratedTasksAndIsNullWhenNoneRated() {
        User operator = newOperator("complexitytest");
        saveCompleted(operator, TaskType.PLANNED, 3, 6, baseTime);
        saveCompleted(operator, TaskType.PLANNED, 3, null, baseTime.plusMinutes(1));

        OperatorPerformance stat = performanceService.computeFor(operator.getId());
        assertEquals(6.0, stat.avgComplexity(), 0.001);

        User unrated = newOperator("unrated");
        saveCompleted(unrated, TaskType.PLANNED, 3, null, baseTime);
        assertNull(performanceService.computeFor(unrated.getId()).avgComplexity());
    }

    @Test
    void operatorWithNoObservationsStartsAtFour() {
        User fresh = newOperator("fresh");

        OperatorPerformance stat = performanceService.computeFor(fresh.getId());

        assertEquals(0, stat.completedCount());
        assertEquals(4.0, stat.coefficient(), 0.001);
    }

    @Test
    void computeAllSortsByCoefficientDescending() {
        User top = newOperator("top");
        saveCompletedWithDelay(top, 7, baseTime, 0);
        User bottom = newOperator("bottom");
        saveCompletedWithDelay(bottom, 0, baseTime, 360);

        List<OperatorPerformance> all = performanceService.computeAll();
        int topIndex = indexOfUsername(all, top.getUsername());
        int bottomIndex = indexOfUsername(all, bottom.getUsername());

        assertTrue(
            topIndex < bottomIndex, "Оператор с более высоким коэффициентом должен идти раньше в списке");
    }

    @Test
    void completedTasksForReturnsOnlyThatOperatorsDoneTasks() {
        User operator = newOperator("detailtest");
        User other = newOperator("otherop");
        saveCompleted(operator, TaskType.PLANNED, 2, null, baseTime);
        saveCompleted(other, TaskType.PLANNED, 2, null, baseTime);
        SupportTask notDone = new SupportTask("В работе", TaskType.PLANNED, baseTime, 10);
        notDone.setOperator(operator);
        notDone.setStatus(TaskStatus.ASSIGNED);
        taskRepository.save(notDone);

        List<SupportTask> tasks = performanceService.completedTasksFor(operator.getId());

        assertEquals(1, tasks.size());
        assertEquals(TaskStatus.DONE, tasks.get(0).getStatus());
    }

    @Test
    void formulaUsesOnlyDeadlinesAndQuality() {
        assertEquals(4.00, PerformanceScore.calculate(0, 0, 0, 0).coefficient());
        assertEquals(4.36, PerformanceScore.calculate(1, 1, 1, 1).coefficient());
        assertEquals(5.33, PerformanceScore.calculate(5, 5, 5, 5).coefficient());
        assertEquals(5.20, PerformanceScore.calculate(10, 10, 10, 0).coefficient());
        assertEquals(0.1767767, PerformanceScore.deadlineScore(40), 0.000001);
    }

    @Test
    void adminAssignmentImmediatelyStartsWorkAndCannotBeClaimedAgain() {
        User operator = newOperator("target");
        User stranger = newOperator("stranger");
        User admin = userRepository.save(
            new User("adm_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        LocalDateTime now = LocalDateTime.now();
        SupportTask task =
            taskRepository.save(new SupportTask("Прямое назначение", TaskType.URGENT, now, 10));
        Long taskId = task.getId();
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalArgumentException.class, () -> schedule.assignTask(taskId, operator.getId(), stranger));

        schedule.assignTask(taskId, operator.getId(), admin);
        SupportTask assigned = schedule.getTask(taskId);
        assertEquals(TaskStatus.ASSIGNED, assigned.getStatus());
        assertEquals(operator.getId(), assigned.getAddressedTo().getId());
        assertEquals(operator.getId(), assigned.getOperator().getId());
        assertTrue(assigned.getClaimedAt() != null);
        assertTrue(schedule.getUnassignedTasks().stream().noneMatch(open -> taskId.equals(open.getId())));
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalArgumentException.class, () -> schedule.claimTask(taskId, stranger.getId()));
    }

    @Test
    void legacyShiftModeUsesCalendarRegardlessOfAttendance() {
        User operator = newOperator("sla");
        LocalDateTime due = baseTime.toLocalDate().atTime(15, 0);
        SupportTask task = new SupportTask("Расчёт SLA", TaskType.PLANNED, due.minusHours(1), 60);
        task.setOperator(operator);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(due.plusDays(2).withHour(11));
        task.setCompletionDueAt(due);
        task.setStartTime(due.minusDays(1));
        taskRepository.save(task);

        settings.setCompletionSla(SlaClock.CALENDAR);
        var calendar = performanceService.computeFor(operator.getId());
        assertEquals(44 * 60L, calendar.sla().results().get(task.getId()).minutes());
        assertEquals(1, calendar.overdueCount());

        settings.setCompletionSla(SlaClock.OPERATOR_SHIFTS);
        evidence.setShift(operator.getId(), due.toLocalDate(), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(16, 0));
        evidence.setShift(operator.getId(), due.plusDays(2).toLocalDate(), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(12, 0));
        var incomplete = performanceService.computeFor(operator.getId());
        assertEquals(1, incomplete.measuredCount());
        assertEquals(44 * 60L, incomplete.sla().results().get(task.getId()).minutes());

        evidence.setShift(
            operator.getId(), due.plusDays(1).toLocalDate(), OperatorShift.Status.SICK, null, null);
        var shifts = performanceService.computeFor(operator.getId());
        assertEquals(44 * 60L, shifts.sla().results().get(task.getId()).minutes());
        assertEquals(1, shifts.overdueCount());

        settings.setCompletionSla(SlaClock.OPERATOR_SHIFTS);
        assertEquals(1, performanceService.computeFor(operator.getId()).overdueCount());
        settings.setCompletionSla(SlaClock.CALENDAR);
        assertEquals(shifts.coefficient(), performanceService.computeFor(operator.getId()).coefficient());
    }

    @Test
    void pendingReviewBecomesQualityFailureOnlyAfterAdministratorDecision() {
        User operator = newOperator("quality");
        saveCompleted(operator, TaskType.PLANNED, 2, null, baseTime);
        SupportTask task = performanceService.completedTasksFor(operator.getId()).getFirst();
        User admin = userRepository.save(
            new User("adm_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        var review = reviews.save(
            new TaskQualityReview(task.getId(), "author", baseTime.plusDays(1), "Нужна переделка"));
        assertEquals(0, performanceService.computeFor(operator.getId()).score().qualityCount());
        evidence.decideReview(task.getId(), admin, true, "Дефект подтверждён");
        assertEquals(true, review.getOperatorFault());
        var score = performanceService.computeFor(operator.getId()).score();
        assertEquals(1, score.qualityCount());
        assertEquals(0.4819277108, score.quality(), 0.001);
    }

    @Test
    void sickDayDoesNotAddOverdueHoursToOpenTask() {
        User operator = newOperator("sick");
        LocalDateTime due = baseTime.toLocalDate().atTime(16, 0);
        SupportTask task = new SupportTask("Открытая заявка", TaskType.PLANNED, due.minusHours(1), 60);
        task.setOperator(operator);
        task.setStatus(TaskStatus.ASSIGNED);
        taskRepository.save(task);
        evidence.setShift(operator.getId(), baseTime.toLocalDate(), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(16, 0));
        evidence.setShift(
            operator.getId(), baseTime.plusDays(1).toLocalDate(), OperatorShift.Status.SICK, null, null);
        evidence.setShift(operator.getId(), baseTime.plusDays(2).toLocalDate(), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(16, 0));
        var score = performanceService.computeFor(operator.getId()).score();
        assertEquals(1, score.deadlineCount());
        assertEquals((5 + Math.pow(2, -0.5) / 8) / (10 + 1.0 / 8), score.deadlines(), 0.001);
        var detail = score.details()
                         .stream()
                         .filter(item -> task.getId().equals(item.taskId()))
                         .findFirst()
                         .orElseThrow();
        assertEquals(8.0, detail.workingHoursLate(), 0.001);
        assertEquals(Math.pow(2, -0.5), detail.deadlineScore(), 0.001);
    }

    private int indexOfUsername(List<OperatorPerformance> all, String username) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).username().equals(username)) {
                return i;
            }
        }
        throw new IllegalStateException("Не найден оператор " + username);
    }

    private void saveCompleted(
        User operator, TaskType type, int priority, Integer complexity, LocalDateTime startTime) {
        SupportTask task = new SupportTask("Задача", type, startTime, 10);
        task.setOperator(operator);
        task.setPriority(priority);
        task.setComplexity(complexity);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(startTime.plusMinutes(10));
        taskRepository.save(task);
    }

    /**
     * durationMinutes фиксирован на 10 — completedAt задаётся через delayMinutes после теоретического конца
     * (startTime+10).
     */
    private void saveCompletedWithDelay(
        User operator, int priority, LocalDateTime startTime, int delayMinutes) {
        SupportTask task = new SupportTask("Задача", TaskType.URGENT, startTime, 10);
        task.setOperator(operator);
        task.setPriority(priority);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(startTime.plusMinutes(10 + delayMinutes));
        evidence.setShift(operator.getId(), startTime.toLocalDate(), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(16, 0));
        taskRepository.save(task);
    }
}
