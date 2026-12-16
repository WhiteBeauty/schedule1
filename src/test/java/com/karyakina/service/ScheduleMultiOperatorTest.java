package com.karyakina.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.NotificationRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Проверяет поведение, которое появляется только когда операторов больше одного:
 * задачи разных операторов не толкают друг друга, даже если пересекаются по
 * времени — их ведут разные люди параллельно. Внутри ОДНОГО оператора старое
 * поведение (толкаем вперёд при конфликте) не изменилось — это уже покрыто
 * ScheduleServiceTest с единственным сидовым оператором.
 */
@SpringBootTest
@Transactional
class ScheduleMultiOperatorTest {
    @Autowired private ScheduleService scheduleService;

    @Autowired private UserRepository userRepository;

    @Autowired private SupportTaskRepository taskRepository;

    @Autowired private NotificationRepository notificationRepository;

    private LocalDateTime nineAm;
    private User operatorA, operatorB;

    @BeforeEach
    void setUp() {
        nineAm = LocalDateTime.now()
                     .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                     .withHour(9)
                     .withMinute(0)
                     .withSecond(0)
                     .withNano(0);

        operatorA = userRepository.save(new User("operator_" + UUID.randomUUID(), "irrelevant-hash"));
        operatorB = userRepository.save(new User("operator_" + UUID.randomUUID(), "irrelevant-hash"));
    }

    @Test
    void twoTasksAtExactlySameTimeGoToDifferentOperatorsWithoutPushing() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 15);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm, 15);

        taskA.setOperator(operatorA);
        taskA.setDepartment("Test fixture");taskB.setDepartment("Test fixture");
        taskB.setOperator(operatorB);
        taskA.setDepartment("Test fixture");taskB.setDepartment("Test fixture");
        scheduleService.addPlannedTask(taskA,taskA.getOperator().getId());
        scheduleService.addPlannedTask(taskB,taskB.getOperator().getId());

        assertEquals(nineAm, taskA.getStartTime());
        assertEquals(nineAm, taskB.getStartTime());
        assertNotEquals(taskA.getOperator().getId(), taskB.getOperator().getId());
    }

    @Test
    void thirdTaskUsesExplicitOperatorAndOnlyMovesHisTasks() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 15);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm, 15);
        taskA.setOperator(operatorA);
        taskA.setDepartment("Test fixture");taskB.setDepartment("Test fixture");
        taskB.setOperator(operatorB);
        taskA.setDepartment("Test fixture");taskB.setDepartment("Test fixture");
        scheduleService.addPlannedTask(taskA,taskA.getOperator().getId());
        scheduleService.addPlannedTask(taskB,taskB.getOperator().getId());

        // Назначение явное: задачи второго оператора не сдвигаются.
        SupportTask taskC = new SupportTask("C", TaskType.PLANNED, nineAm, 15);
        taskC.setDepartment("Test fixture");taskC.setOperator(operatorA);
        taskA.setDepartment("Test fixture");taskB.setDepartment("Test fixture");
        scheduleService.addPlannedTask(taskC,taskC.getOperator().getId());

        assertEquals(taskA.getOperator().getId(), taskC.getOperator().getId());
        assertEquals(nineAm, taskA.getStartTime());
        assertEquals(nineAm.plusMinutes(15), taskC.getStartTime());
    }
}
