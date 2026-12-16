package com.karyakina.web;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TaskDuplicateTest {
    @Autowired private TaskDuplicateService duplicates;
    @Autowired private SupportTaskRepository tasks;
    @Autowired private UserRepository users;
    @Autowired private ScheduleService schedule;
    @Autowired private TaskReminderService reminders;
    @Autowired private TaskReminderRepository reminderRows;
    @Autowired private PerformanceEvidenceService evidence;
    @Autowired private PerformanceScoreService scores;
    @Autowired private TaskWorkPeriodRepository periods;
    @Autowired private NotificationService notifications;
    @Autowired private MockMvc mvc;
    @Autowired private Clock clock;
    @Autowired private PlatformTransactionManager transactions;

    @Test
    void confirmedDuplicateLeavesPoolButAuthorsAndHistoryRemain() {
        User admin = user(User.Role.ADMIN), author = user(User.Role.USER), chief = user(User.Role.USER);
        SupportTask main = task(author), copy = task(chief);
        copy.setStatus(TaskStatus.ASSIGNED);
        copy.setOperator(user(User.Role.OPERATOR));
        reminders.create(copy.getId(), chief, now().plusHours(2), "Не отправлять после связи");
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Один компьютер в отделе 123");
        assertEquals(TaskStatus.DUPLICATE, copy.getStatus());
        assertEquals(main.getId(), copy.getDuplicateOfId());
        assertEquals(chief.getId(), copy.getCreatedBy().getId());
        assertFalse(schedule.getUnassignedTasks(admin).contains(copy));
        assertEquals(TaskReminder.State.CANCELLED,
            reminderRows.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(copy.getId(), chief.getId())
                .getFirst()
                .getState());
        assertEquals(
            TaskHistoryAction.DUPLICATE_LINKED, schedule.getHistory(copy.getId()).getFirst().getAction());
        assertTrue(notifications.findForUser(author.getId())
                       .stream()
                       .anyMatch(n -> n.getType() == NotificationType.TASK_LINKED));
        assertTrue(notifications.findForUser(chief.getId())
                       .stream()
                       .anyMatch(n -> n.getType() == NotificationType.TASK_LINKED));
        assertFalse(schedule.canEditOrDelete(copy, admin.getId()));
    }

    @Test
    void duplicateAuthorSeesCurrentMainStatusWithoutAccessToItsFullDescription() throws Exception {
        User admin = user(User.Role.ADMIN), author = user(User.Role.USER), chief = user(User.Role.USER);
        SupportTask main = task(author), copy = task(chief);
        main.setDescription("PRIVATE_MAIN_DESCRIPTION");
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Одна неисправность");
        MockHttpSession session = session(chief);
        mvc.perform(get("/schedule/" + copy.getId() + "/edit").session(session))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Основная заявка №" + main.getNumber())))
            .andExpect(
                content().string(org.hamcrest.Matchers.not(containsString("PRIVATE_MAIN_DESCRIPTION"))));
        main.setStatus(TaskStatus.ASSIGNED);
        assertEquals(TaskStatus.ASSIGNED, duplicates.mainStatus(copy).status());
        main.setStatus(TaskStatus.DONE);
        main.setCompletedAt(now());
        assertEquals(now(), duplicates.mainStatus(copy).completedAt());
        mvc.perform(get("/my-tasks?tab=duplicates").session(session))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Статус основной заявки доступен")));
        mvc.perform(get("/schedule/" + main.getId() + "/edit").session(session))
            .andExpect(status().isForbidden());
    }

    @Test
    void assignedDuplicateReleasesOperatorAndIsExcludedFromPerformance() {
        User admin = user(User.Role.ADMIN), operator = user(User.Role.OPERATOR);
        SupportTask main = task(admin), copy = task(admin);
        evidence.setShift(operator.getId(), LocalDate.now(clock), OperatorShift.Status.PRESENT, LocalTime.MIN,
            LocalTime.of(23, 59));
        copy.setStatus(TaskStatus.ASSIGNED);
        copy.setOperator(operator);
        copy.setClaimedAt(now().minusHours(2));
        copy.setCompletionDueAt(now().minusHours(1));
        evidence.onAssigned(copy, now().minusHours(2));
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Подтверждён дубль");
        assertNull(copy.getOperator());
        assertNotNull(periods.findAllByOperatorId(operator.getId()).getFirst().getEndedAt());
        assertEquals(0, scores.compute(operator.getId(), List.of()).deadlineCount());
        assertThrows(
            IllegalArgumentException.class, () -> schedule.claimTask(copy.getId(), operator.getId()));
        assertThrows(
            IllegalArgumentException.class, () -> schedule.completeTask(copy.getId(), operator.getId()));
    }

    @Test
    void sameDepartmentIsRequiredButTitleAloneDoesNotLinkAnything() {
        User admin = user(User.Role.ADMIN);
        SupportTask main = task(admin), copy = task(admin), other = task(admin);
        other.setDepartment("999");
        tasks.flush();
        assertTrue(duplicates.candidates(copy).contains(main));
        assertFalse(duplicates.candidates(copy).contains(other));
        assertNull(copy.getDuplicateOfId());
        assertThrows(IllegalArgumentException.class,
            () -> duplicates.link(copy.getId(), other.getId(), admin.getId(), "Название совпадает"));
        main.setDepartment("Отдел 123");
        copy.setDepartment(" отдел 123 ");
        tasks.flush();
        assertTrue(duplicates.candidates(copy).contains(main));
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Отдел совпадает");
        assertEquals(main.getId(), copy.getDuplicateOfId());
    }

    @Test
    void selfLinksChainsAndLinkingAMainWithChildrenAreRejected() {
        User admin = user(User.Role.ADMIN);
        SupportTask main = task(admin), copy = task(admin), third = task(admin);
        assertThrows(IllegalArgumentException.class,
            () -> duplicates.link(main.getId(), main.getId(), admin.getId(), "Сам на себя"));
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Одна проблема");
        assertThrows(IllegalArgumentException.class,
            () -> duplicates.link(main.getId(), third.getId(), admin.getId(), "Создать цепочку"));
        assertThrows(IllegalArgumentException.class,
            () -> duplicates.link(third.getId(), copy.getId(), admin.getId(), "Ссылка на дубль"));
        assertThrows(IllegalArgumentException.class,
            () -> duplicates.link(copy.getId(), third.getId(), admin.getId(), "Повторная связь"));
        assertThrows(IllegalArgumentException.class, () -> schedule.deleteTask(main.getId(), admin.getId()));
    }

    @Test
    void terminalCopiesAndCancelledMainCannotBeLinked() {
        User admin = user(User.Role.ADMIN);
        SupportTask main = task(admin), copy = task(admin);
        copy.setStatus(TaskStatus.DONE);
        assertThrows(IllegalArgumentException.class,
            () -> duplicates.link(copy.getId(), main.getId(), admin.getId(), "Завершённая копия"));
        copy.setStatus(TaskStatus.UNASSIGNED);
        main.setStatus(TaskStatus.CANCELLED);
        assertThrows(IllegalArgumentException.class,
            () -> duplicates.link(copy.getId(), main.getId(), admin.getId(), "Отменена"));
        main.setStatus(TaskStatus.DONE);
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Проблема уже устранена");
        assertEquals(TaskStatus.DONE, duplicates.mainStatus(copy).status());
    }

    @Test
    void onlyAdminCanConfirmAndFormRequiresCsrfAndReason() throws Exception {
        User admin = user(User.Role.ADMIN), author = user(User.Role.USER),
             operator = user(User.Role.OPERATOR);
        SupportTask main = task(author), copy = task(author);
        assertThrows(AccessDeniedException.class,
            () -> duplicates.link(copy.getId(), main.getId(), operator.getId(), "Нельзя"));
        MockHttpSession adminSession = session(admin);
        mvc.perform(post("/admin/tasks/" + copy.getId() + "/duplicate")
                        .session(adminSession)
                        .param("mainId", main.getId().toString())
                        .param("reason", "Одна проблема"))
            .andExpect(status().isForbidden());
        CsrfToken csrf = csrf(adminSession, copy);
        mvc.perform(post("/admin/tasks/" + copy.getId() + "/duplicate")
                        .session(adminSession)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("mainId", main.getId().toString())
                        .param("reason", " "))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attributeExists("importError"));
        assertNull(copy.getDuplicateOfId());
        mvc.perform(post("/admin/tasks/" + copy.getId() + "/duplicate")
                        .session(adminSession)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("mainId", main.getId().toString())
                        .param("reason", "Одна проблема")
                        .param("confirmMain", "true")
                        .param("from", "https://example.com"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/schedule/" + copy.getId() + "/edit?from=%2Fschedule"));
    }

    @Test
    void recurringDuplicateWaitsForTheMainProblemToBeResolved() {
        User admin = user(User.Role.ADMIN);
        SupportTask main = task(admin), copy = task(admin);
        copy.setRecurringOccurrence(99883L, now());
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Одна проблема");
        assertTrue(tasks.findActiveRecurringDefinitionIds(List.of(TaskStatus.UNASSIGNED, TaskStatus.ASSIGNED))
                       .contains(99883L));
        main.setStatus(TaskStatus.DONE);
        tasks.flush();
        assertFalse(
            tasks.findActiveRecurringDefinitionIds(List.of(TaskStatus.UNASSIGNED, TaskStatus.ASSIGNED))
                .contains(99883L));
    }

    @Test
    void mainCompletionNotifiesDuplicateAuthor() {
        User admin = user(User.Role.ADMIN), author = user(User.Role.USER),
             operator = user(User.Role.OPERATOR);
        SupportTask main = task(admin), copy = task(author);
        main.setStatus(TaskStatus.ASSIGNED);
        main.setOperator(operator);
        main.setClaimedAt(now());
        duplicates.link(copy.getId(), main.getId(), admin.getId(), "Компьютер один");
        schedule.completeTask(main.getId(), operator.getId());
        assertEquals(TaskStatus.DONE, duplicates.mainStatus(copy).status());
        assertTrue(notifications.findForUser(author.getId())
                       .stream()
                       .anyMatch(n -> n.getType() == NotificationType.TASK_COMPLETED));
        assertEquals(TaskStatus.DUPLICATE, copy.getStatus());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void oppositeConcurrentLinksDoNotCreateCycle() throws Exception {
        long[] ids = new TransactionTemplate(transactions).execute(status -> {
            User admin = user(User.Role.ADMIN);
            SupportTask a = task(admin), b = task(admin);
            return new long[] {a.getId(), b.getId(), admin.getId()};
        });
        var pool = Executors.newFixedThreadPool(2);
        var go = new CountDownLatch(1);
        try {
            Callable<Boolean> forward = () -> {
                go.await();
                return tryLink(ids[0], ids[1], ids[2]);
            };
            Callable<Boolean> reverse = () -> {
                go.await();
                return tryLink(ids[1], ids[0], ids[2]);
            };
            var a = pool.submit(forward);
            var b = pool.submit(reverse);
            go.countDown();
            assertNotEquals(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean tryLink(long a, long b, long admin) {
        try {
            duplicates.link(a, b, admin, "Конкурентная проверка");
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
    private LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }
    private User user(User.Role role) {
        return users.save(new User("duplicate_" + UUID.randomUUID(), "unused", role));
    }
    private SupportTask task(User owner) {
        SupportTask task = new SupportTask("Сломался компьютер", TaskType.URGENT, now(), 30);
        task.assignNumber(tasks.nextPublicNumber());
        task.setCreatedBy(owner);
        task.setDepartment("123");
        task.setSubmittedAt(now());
        return tasks.save(task);
    }
    private MockHttpSession session(User user) {
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT",
            new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
                user.getUsername(), "", List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return session;
    }
    private CsrfToken csrf(MockHttpSession session, SupportTask task) throws Exception {
        return (CsrfToken) mvc.perform(get("/schedule/" + task.getId() + "/edit").session(session))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getAttribute("_csrf");
    }
}
