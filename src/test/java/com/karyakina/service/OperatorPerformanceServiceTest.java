package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorPerformance;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * День 46: коэффициент оператора считается по СРЕДНЕМУ весу (приоритету)
 * завершённых задач, а не по их количеству — именно это защищает от накрутки
 * "наберу много простых задач".
 */
@SpringBootTest
@Transactional
class OperatorPerformanceServiceTest {

    @Autowired
    private OperatorPerformanceService performanceService;

    @Autowired
    private SupportTaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final LocalDateTime baseTime = LocalDateTime.of(2026, 11, 2, 9, 0);

    private User newOperator(String prefix) {
        return userRepository.save(new User(prefix + "_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
    }

    @Test
    void manyLowPriorityTasksDoNotBeatFewHighPriorityTasks() {
        User cheater = newOperator("cheater");
        for (int i = 0; i < 10; i++) {
            saveCompleted(cheater, TaskType.PLANNED, 0, null, baseTime.plusMinutes(i));
        }

        User honest = newOperator("honest");
        saveCompleted(honest, TaskType.PLANNED, 7, null, baseTime);
        saveCompleted(honest, TaskType.PLANNED, 7, null, baseTime.plusMinutes(1));

        OperatorPerformance cheaterStat = performanceService.computeFor(cheater.getId());
        OperatorPerformance honestStat = performanceService.computeFor(honest.getId());

        assertEquals(10, cheaterStat.completedCount());
        assertEquals(2, honestStat.completedCount());
        assertTrue(honestStat.coefficient() > cheaterStat.coefficient(),
                "Два завершённых приоритета 7 должны давать коэффициент выше, чем десять приоритета 0");
    }

    @Test
    void avgPriorityIsWeightedByPriorityPlusOne() {
        User operator = newOperator("avgtest");
        saveCompleted(operator, TaskType.PLANNED, 0, null, baseTime);
        saveCompleted(operator, TaskType.PLANNED, 7, null, baseTime.plusMinutes(1));

        OperatorPerformance stat = performanceService.computeFor(operator.getId());

        // (0+1 + 7+1) / 2 = 4.5
        assertEquals(4.5, stat.avgPriority(), 0.001);
    }

    /**
     * День 48: "просроченность" теперь считается по отклонению факт.завершения
     * от теоретического плана (настраиваемый порог, по умолчанию 4 часа), а не
     * по старому 15-минутному SLA реакции срочных — и это применимо к ЛЮБОМУ
     * типу задачи, не только к срочным.
     */
    @Test
    void completionOverdueReducesCoefficient() {
        User late = newOperator("late");
        saveCompletedWithDelay(late, 5, baseTime, 300);
        User onTime = newOperator("onTime");
        saveCompletedWithDelay(onTime, 5, baseTime, 5);

        OperatorPerformance lateStat = performanceService.computeFor(late.getId());
        OperatorPerformance onTimeStat = performanceService.computeFor(onTime.getId());

        assertEquals(lateStat.avgPriority(), onTimeStat.avgPriority(), 0.001);
        assertTrue(lateStat.coefficient() < onTimeStat.coefficient(),
                "Завершение сильно позже плана должно снижать коэффициент при равном среднем приоритете");
    }

    @Test
    void avgComplexityIgnoresUnratedTasksAndIsNullWhenNoneRated() {
        User operator = newOperator("complexitytest");
        saveCompleted(operator, TaskType.PLANNED, 3, 6, baseTime);
        saveCompleted(operator, TaskType.PLANNED, 3, null, baseTime.plusMinutes(1));

        OperatorPerformance stat = performanceService.computeFor(operator.getId());
        assertEquals(6.0, stat.avgComplexity(), 0.001);

        User unrated = newOperator("unrated");
        saveCompleted(unrated, TaskType.PLANNED, 3, null, baseTime);
        assertNull(performanceService.computeFor(unrated.getId()).avgComplexity());
    }

    @Test
    void operatorWithNoCompletedTasksHasZeroCoefficient() {
        User fresh = newOperator("fresh");

        OperatorPerformance stat = performanceService.computeFor(fresh.getId());

        assertEquals(0, stat.completedCount());
        assertEquals(0.0, stat.coefficient(), 0.001);
    }

    @Test
    void computeAllSortsByCoefficientDescending() {
        User top = newOperator("top");
        saveCompleted(top, TaskType.PLANNED, 7, null, baseTime);
        User bottom = newOperator("bottom");
        saveCompleted(bottom, TaskType.PLANNED, 0, null, baseTime);

        List<OperatorPerformance> all = performanceService.computeAll();
        int topIndex = indexOfUsername(all, top.getUsername());
        int bottomIndex = indexOfUsername(all, bottom.getUsername());

        assertTrue(topIndex < bottomIndex, "Оператор с более высоким коэффициентом должен идти раньше в списке");
    }

    @Test
    void completedTasksForReturnsOnlyThatOperatorsDoneTasks() {
        User operator = newOperator("detailtest");
        User other = newOperator("otherop");
        saveCompleted(operator, TaskType.PLANNED, 2, null, baseTime);
        saveCompleted(other, TaskType.PLANNED, 2, null, baseTime);
        SupportTask notDone = new SupportTask("В работе", TaskType.PLANNED, baseTime, 10);
        notDone.setOperator(operator);
        notDone.setStatus(TaskStatus.ASSIGNED);
        taskRepository.save(notDone);

        List<SupportTask> tasks = performanceService.completedTasksFor(operator.getId());

        assertEquals(1, tasks.size());
        assertEquals(TaskStatus.DONE, tasks.get(0).getStatus());
    }

    private int indexOfUsername(List<OperatorPerformance> all, String username) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).username().equals(username)) {
                return i;
            }
        }
        throw new IllegalStateException("Не найден оператор " + username);
    }

    private void saveCompleted(User operator, TaskType type, int priority, Integer complexity, LocalDateTime startTime) {
        SupportTask task = new SupportTask("Задача", type, startTime, 10);
        task.setOperator(operator);
        task.setPriority(priority);
        task.setComplexity(complexity);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(startTime.plusMinutes(10));
        taskRepository.save(task);
    }

    /** durationMinutes фиксирован на 10 — completedAt задаётся через delayMinutes после теоретического конца (startTime+10). */
    private void saveCompletedWithDelay(User operator, int priority, LocalDateTime startTime, int delayMinutes) {
        SupportTask task = new SupportTask("Задача", TaskType.URGENT, startTime, 10);
        task.setOperator(operator);
        task.setPriority(priority);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(startTime.plusMinutes(10 + delayMinutes));
        taskRepository.save(task);
    }
}
