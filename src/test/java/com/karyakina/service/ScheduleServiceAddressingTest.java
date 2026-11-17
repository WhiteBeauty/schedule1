package com.karyakina.service;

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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Проверяет адресацию задач (день 24): плановая обязательно адресуется
 * оператору, срочная — опционально (без адресата уходит в UNASSIGNED).
 */
@SpringBootTest
@Transactional
class ScheduleServiceAddressingTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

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

    private SupportTask newTask(TaskType type) {
        SupportTask task = new SupportTask("Заявка", type, nineAm, 15);
        task.setDepartment("Бухгалтерия");
        task.setPriority(3);
        return task;
    }

    @Test
    void plannedTaskAddressedToOperatorBecomesAssigned() {
        SupportTask task = newTask(TaskType.PLANNED);

        scheduleService.addPlannedTask(task, operator.getId());

        assertEquals(TaskStatus.ASSIGNED, task.getStatus());
        assertEquals(operator.getId(), task.getOperator().getId());
        assertEquals(operator.getId(), task.getAddressedTo().getId());
    }

    @Test
    void plannedTaskWithoutAddresseeIsRejected() {
        SupportTask task = newTask(TaskType.PLANNED);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(task, null));
    }

    @Test
    void plannedTaskCannotBeAddressedToNonOperator() {
        SupportTask task = newTask(TaskType.PLANNED);

        assertThrows(IllegalArgumentException.class,
                () -> scheduleService.addPlannedTask(task, plainUser.getId()));
    }

    @Test
    void plannedTaskWithoutDepartmentIsRejected() {
        SupportTask task = new SupportTask("Заявка", TaskType.PLANNED, nineAm, 15);
        task.setPriority(3);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(task, operator.getId()));
    }

    @Test
    void plannedTaskWithPriorityOutOfRangeIsRejected() {
        SupportTask task = newTask(TaskType.PLANNED);
        task.setPriority(8);

        assertThrows(IllegalArgumentException.class, () -> scheduleService.addPlannedTask(task, operator.getId()));
    }

    @Test
    void urgentTaskAddressedToOperatorBecomesAssigned() {
        SupportTask task = newTask(TaskType.URGENT);

        scheduleService.addUrgentTask(task, operator.getId());

        assertEquals(TaskStatus.ASSIGNED, task.getStatus());
        assertEquals(operator.getId(), task.getOperator().getId());
    }

    @Test
    void urgentTaskWithoutAddresseeIsUnassigned() {
        SupportTask task = newTask(TaskType.URGENT);

        scheduleService.addUrgentTask(task, null);

        assertEquals(TaskStatus.UNASSIGNED, task.getStatus());
        assertNull(task.getOperator());
    }

    @Test
    void plannedTaskCanStartOnWeekend() {
        SupportTask task = newTask(TaskType.PLANNED);
        task.setStartTime(saturday());

        scheduleService.addPlannedTask(task, operator.getId());
        assertEquals(saturday(), task.getStartTime());
    }

    @Test
    void addressedUrgentTaskCanStartOnWeekend() {
        SupportTask task = newTask(TaskType.URGENT);
        task.setStartTime(saturday());

        scheduleService.addUrgentTask(task, operator.getId());
        assertEquals(saturday(), task.getStartTime());
    }

    @Test
    void unaddressedUrgentTaskCanStartOnWeekend() {
        SupportTask task = newTask(TaskType.URGENT);
        task.setStartTime(saturday());

        scheduleService.addUrgentTask(task, null);
        assertEquals(saturday(), task.getStartTime());
    }

    private LocalDateTime saturday() {
        return nineAm.minusDays(2);
    }
}
