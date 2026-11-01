package com.karyakina.service;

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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверяет право редактировать/удалять заявку (день 27): только создатель,
 * пока её не взял оператор (UNASSIGNED), либо администратор — в любом статусе.
 */
@SpringBootTest
@Transactional
class ScheduleServiceManageTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User creator;
    private User stranger;
    private User admin;
    private User operator;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        creator = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        stranger = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        admin = userRepository.save(new User("adm_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    private SupportTask unassignedUrgentByCreator() {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(3);
        task.setCreatedBy(creator);
        scheduleService.addUrgentTask(task, null);
        return task;
    }

    @Test
    void creatorCanManageOwnUnassignedTask() {
        SupportTask task = unassignedUrgentByCreator();

        assertTrue(scheduleService.canEditOrDelete(task, creator.getId()));
    }

    @Test
    void creatorCanEditOwnUnassignedTask() {
        SupportTask task = unassignedUrgentByCreator();

        scheduleService.updateTask(task.getId(), "Новое имя", 10, null, "HR", 5, null, null, creator.getId());

        assertEquals("Новое имя", scheduleService.getTask(task.getId()).getTitle());
    }

    @Test
    void updateTaskCanSetDescription() {
        SupportTask task = unassignedUrgentByCreator();

        scheduleService.updateTask(task.getId(), task.getTitle(), task.getDurationMinutes(), null,
                task.getDepartment(), task.getPriority(), "Подробности заявки", null, creator.getId());

        assertEquals("Подробности заявки", scheduleService.getTask(task.getId()).getDescription());
    }

    @Test
    void creatorCanDeleteOwnUnassignedTask() {
        SupportTask task = unassignedUrgentByCreator();

        scheduleService.deleteTask(task.getId(), creator.getId());

        assertThrows(IllegalArgumentException.class, () -> scheduleService.getTask(task.getId()));
    }

    @Test
    void creatorLosesManageRightsOnceTaskIsTaken() {
        SupportTask task = unassignedUrgentByCreator();
        scheduleService.claimTask(task.getId(), operator.getId());
        // claimTask меняет статус отдельным bulk-запросом (clearAutomatically=true) —
        // старая Java-ссылка на task этого не увидит, перечитываем из БД.
        SupportTask reloaded = scheduleService.getTask(task.getId());

        assertFalse(scheduleService.canEditOrDelete(reloaded, creator.getId()));
        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.deleteTask(task.getId(), creator.getId()));
    }

    @Test
    void strangerCannotManageSomeoneElsesTask() {
        SupportTask task = unassignedUrgentByCreator();

        assertFalse(scheduleService.canEditOrDelete(task, stranger.getId()));
        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.deleteTask(task.getId(), stranger.getId()));
    }

    @Test
    void adminCanManageAnyTaskRegardlessOfStatus() {
        SupportTask task = unassignedUrgentByCreator();
        scheduleService.claimTask(task.getId(), operator.getId());

        assertTrue(scheduleService.canEditOrDelete(task, admin.getId()));
        scheduleService.deleteTask(task.getId(), admin.getId());

        assertThrows(IllegalArgumentException.class, () -> scheduleService.getTask(task.getId()));
    }
}
