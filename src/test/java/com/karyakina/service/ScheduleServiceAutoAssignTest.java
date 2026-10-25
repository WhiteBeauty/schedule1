package com.karyakina.service;

import com.karyakina.domain.Notification;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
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

/**
 * Проверяет день 38: таймер на взятие срочной заявки зависит от приоритета —
 * если никто не взял вовремя, система сама назначает на наименее загруженного.
 */
@SpringBootTest
@Transactional
class ScheduleServiceAutoAssignTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SupportTaskRepository taskRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User creator;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        creator = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    /** Создаёт неадресованную срочную и "состаривает" requestedAt на заданное число минут назад. */
    private SupportTask overdueUrgentTask(int priority, int minutesAgo) {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, nineAm, 10);
        task.setDepartment("IT");
        task.setPriority(priority);
        task.setCreatedBy(creator);
        scheduleService.addUrgentTask(task, null);

        task.setRequestedAt(LocalDateTime.now().minusMinutes(minutesAgo));
        return taskRepository.save(task);
    }

    @Test
    void overdueHighPriorityTaskGetsAutoAssigned() {
        User operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        SupportTask task = overdueUrgentTask(7, 10); // таймер для приоритета 7 — 5 минут

        int assigned = scheduleService.autoAssignOverdueUrgentTasks();

        assertEquals(1, assigned);
        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(TaskStatus.ASSIGNED, reloaded.getStatus());
        assertEquals(operator.getId(), reloaded.getOperator().getId());
    }

    @Test
    void notYetOverdueTaskStaysUnassigned() {
        userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        SupportTask task = overdueUrgentTask(0, 10); // таймер для приоритета 0 — 90 минут, 10 не хватит

        int assigned = scheduleService.autoAssignOverdueUrgentTasks();

        assertEquals(0, assigned);
        assertEquals(TaskStatus.UNASSIGNED, scheduleService.getTask(task.getId()).getStatus());
    }

    @Test
    void autoAssignPicksLeastLoadedOperator() {
        User busyOperator = userRepository.save(new User("op_busy_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        User freeOperator = userRepository.save(new User("op_free_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        SupportTask busyTask = new SupportTask("Уже занят", TaskType.PLANNED, nineAm, 15);
        busyTask.setDepartment("IT");
        busyTask.setPriority(1);
        scheduleService.addPlannedTask(busyTask, busyOperator.getId());

        SupportTask overdue = overdueUrgentTask(6, 15); // таймер для приоритета 6 — 10 минут

        scheduleService.autoAssignOverdueUrgentTasks();

        assertEquals(freeOperator.getId(), scheduleService.getTask(overdue.getId()).getOperator().getId());
    }

    @Test
    void autoAssignNotifiesOperatorAndCreator() {
        User operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        SupportTask task = overdueUrgentTask(5, 20); // таймер для приоритета 5 — 15 минут

        scheduleService.autoAssignOverdueUrgentTasks();

        List<Notification> operatorNotifications = notificationService.findForUser(operator.getId());
        assertTrue(operatorNotifications.stream().anyMatch(n -> n.getType() == NotificationType.TASK_ASSIGNED));

        List<Notification> creatorNotifications = notificationService.findForUser(creator.getId());
        assertTrue(creatorNotifications.stream().anyMatch(n -> n.getType() == NotificationType.TASK_CLAIMED));
    }

    @Test
    void taskWithoutRequestedAtIsIgnored() {
        userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        SupportTask task = new SupportTask("Без requestedAt", TaskType.URGENT, nineAm, 10);
        task.setDepartment("IT");
        task.setPriority(7);
        task.setStatus(TaskStatus.UNASSIGNED);
        taskRepository.save(task);

        int assigned = scheduleService.autoAssignOverdueUrgentTasks();

        assertEquals(0, assigned);
        assertNull(scheduleService.getTask(task.getId()).getOperator());
    }

}
