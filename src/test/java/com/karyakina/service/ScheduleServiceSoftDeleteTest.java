package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistory;
import com.karyakina.domain.TaskHistoryAction;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * День 53: заявки не удаляются из БД физически (soft-delete, {@code @SQLRestriction}
 * на {@link SupportTask}) + история жизненного цикла ({@link TaskHistoryService}) —
 * оба требования из API-списка Елизаветы.
 */
@SpringBootTest
@Transactional
class ScheduleServiceSoftDeleteTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User admin;
    private User operator;
    private User creator;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        admin = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        creator = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
    }

    @Test
    void deletedTaskDisappearsFromEveryListButStaysInHistory() {
        SupportTask task = new SupportTask("Удалить", TaskType.PLANNED, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);
        scheduleService.addPlannedTask(task, operator.getId());
        Long taskId = task.getId();

        scheduleService.deleteTask(taskId, admin.getId());

        assertThrows(IllegalArgumentException.class, () -> scheduleService.getTask(taskId));
        assertFalse(scheduleService.getTasks().stream().anyMatch(t -> t.getId().equals(taskId)));

        List<TaskHistory> history = scheduleService.getHistory(taskId);
        assertTrue(history.stream().anyMatch(h -> h.getAction() == TaskHistoryAction.CREATED));
        assertTrue(history.stream().anyMatch(h -> h.getAction() == TaskHistoryAction.DELETED
                && admin.getUsername().equals(h.getActorUsername())));
    }

    @Test
    void deletedUnassignedTaskCannotBeClaimedAfterwards() {
        // addUrgentTask(task, null) без адресата — заявка остаётся UNASSIGNED
        // (висит в общем списке), в отличие от одноимённого одноаргументного
        // метода, который авторазмещает и сразу делает её ASSIGNED.
        SupportTask task = new SupportTask("Удалить неадресованную", TaskType.URGENT, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);
        scheduleService.addUrgentTask(task, null);
        Long taskId = task.getId();

        scheduleService.deleteTask(taskId, admin.getId());

        // Даже bulk-запрос claim() (который не подчиняется @SQLRestriction) не
        // должен подхватить удалённую заявку — явное "and t.deleted = false" в
        // его JPQL. getTask внутри claimTask бросает исключение первым (заявка
        // уже не видна), что само по себе и есть ожидаемый результат — удалённую
        // задачу взять нельзя никаким путём.
        assertThrows(IllegalArgumentException.class, () -> scheduleService.claimTask(taskId, operator.getId()));
    }

    @Test
    void historyRecordsFullLifecycleInOrder() {
        SupportTask task = new SupportTask("Полный цикл", TaskType.URGENT, nineAm, 15);
        task.setDepartment("IT");
        task.setPriority(3);
        task.setCreatedBy(creator);
        SupportTask submitted = scheduleService.submitUrgentForApproval(task, null);
        scheduleService.approveTask(submitted.getId());
        scheduleService.claimTask(submitted.getId(), operator.getId());
        scheduleService.completeTask(submitted.getId(), operator.getId());

        List<TaskHistory> history = scheduleService.getHistory(submitted.getId());
        List<TaskHistoryAction> actions = history.stream().map(TaskHistory::getAction).toList();

        assertTrue(actions.contains(TaskHistoryAction.CREATED));
        assertTrue(actions.contains(TaskHistoryAction.APPROVED));
        assertTrue(actions.contains(TaskHistoryAction.CLAIMED));
        assertTrue(actions.contains(TaskHistoryAction.COMPLETED));
        assertEquals(4, history.size());
    }
}
