package com.karyakina.service;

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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Проверяет "Взять" (день 25): атомарный клейм неадресованной заявки и дневной лимит. */
@SpringBootTest
@Transactional
class ScheduleServiceClaimTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SupportTaskRepository taskRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private SettingsService settingsService;

    private User operator;
    private User plainUser;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        plainUser = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    private SupportTask unassignedUrgentTask() {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, nineAm, 15);
        task.setDepartment("Бухгалтерия");
        task.setPriority(4);
        scheduleService.addUrgentTask(task, null);
        return task;
    }

    @Test
    void claimingAssignsOperatorAndStatus() {
        SupportTask task = unassignedUrgentTask();

        scheduleService.claimTask(task.getId(), operator.getId());

        SupportTask reloaded = taskRepository.findById(task.getId()).orElseThrow();
        assertEquals(TaskStatus.ASSIGNED, reloaded.getStatus());
        assertEquals(operator.getId(), reloaded.getOperator().getId());
    }

    @Test
    void claimingAlreadyClaimedTaskFails() {
        SupportTask task = unassignedUrgentTask();
        scheduleService.claimTask(task.getId(), operator.getId());

        User secondOperator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.claimTask(task.getId(), secondOperator.getId()));
    }

    @Test
    void nonOperatorCannotClaim() {
        SupportTask task = unassignedUrgentTask();

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.claimTask(task.getId(), plainUser.getId()));
    }

    @Test
    void cannotClaimAlreadyAssignedTask() {
        SupportTask task = new SupportTask("Заявка", TaskType.URGENT, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        scheduleService.addUrgentTask(task, operator.getId());

        assertThrows(IllegalArgumentException.class, () -> scheduleService.claimTask(task.getId(), operator.getId()));
    }

    @Test
    void claimingBeyondDailyLimitFails() {
        settingsService.setOperatorDailyTaskLimit(1);
        SupportTask first = unassignedUrgentTask();
        SupportTask second = unassignedUrgentTask();

        scheduleService.claimTask(first.getId(), operator.getId());

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.claimTask(second.getId(), operator.getId()));
    }
}
