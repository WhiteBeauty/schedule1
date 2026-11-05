package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * День 49: плановую задачу можно поставить задним числом (startTime в
 * прошлом), но только с обязательным комментарием-причиной — её прямая
 * просьба "только с ним".
 */
@SpringBootTest
@Transactional
class ScheduleServiceBackdatingTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /** "Сейчас" зафиксировано на понедельник 10:00 — pastNineAm (9:00) заведомо в прошлом, futureNextWeek — заведомо в будущем. */
    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedTestClock() {
            LocalDateTime mondayTenAm = LocalDateTime.now()
                    .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                    .withHour(10).withMinute(0).withSecond(0).withNano(0);
            return Clock.fixed(mondayTenAm.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
        }
    }

    private LocalDateTime pastNineAm;
    private LocalDateTime futureNextWeek;
    private Long operatorId;
    private Long adminId;

    @BeforeEach
    void setUp() {
        pastNineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
        futureNextWeek = pastNineAm.plusWeeks(1);
        operatorId = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR)).getId();
        // updateTask требует canEditOrDelete — задачи ниже адресованы оператору
        // (ASSIGNED, createdBy не задан), править их может только админ.
        adminId = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN)).getId();
    }

    private SupportTask plannedTask(LocalDateTime startTime, String backdateComment) {
        SupportTask task = new SupportTask("Задним числом", TaskType.PLANNED, startTime, 15);
        task.setDepartment("IT");
        task.setPriority(0);
        task.setBackdateComment(backdateComment);
        return task;
    }

    private SupportTask urgentTask(LocalDateTime startTime, String backdateComment) {
        SupportTask task = new SupportTask("Срочная задним числом", TaskType.URGENT, startTime, 15);
        task.setDepartment("IT");
        task.setPriority(5);
        task.setBackdateComment(backdateComment);
        return task;
    }

    @Test
    void creatingPlannedTaskInThePastWithoutCommentIsRejected() {
        SupportTask task = plannedTask(pastNineAm, null);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(task, operatorId));
    }

    @Test
    void creatingPlannedTaskInThePastWithBlankCommentIsRejected() {
        SupportTask task = plannedTask(pastNineAm, "   ");

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(task, operatorId));
    }

    @Test
    void creatingPlannedTaskInThePastWithCommentSucceeds() {
        SupportTask task = plannedTask(pastNineAm, "Забыли внести работу прошлой недели");

        scheduleService.addPlannedTask(task, operatorId);

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals("Забыли внести работу прошлой недели", reloaded.getBackdateComment());
    }

    @Test
    void creatingPlannedTaskInTheFutureNeedsNoComment() {
        SupportTask task = plannedTask(futureNextWeek, null);

        scheduleService.addPlannedTask(task, operatorId);

        assertEquals(futureNextWeek, scheduleService.getTask(task.getId()).getStartTime());
    }

    @Test
    void movingTaskDateIntoThePastWithoutCommentIsRejected() {
        SupportTask task = plannedTask(futureNextWeek, null);
        scheduleService.addPlannedTask(task, operatorId);

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.updateTask(task.getId(), task.getTitle(), task.getDurationMinutes(),
                        pastNineAm, task.getDepartment(), task.getPriority(), null, null, adminId));
    }

    @Test
    void movingTaskDateIntoThePastWithCommentSucceeds() {
        SupportTask task = plannedTask(futureNextWeek, null);
        scheduleService.addPlannedTask(task, operatorId);

        scheduleService.updateTask(task.getId(), task.getTitle(), task.getDurationMinutes(),
                pastNineAm, task.getDepartment(), task.getPriority(), null, "Проводим задним числом", adminId);

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(pastNineAm, reloaded.getStartTime());
        assertEquals("Проводим задним числом", reloaded.getBackdateComment());
    }

    /**
     * Ключевой кейс: задача уже стоит в прошлом (создана там же), правим
     * ДРУГОЕ поле (название), дату не трогаем (newStartTime=null) — повторно
     * оправдываться не нужно, это не НОВОЕ действие "поставить задним числом".
     */
    @Test
    void editingOtherFieldsWithoutTouchingAnAlreadyPastDateNeedsNoComment() {
        SupportTask task = plannedTask(pastNineAm, "Исходная причина");
        scheduleService.addPlannedTask(task, operatorId);

        scheduleService.updateTask(task.getId(), "Новое название", task.getDurationMinutes(),
                null, task.getDepartment(), task.getPriority(), null, null, adminId);

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals("Новое название", reloaded.getTitle());
        assertEquals(pastNineAm, reloaded.getStartTime());
    }

    /**
     * День 56: админ теперь может адресовать срочную заявку задним числом —
     * ровно тем же механизмом, что и плановую (общий {@code validateBackdating}
     * срабатывает и для URGENT, раз дата явно задана и в прошлом). Единственное,
     * чего не хватало — поля в веб-форме (день 51 ошибочно решила, что мешает
     * код; на деле мешала только форма).
     */
    @Test
    void addressedUrgentTaskInThePastWithoutCommentIsRejected() {
        SupportTask task = urgentTask(pastNineAm, null);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addUrgentTask(task, operatorId));
    }

    @Test
    void addressedUrgentTaskInThePastWithCommentSucceeds() {
        SupportTask task = urgentTask(pastNineAm, "Заявка поступила по телефону вчера, забыли внести");

        scheduleService.addUrgentTask(task, operatorId);

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(pastNineAm, reloaded.getStartTime());
        assertEquals("Заявка поступила по телефону вчера, забыли внести", reloaded.getBackdateComment());
    }

    @Test
    void unaddressedUrgentTaskInThePastWithoutCommentIsRejected() {
        SupportTask task = urgentTask(pastNineAm, null);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addUrgentTask(task, null));
    }

    @Test
    void urgentTaskWithNullStartTimeDefaultsToNowAndNeedsNoComment() {
        SupportTask task = urgentTask(null, null);

        scheduleService.addUrgentTask(task, operatorId);

        SupportTask reloaded = scheduleService.getTask(task.getId());
        assertEquals(LocalDateTime.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(10).withMinute(0).withSecond(0).withNano(0), reloaded.getStartTime());
    }
}
