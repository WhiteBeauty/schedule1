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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверяет завершение заявок (день 26): кто может завершить и в каком статусе. */
@SpringBootTest
@Transactional
class ScheduleServiceCompleteTest {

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
    void assignedOperatorCanComplete() {
        SupportTask task = assignedTask();

        scheduleService.completeTask(task.getId(), operator.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.DONE, reloaded.getStatus());
        assertEquals(operator.getId(), reloaded.getCompletedBy().getId());
        assertNotNull(reloaded.getCompletedAt());
    }

    @Test
    void creatorCanComplete() {
        SupportTask task = assignedTask();

        scheduleService.completeTask(task.getId(), creator.getId());

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.DONE, reloaded.getStatus());
        assertEquals(creator.getId(), reloaded.getCompletedBy().getId());
    }

    @Test
    void unrelatedPersonCannotComplete() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class, () -> scheduleService.completeTask(task.getId(), stranger.getId()));
    }

    @Test
    void unrelatedOperatorCannotComplete() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.completeTask(task.getId(), otherOperator.getId()));
    }

    @Test
    void cannotCompleteUnassignedTask() {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);
        scheduleService.addUrgentTask(task, null);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.completeTask(task.getId(), creator.getId()));
    }

    @Test
    void cannotCompleteAlreadyDoneTask() {
        SupportTask task = assignedTask();
        scheduleService.completeTask(task.getId(), operator.getId());

        assertThrows(IllegalArgumentException.class, () -> scheduleService.completeTask(task.getId(), operator.getId()));
    }

    @Test
    void completingAsOperatorNotifiesCreator() {
        SupportTask task = assignedTask();

        scheduleService.completeTask(task.getId(), operator.getId());

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertTrue(notifications.stream().anyMatch(n -> n.getType() == NotificationType.TASK_COMPLETED));
    }

    @Test
    void completingAsCreatorDoesNotNotifySelf() {
        SupportTask task = assignedTask();

        scheduleService.completeTask(task.getId(), creator.getId());

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertFalse(notifications.stream().anyMatch(n -> n.getType() == NotificationType.TASK_COMPLETED));
    }

    @Test
    void assignedOperatorCanSetComplexity() {
        SupportTask task = assignedTask();

        scheduleService.setComplexity(task.getId(), operator.getId(), 5);

        assertEquals(5, scheduleService.getTask(task.getId()).getComplexity());
    }

    @Test
    void operatorCanChangeComplexityAfterCompletion() {
        SupportTask task = assignedTask();
        scheduleService.setComplexity(task.getId(), operator.getId(), 3);
        scheduleService.completeTask(task.getId(), operator.getId());

        scheduleService.setComplexity(task.getId(), operator.getId(), 7);

        assertEquals(7, scheduleService.getTask(task.getId()).getComplexity());
    }

    @Test
    void unrelatedOperatorCannotSetComplexity() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.setComplexity(task.getId(), otherOperator.getId(), 4));
    }

    @Test
    void cannotSetComplexityOnUnassignedTask() {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);
        scheduleService.addUrgentTask(task, null);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.setComplexity(task.getId(), operator.getId(), 4));
    }

    @Test
    void complexityOutOfRangeIsRejected() {
        SupportTask task = assignedTask();

        assertThrows(IllegalArgumentException.class, () -> scheduleService.setComplexity(task.getId(), operator.getId(), 0));
        assertThrows(IllegalArgumentException.class, () -> scheduleService.setComplexity(task.getId(), operator.getId(), 8));
    }
}
