package com.karyakina.service;

import com.karyakina.domain.Notification;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверяет день 36: заявка от пользователя уходит на одобрение админу
 * (не становится активной сразу), админ одобряет (обычная UNASSIGNED/ASSIGNED,
 * SLA-таймер для срочной стартует именно тут) или отклоняет с комментарием.
 */
@SpringBootTest
@Transactional
class ScheduleServiceApprovalTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User operator;
    private User creator;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        creator = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    private SupportTask plannedTask() {
        SupportTask task = new SupportTask("Плановая", TaskType.PLANNED, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);
        return task;
    }

    private SupportTask urgentTask() {
        // Фиксированный будний startTime, а не null/"сейчас" — submitForApproval
        // всё ещё проверяет рабочий день при подаче (см. validateWorkingDay),
        // а "сейчас" в момент прогона теста может случайно оказаться выходным.
        SupportTask task = new SupportTask("Срочная", TaskType.URGENT, nineAm, 10);
        task.setDepartment("IT");
        task.setPriority(5);
        task.setCreatedBy(creator);
        return task;
    }

    @Test
    void submittingPlannedTaskStartsAsPendingApproval() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());

        assertEquals(TaskStatus.PENDING_APPROVAL, task.getStatus());
        assertNull(task.getOperator());
        assertEquals(operator.getId(), task.getAddressedTo().getId());
    }

    @Test
    void plannedTaskWithoutAddresseeIsRejectedAtSubmission() {
        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.submitPlannedForApproval(plannedTask(), null));
    }

    @Test
    void submittingUrgentTaskDoesNotStartSlaClockYet() {
        SupportTask task = scheduleService.submitUrgentForApproval(urgentTask(), null);

        assertEquals(TaskStatus.PENDING_APPROVAL, task.getStatus());
        assertNull(task.getRequestedAt());
    }

    @Test
    void approvingAddressedTaskAssignsOperatorAndNotifies() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());

        scheduleService.approveTask(task.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.ASSIGNED, reloaded.getStatus());
        assertEquals(operator.getId(), reloaded.getOperator().getId());

        List<Notification> notifications = notificationService.findForUser(operator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.TASK_ASSIGNED, notifications.get(0).getType());
    }

    @Test
    void approvingUrgentTaskStartsSlaClockAtApprovalTime() {
        SupportTask task = scheduleService.submitUrgentForApproval(urgentTask(), null);
        assertNull(task.getRequestedAt());

        scheduleService.approveTask(task.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.UNASSIGNED, reloaded.getStatus());
        assertNotNull(reloaded.getRequestedAt());
    }

    @Test
    void approvingUnaddressedUrgentTaskBecomesUnassigned() {
        SupportTask task = scheduleService.submitUrgentForApproval(urgentTask(), null);

        scheduleService.approveTask(task.getId());

        assertEquals(TaskStatus.UNASSIGNED, scheduleService.getTask(task.getId()).getStatus());
    }

    @Test
    void cannotApproveAlreadyApprovedTask() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());
        scheduleService.approveTask(task.getId());

        assertThrows(IllegalArgumentException.class, () -> scheduleService.approveTask(task.getId()));
    }

    @Test
    void rejectingTaskSetsCommentAndNotifiesCreator() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());

        scheduleService.rejectTask(task.getId(), "Неполное описание проблемы");

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.REJECTED, reloaded.getStatus());
        assertEquals("Неполное описание проблемы", reloaded.getRejectionComment());

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.TASK_REJECTED, notifications.get(0).getType());
        assertTrue(notifications.get(0).getMessage().contains("Неполное описание проблемы"));
    }

    @Test
    void rejectingWithoutCommentFails() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());

        assertThrows(IllegalArgumentException.class, () -> scheduleService.rejectTask(task.getId(), "  "));
    }

    @Test
    void cannotRejectAlreadyRejectedTask() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());
        scheduleService.rejectTask(task.getId(), "Причина");

        assertThrows(IllegalArgumentException.class, () -> scheduleService.rejectTask(task.getId(), "Другая причина"));
    }

    @Test
    void creatorCanEditOrDeletePendingApprovalTask() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());

        assertTrue(scheduleService.canEditOrDelete(task, creator.getId()));
    }

    @Test
    void creatorCannotEditOrDeleteRejectedTask() {
        SupportTask task = scheduleService.submitPlannedForApproval(plannedTask(), operator.getId());
        scheduleService.rejectTask(task.getId(), "Причина");

        assertFalse(scheduleService.canEditOrDelete(task, creator.getId()));
    }
}
