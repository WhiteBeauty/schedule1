package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.NotificationRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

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

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SupportTaskRepository taskRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);

        // Очищаем в рамках транзакции теста (откатится после) — иначе задачи
        // и операторы, реально существующие в БД (сидер, чужие живые аккаунты
        // из ручного тестирования), искажают расчёт "наименее загруженного"
        // для этого теста: он должен видеть ровно двух операторов, которых
        // сам же завёл. Уведомления (день 29) тоже чистим первыми — иначе их
        // FK на app_user блокирует userRepository.deleteAll().
        notificationRepository.deleteAll();
        taskRepository.deleteAll();
        userRepository.deleteAll();
        userRepository.save(new User("operator_" + UUID.randomUUID(), "irrelevant-hash"));
        userRepository.save(new User("operator_" + UUID.randomUUID(), "irrelevant-hash"));
    }

    @Test
    void twoTasksAtExactlySameTimeGoToDifferentOperatorsWithoutPushing() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 15);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm, 15);

        scheduleService.addPlannedTask(taskA);
        scheduleService.addPlannedTask(taskB);

        assertEquals(nineAm, taskA.getStartTime());
        assertEquals(nineAm, taskB.getStartTime());
        assertNotEquals(taskA.getOperator().getId(), taskB.getOperator().getId());
    }

    @Test
    void thirdOverlappingTaskGoesToLeastLoadedOperator() {
        SupportTask taskA = new SupportTask("A", TaskType.PLANNED, nineAm, 15);
        SupportTask taskB = new SupportTask("B", TaskType.PLANNED, nineAm, 15);
        scheduleService.addPlannedTask(taskA);
        scheduleService.addPlannedTask(taskB);

        // третья задача на то же время: оба оператора уже заняты этим часом,
        // но по общей нагрузке (1 задача у каждого) они равны — алгоритм должен
        // выбрать оператора с меньшим id при равенстве и толкнуть его задачу вперёд
        SupportTask taskC = new SupportTask("C", TaskType.PLANNED, nineAm, 15);
        scheduleService.addPlannedTask(taskC);

        assertEquals(taskA.getOperator().getId(), taskC.getOperator().getId());
        assertEquals(nineAm, taskA.getStartTime());
        assertEquals(nineAm.plusMinutes(15), taskC.getStartTime());
    }
}
