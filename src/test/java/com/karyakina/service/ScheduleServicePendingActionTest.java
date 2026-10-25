package com.karyakina.service;

import com.karyakina.domain.Notification;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.PendingActionType;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Проверяет день 37: запрос на отмену (от создателя) и отказ (от оператора)
 * уже взятой заявки — оба идут через решение админа, заявка не меняется, пока
 * он не решит.
 */
@SpringBootTest
@Transactional
class ScheduleServicePendingActionTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User operator;
    private User otherOperator;
    private User creator;
    private User stranger;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        otherOperator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        creator = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        stranger = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    private SupportTask assignedTask() {
        SupportTask task = new SupportTask("Заявка", TaskType.PLANNED, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);
        scheduleService.addPlannedTask(task, operator.getId());
        return task;
    }

    @Test
    void creatorCanRequestCancellationOfAssignedTask() {
        SupportTask task = assignedTask();

        scheduleService.requestCancellation(task.getId(), creator.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(PendingActionType.CANCELLATION, reloaded.getPendingAction());
        assertEquals(TaskStatus.ASSIGNED, reloaded.getStatus());
    }

    @Test
    void strangerCannotRequestCancellation() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.requestCancellation(task.getId(), stranger.getId()));
    }

    @Test
    void cannotRequestCancellationTwice() {
        SupportTask task = assignedTask();
        scheduleService.requestCancellation(task.getId(), creator.getId());

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.requestCancellation(task.getId(), creator.getId()));
    }

    @Test
    void assignedOperatorCanRequestDeclineWithReason() {
        SupportTask task = assignedTask();

        scheduleService.requestDecline(task.getId(), operator.getId(), "Не хватает квалификации");

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(PendingActionType.DECLINE, reloaded.getPendingAction());
        assertEquals("Не хватает квалификации", reloaded.getPendingActionReason());
    }

    @Test
    void declineWithoutReasonFails() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.requestDecline(task.getId(), operator.getId(), "  "));
    }

    @Test
    void unrelatedOperatorCannotRequestDecline() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.requestDecline(task.getId(), otherOperator.getId(), "Причина"));
    }

    @Test
    void approvingCancellationMakesTaskCancelledAndNotifiesCreator() {
        SupportTask task = assignedTask();
        scheduleService.requestCancellation(task.getId(), creator.getId());

        scheduleService.approvePendingAction(task.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.CANCELLED, reloaded.getStatus());
        assertNull(reloaded.getPendingAction());

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.CANCELLATION_APPROVED, notifications.get(0).getType());
    }

    @Test
    void rejectingCancellationKeepsTaskAssignedAndNotifiesCreator() {
        SupportTask task = assignedTask();
        scheduleService.requestCancellation(task.getId(), creator.getId());

        scheduleService.rejectPendingAction(task.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.ASSIGNED, reloaded.getStatus());
        assertEquals(operator.getId(), reloaded.getOperator().getId());
        assertNull(reloaded.getPendingAction());

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.CANCELLATION_REJECTED, notifications.get(0).getType());
    }

    @Test
    void approvingDeclineReleasesTaskBackToUnassignedAndNotifiesCreator() {
        SupportTask task = assignedTask();
        scheduleService.requestDecline(task.getId(), operator.getId(), "Причина");

        scheduleService.approvePendingAction(task.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.UNASSIGNED, reloaded.getStatus());
        assertNull(reloaded.getOperator());
        assertNull(reloaded.getPendingAction());

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.DECLINE_APPROVED, notifications.get(0).getType());
    }

    @Test
    void rejectingDeclineKeepsOperatorAndNotifiesOperator() {
        SupportTask task = assignedTask();
        scheduleService.requestDecline(task.getId(), operator.getId(), "Причина");

        scheduleService.rejectPendingAction(task.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.ASSIGNED, reloaded.getStatus());
        assertEquals(operator.getId(), reloaded.getOperator().getId());

        // assignedTask() уже шлёт оператору TASK_ASSIGNED при адресации — тут
        // проверяем, что добавилось именно DECLINE_REJECTED, а не точное количество.
        List<Notification> notifications = notificationService.findForUser(operator.getId());
        assertTrue(notifications.stream().anyMatch(n -> n.getType() == NotificationType.DECLINE_REJECTED));
    }

    @Test
    void cannotResolveTaskWithoutPendingAction() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class, () -> scheduleService.approvePendingAction(task.getId()));
        assertThrows(IllegalArgumentException.class, () -> scheduleService.rejectPendingAction(task.getId()));
    }
}
