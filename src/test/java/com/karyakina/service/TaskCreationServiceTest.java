package com.karyakina.service;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.TaskWorkPeriodRepository;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class TaskCreationServiceTest {
    @Autowired private TaskCreationService creation;
    @Autowired private ScheduleService schedule;
    @Autowired private UserRepository users;
    @Autowired private TaskWorkPeriodRepository periods;
    @Autowired private PerformanceEvidenceService evidence;
    @Autowired private OperatorPerformanceService performance;
    @Autowired private Clock clock;

    private User admin;
    private User operator;
    private LocalDateTime historicalStart;

    @BeforeEach
    void setUp() {
        admin = newUser(User.Role.ADMIN);
        operator = newUser(User.Role.OPERATOR);
        historicalStart = LocalDateTime.now(clock).minusDays(2).withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    @Test
    void historicalWorkClosesAtReportedTimeAndKeepsCurrentScheduleUnchanged() {
        SupportTask current = new SupportTask("Сегодняшняя работа", TaskType.PLANNED,
                LocalDateTime.now(clock).plusDays(1).withHour(9), 60);
        current.setDepartment("ИТ");
        schedule.addPlannedTask(current, operator.getId());
        LocalDateTime currentStart = current.getStartTime();
        TaskRequest request = historicalRequest();

        SupportTask task = creation.create(request, TaskType.PLANNED, admin);

        assertEquals(TaskStatus.DONE, task.getStatus());
        assertEquals(historicalStart, task.getStartTime());
        assertEquals(request.getCompletedAt(), task.getCompletedAt());
        assertEquals(operator.getId(), task.getOperator().getId());
        assertEquals(operator.getId(), task.getCompletedBy().getId());
        assertEquals(historicalStart.plusMinutes(30), task.getCompletionDeadline());
        assertEquals(currentStart, schedule.getTask(current.getId()).getStartTime());
        assertFalse(schedule.getUnassignedTasks().stream().anyMatch(row -> row.getId().equals(task.getId())));
        assertNull(task.getClaimStageMinutes(), "Внесение истории не создаёт отрицательное время ответа");
        assertEquals(2, schedule.getHistory(task.getId()).size());
    }

    @Test
    void historicalCompletionUsesPrioritySnapshotAndContributesToCoefficient() {
        operator.setMaxPriority(5);
        evidence.setShift(operator.getId(), historicalStart.toLocalDate(), OperatorShift.Status.PRESENT,
                LocalTime.of(8, 0), LocalTime.of(16, 0));
        TaskRequest request = historicalRequest();
        request.setPriority(5);
        request.setCompletedAt(historicalStart.plusHours(2));

        SupportTask task = creation.create(request, TaskType.PLANNED, admin);
        var period = periods.findAllByOperatorId(operator.getId()).getFirst();
        var result = performance.computeFor(operator.getId());

        assertEquals(historicalStart, period.getStartedAt());
        assertEquals(request.getCompletedAt(), period.getEndedAt());
        assertTrue(period.isCompleted());
        assertEquals(5, period.getPriorityAtAssignment());
        assertEquals(5, period.getMaxPriorityAtAssignment());
        assertEquals(1, result.completedCount());
        assertEquals(1, result.score().deadlineCount());
        assertTrue(result.score().deadlines() < 0.6, "Просрочка снижает балл относительно одной работы в срок");
        assertTrue(result.sla().results().get(task.getId()).breached());
    }

    @Test
    void userPlannedWorkWaitsForApprovalThenClosesWithOriginalFacts() {
        TaskRequest request = historicalRequest();
        SupportTask task = creation.create(request, TaskType.PLANNED, newUser(User.Role.USER));

        assertEquals(TaskStatus.PENDING_APPROVAL, task.getStatus());
        assertNull(task.getOperator());
        assertNull(task.getCompletedAt());
        assertTrue(periods.findAllByOperatorId(operator.getId()).isEmpty());
        schedule.approveTask(task.getId());

        assertEquals(TaskStatus.DONE, task.getStatus());
        assertEquals(historicalStart, task.getStartTime());
        assertEquals(request.getCompletedAt(), task.getCompletedAt());
        assertEquals(1, periods.findAllByOperatorId(operator.getId()).size());
        assertThrows(IllegalArgumentException.class, () -> schedule.approveTask(task.getId()));
    }

    @Test
    void missingCompletionOrOperatorCannotCreateHistoricalWork() {
        TaskRequest request = historicalRequest();
        request.setCompletedAt(null);
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.PLANNED, admin));

        request.setCompletedAt(historicalStart.plusMinutes(30));
        request.setAddressedToId(null);
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.URGENT, admin));
    }

    @Test
    void invalidCompletionAndReasonAreRejected() {
        TaskRequest request = historicalRequest();
        request.setCompletedAt(historicalStart.minusMinutes(1));
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.URGENT, admin));
        request.setCompletedAt(LocalDateTime.now(clock).plusDays(1));
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.URGENT, admin));
        request.setCompletedAt(historicalStart.plusMinutes(30));
        request.setBackdateComment(" ");
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.URGENT, admin));
    }

    @Test
    void operatorRoleAndPriorityAreCheckedForHistoricalWork() {
        TaskRequest request = historicalRequest();
        request.setAddressedToId(admin.getId());
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.PLANNED, admin));
        request.setAddressedToId(operator.getId());
        operator.setMaxPriority(2);
        request.setPriority(3);
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.PLANNED, admin));
        assertThrows(IllegalArgumentException.class, () -> creation.create(request, TaskType.PLANNED, operator));
    }

    @Test
    void currentMinuteAndOmittedDateAreNotHistorical() {
        TaskRequest request = historicalRequest();
        request.setStartTime(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MINUTES));
        request.setCompletedAt(null);
        request.setBackdateComment(null);
        SupportTask explicit = creation.create(request, TaskType.URGENT, admin);
        request.setStartTime(null);
        SupportTask automatic = creation.create(request, TaskType.URGENT, admin);

        assertEquals(TaskStatus.ASSIGNED, explicit.getStatus());
        assertFalse(explicit.isHistoricalEntry());
        assertEquals(TaskStatus.ASSIGNED, automatic.getStatus());
        assertFalse(automatic.isHistoricalEntry());
        assertNull(explicit.getBackdateComment());
    }

    @Test
    void historicalWorkCanBeRecordedOnSaturday() {
        TaskRequest request = historicalRequest();
        request.setStartTime(historicalStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY)));
        request.setCompletedAt(request.getStartTime().plusMinutes(30));
        SupportTask historical = creation.create(request, TaskType.URGENT, admin);
        assertEquals(DayOfWeek.SATURDAY, historical.getStartTime().getDayOfWeek());
        assertEquals(TaskStatus.DONE, historical.getStatus());
    }

    private TaskRequest historicalRequest() {
        TaskRequest request = new TaskRequest();
        request.setTitle("Внесённая выполненная работа");
        request.setDepartment("Отдел 123");
        request.setDescription("Компьютер восстановлен, вносим запись после выполнения");
        request.setDurationMinutes(30);
        request.setStartTime(historicalStart);
        request.setCompletedAt(historicalStart.plusMinutes(30));
        request.setAddressedToId(operator.getId());
        request.setBackdateComment("Внесено по журналу выполненных работ");
        return request;
    }

    private User newUser(User.Role role) {
        return users.save(new User("history_" + UUID.randomUUID(), "unused-test-password", role));
    }
}
