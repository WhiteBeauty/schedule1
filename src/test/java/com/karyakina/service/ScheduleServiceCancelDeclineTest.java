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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * День 46: отмена (создателем) и отказ (оператором) от уже взятой заявки
 * теперь действуют сразу, без одобрения админа — замена ScheduleServicePendingActionTest
 * (день 37), который проверял старую очередь через PendingActionType.
 */
@SpringBootTest
@Transactional
class ScheduleServiceCancelDeclineTest {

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
    void creatorCancellingMakesTaskCancelledImmediatelyAndNotifiesOperator() {
        SupportTask task = assignedTask();

        scheduleService.cancelTask(task.getId(), creator.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.CANCELLED, reloaded.getStatus());

        // assignedTask() уже шлёт оператору TASK_ASSIGNED при адресации — тут
        // проверяем, что добавилось именно TASK_CANCELLED.
        List<Notification> notifications = notificationService.findForUser(operator.getId());
        assertTrue(notifications.stream().anyMatch(n -> n.getType() == NotificationType.TASK_CANCELLED));
    }

    @Test
    void strangerCannotCancel() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.cancelTask(task.getId(), stranger.getId()));
    }

    @Test
    void cannotCancelAlreadyCancelledTask() {
        SupportTask task = assignedTask();
        scheduleService.cancelTask(task.getId(), creator.getId());

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.cancelTask(task.getId(), creator.getId()));
    }

    @Test
    void operatorDecliningReleasesTaskBackToUnassignedImmediatelyAndNotifiesCreator() {
        SupportTask task = assignedTask();
        User admin = userRepository.save(new User("adm_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        scheduleService.setComplexity(task.getId(), operator.getId(), 5);

        String reason = "Не хватает квалификации. ".repeat(16).trim();
        scheduleService.declineTask(task.getId(), operator.getId(), reason);

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.UNASSIGNED, reloaded.getStatus());
        assertNull(reloaded.getOperator());
        assertNull(reloaded.getAddressedTo());
        assertNull(reloaded.getClaimedAt());
        assertNull(reloaded.getComplexity());
        assertTrue(scheduleService.getUnassignedTasks().stream().anyMatch(t -> t.getId().equals(task.getId())));

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.TASK_DECLINED, notifications.get(0).getType());
        var adminNotifications = notificationService.findForUser(admin.getId());
        assertEquals(1, adminNotifications.size());
        assertTrue(adminNotifications.getFirst().getMessage().contains(operator.getUsername()));
        assertTrue(adminNotifications.getFirst().getMessage().endsWith(reason));
        assertTrue(scheduleService.getOperatorDeclines().stream()
                .anyMatch(entry -> task.getId().equals(entry.getTaskId()) && reason.equals(entry.getDetails())));

        scheduleService.claimTask(task.getId(), otherOperator.getId());
        assertEquals(otherOperator.getId(), scheduleService.getTask(task.getId()).getOperator().getId());
    }

    @Test
    void oldUrgentTaskStaysInThePoolAfterDeclineAndAutoAssignment() {
        SupportTask urgent = new SupportTask("Срочная заявка", TaskType.URGENT, nineAm, 15);
        urgent.setDepartment("IT");
        urgent.setCreatedBy(creator);
        scheduleService.addUrgentTask(urgent, operator.getId());
        urgent.setRequestedAt(nineAm.minusDays(14));
        scheduleService.declineTask(urgent.getId(), operator.getId(), "Другая работа");
        scheduleService.autoAssignOverdueUrgentTasks();
        assertEquals(TaskStatus.UNASSIGNED, scheduleService.getTask(urgent.getId()).getStatus());
    }

    @Test
    void declineWithoutReasonFails() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.declineTask(task.getId(), operator.getId(), "  "));
    }

    @Test
    void unrelatedOperatorCannotDecline() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.declineTask(task.getId(), otherOperator.getId(), "Причина"));
    }

    @Test
    void cannotDeclineTaskThatIsNotAssigned() {
        SupportTask task = assignedTask();
        scheduleService.declineTask(task.getId(), operator.getId(), "Причина");

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.declineTask(task.getId(), operator.getId(), "Снова"));
    }
}
