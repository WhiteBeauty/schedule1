package com.karyakina.service;

import com.karyakina.domain.Notification;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.SupportTask;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверяет день 29: уведомления срабатывают при взятии заявки и при адресации плановой/срочной. */
@SpringBootTest
@Transactional
class ScheduleServiceNotificationTriggersTest {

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

    @Test
    void claimingUnassignedTaskNotifiesCreator() {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, nineAm, 15);
        task.setDepartment("Бухгалтерия");
        task.setPriority(4);
        task.setCreatedBy(creator);
        scheduleService.addUrgentTask(task, null);

        scheduleService.claimTask(task.getId(), operator.getId());

        List<Notification> notifications = notificationService.findForUser(creator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.TASK_CLAIMED, notifications.get(0).getType());
        assertTrue(notifications.get(0).getMessage().contains(operator.getUsername()));
    }

    @Test
    void claimingTaskWithoutCreatorDoesNotFail() {
        SupportTask task = new SupportTask("Заявка без автора", TaskType.URGENT, nineAm, 15);
        task.setDepartment("Бухгалтерия");
        task.setPriority(4);
        scheduleService.addUrgentTask(task, null);

        scheduleService.claimTask(task.getId(), operator.getId());

        assertEquals(0, notificationService.countUnread(operator.getId()));
    }

    @Test
    void addressingPlannedTaskNotifiesAddressedOperator() {
        SupportTask task = new SupportTask("Плановая", TaskType.PLANNED, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);

        scheduleService.addPlannedTask(task, operator.getId());

        List<Notification> notifications = notificationService.findForUser(operator.getId());
        assertEquals(1, notifications.size());
        assertEquals(NotificationType.TASK_ASSIGNED, notifications.get(0).getType());
    }

    @Test
    void urgentTaskWithoutAddresseeDoesNotNotifyAnyOperator() {
        SupportTask task = new SupportTask("Срочная без адресата", TaskType.URGENT, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(5);
        task.setCreatedBy(creator);

        scheduleService.addUrgentTask(task, null);

        assertEquals(0, notificationService.countUnread(operator.getId()));
    }
}
