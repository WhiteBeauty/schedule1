package com.karyakina.web;

import com.karyakina.domain.*;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import jakarta.persistence.EntityManager;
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

import java.time.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TaskReminderTest {
    @Autowired private TaskReminderService service;
    @Autowired private TaskReminderRepository reminders;
    @Autowired private SupportTaskRepository tasks;
    @Autowired private UserRepository users;
    @Autowired private NotificationService notifications;
    @Autowired private TaskCreationService creation;
    @Autowired private ScheduleService schedule;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private Clock clock;
    @Autowired private EntityManager entities;
    @Autowired private MockMvc mvc;

    @Test
    void eachUserCanHaveSeveralPrivateRemindersOnOneTask() {
        User author = user(User.Role.USER);
        SupportTask task = task(author);
        User reader = task.getOperator();
        service.create(task.getId(), author, future(10), "Первое личное");
        service.create(task.getId(), author, future(20), "Второе личное");
        service.create(task.getId(), reader, future(15), "Другое личное");
        assertEquals(2, service.forTask(task, author).size());
        assertEquals(1, service.forTask(task, reader).size());
        assertTrue(service.forTask(task, user(User.Role.ADMIN)).isEmpty());
        assertEquals("Первое личное", service.forTask(task, author).getFirst().getMessage());
    }

    @Test
    void validationRejectsPastEmptyOversizedAndClosedRequests() {
        User owner = user(User.Role.USER);
        SupportTask task = task(owner);
        assertThrows(IllegalArgumentException.class, () -> service.create(task.getId(), owner, future(-1), "Текст"));
        assertThrows(IllegalArgumentException.class, () -> service.create(task.getId(), owner, future(10), " "));
        assertThrows(IllegalArgumentException.class, () -> service.create(task.getId(), owner, future(10), "а".repeat(1001)));
        task.setStatus(TaskStatus.DONE);
        assertThrows(IllegalArgumentException.class, () -> service.create(task.getId(), owner, future(10), "Закрытая"));
    }

    @Test
    void cannotCreateOrCancelThroughForeignTaskOrReminderId() {
        User owner = user(User.Role.USER);
        User outsider = user(User.Role.USER);
        User operator = user(User.Role.OPERATOR);
        SupportTask task = task(owner);
        service.create(task.getId(), owner, future(10), "Личное");
        Long reminderId = service.forTask(task, owner).getFirst().getId();
        assertThrows(AccessDeniedException.class, () -> service.cancel(task.getId(), reminderId, outsider));
        task.setPriority(7);
        operator.setMaxPriority(1);
        assertThrows(AccessDeniedException.class, () -> service.create(task.getId(), operator, future(10), "Недоступная"));
        task.setStatus(TaskStatus.ASSIGNED);
        task.setOperator(operator);
        assertThrows(AccessDeniedException.class, () -> service.create(task.getId(), outsider, future(10), "Чужая"));
    }

    @Test
    void deliveryIsExactlyOnceAndSurvivesNewServiceInstance() {
        User owner = user(User.Role.USER);
        SupportTask task = task(owner);
        service.create(task.getId(), owner, future(10), "Напомнить один раз");
        TaskReminderService restarted = laterService();
        restarted.deliverDue();
        laterService().deliverDue();
        assertEquals(1, notifications.findForUser(owner.getId()).size());
        var notification = notifications.findForUser(owner.getId()).getFirst();
        assertEquals(NotificationType.TASK_REMINDER, notification.getType());
        assertTrue(notification.getMessage().contains("Напомнить один раз"));
        assertEquals(TaskReminder.State.SENT, reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(
                task.getId(), owner.getId()).getFirst().getState());
    }

    @Test
    void futureReminderIsNotSentAndUserCancellationIsIdempotent() {
        User owner = user(User.Role.USER);
        SupportTask task = task(owner);
        service.create(task.getId(), owner, future(10), "Не отправлять");
        service.deliverDue();
        assertTrue(notifications.findForUser(owner.getId()).isEmpty());
        Long id = service.forTask(task, owner).getFirst().getId();
        service.cancel(task.getId(), id, owner);
        service.cancel(task.getId(), id, owner);
        laterService().deliverDue();
        assertTrue(notifications.findForUser(owner.getId()).isEmpty());
        entities.flush();
        entities.clear();
        assertEquals(TaskReminder.State.CANCELLED, reminders.findById(id).orElseThrow().getState());
    }

    @Test
    void completingTaskCancelsPendingRemindersImmediately() {
        User owner = user(User.Role.USER);
        User operator = user(User.Role.OPERATOR);
        SupportTask task = task(owner);
        service.create(task.getId(), owner, future(10), "Уже не нужно");
        Long id = service.forTask(task, owner).getFirst().getId();
        operator = task.getOperator();
        schedule.completeTask(task.getId(), operator.getId());
        assertEquals(TaskReminder.State.CANCELLED, reminders.findById(id).orElseThrow().getState());
        laterService().deliverDue();
        assertTrue(notifications.findForUser(owner.getId()).stream().noneMatch(item -> item.getType() == NotificationType.TASK_REMINDER));
    }

    @Test
    void cancellationAndSoftDeletionCancelFutureReminders() {
        User owner = user(User.Role.USER);
        User operator = user(User.Role.OPERATOR);
        SupportTask cancelled = task(owner);
        service.create(cancelled.getId(), owner, future(10), "Отмена заявки");
        Long cancelledId = service.forTask(cancelled, owner).getFirst().getId();
        operator = cancelled.getOperator();
        schedule.cancelTask(cancelled.getId(), owner.getId());
        assertEquals(TaskReminder.State.CANCELLED, reminders.findById(cancelledId).orElseThrow().getState());
        SupportTask deleted = task(owner);
        service.create(deleted.getId(), owner, future(10), "Удаление заявки");
        Long deletedId = service.forTask(deleted, owner).getFirst().getId();
        schedule.deleteTask(deleted.getId(), user(User.Role.ADMIN).getId());
        assertEquals(TaskReminder.State.CANCELLED, reminders.findById(deletedId).orElseThrow().getState());
    }

    @Test
    void deliveryRechecksAccessAfterTaskWasAssignedToSomeoneElse() {
        User owner = user(User.Role.USER);
        User reader = user(User.Role.OPERATOR);
        User operator = user(User.Role.OPERATOR);
        SupportTask task = task(owner);
        task.setOperator(reader); task.setAddressedTo(reader);
        service.create(task.getId(), reader, future(10), "Бывший исполнитель");
        task.setOperator(operator); task.setAddressedTo(operator);
        laterService().deliverDue();
        entities.flush();
        entities.clear();
        assertEquals(TaskReminder.State.CANCELLED, reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(
                task.getId(), reader.getId()).getFirst().getState());
        assertTrue(notifications.findForUser(reader.getId()).isEmpty());
    }

    @Test
    void cleanupAlsoCatchesClosureOutsideScheduleServiceBeforeDueTime() {
        User owner = user(User.Role.USER);
        SupportTask task = task(owner);
        service.create(task.getId(), owner, future(100), "Не должно ждать срока");
        Long id = service.forTask(task, owner).getFirst().getId();
        task.setStatus(TaskStatus.DONE);
        tasks.flush();
        service.deliverDue();
        entities.flush();
        entities.clear();
        assertEquals(TaskReminder.State.CANCELLED, reminders.findById(id).orElseThrow().getState());
    }

    @Test
    void formPreservesReturnPathUsesAuthenticatedOwnerAndRequiresCsrf() throws Exception {
        User owner = user(User.Role.USER);
        User another = user(User.Role.USER);
        SupportTask task = task(owner);
        var session = session(owner);
        String card = "/schedule/" + task.getId() + "/edit";
        CsrfToken csrf = (CsrfToken) mvc.perform(get(card).session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Мои напоминания")))
                .andReturn().getRequest().getAttribute("_csrf");
        String endpoint = "/schedule/" + task.getId() + "/reminders";
        mvc.perform(post(endpoint).session(session).param("dueAt", future(10).toString()).param("message", "Без CSRF"))
                .andExpect(status().isForbidden());
        mvc.perform(post(endpoint).session(session).param(csrf.getParameterName(), csrf.getToken())
                        .param("dueAt", future(10).toString()).param("message", "Личное из формы")
                        .param("ownerId", another.getId().toString()).param("from", "/my-tasks?tab=due-soon&q=123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("importMessage", "Личное напоминание добавлено"));
        assertEquals(1, service.forTask(task, owner).size());
        assertThrows(AccessDeniedException.class, () -> service.forTask(task, another));
        mvc.perform(get(card).session(session(another))).andExpect(status().isForbidden());
        Long id = service.forTask(task, owner).getFirst().getId();
        var foreign = session(another);
        CsrfToken foreignCsrf = (CsrfToken) mvc.perform(get("/my-tasks").session(foreign))
                .andReturn().getRequest().getAttribute("_csrf");
        mvc.perform(post(endpoint + "/" + id + "/cancel").session(foreign)
                        .param(foreignCsrf.getParameterName(), foreignCsrf.getToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void twoConcurrentDeliveriesCreateOneNotification() throws Exception {
        Long[] ids = new TransactionTemplate(manager).execute(status -> {
            User owner = user(User.Role.USER);
            SupportTask task = task(owner);
            service.create(task.getId(), owner, future(1), "Конкурентная доставка");
            return new Long[]{owner.getId(), task.getId()};
        });
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<Void> deliver = () -> { start.await(); laterService().deliverDue(); return null; };
            var first = pool.submit(deliver);
            var second = pool.submit(deliver);
            start.countDown();
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
            assertEquals(1, notifications.findForUser(ids[0]).size());
        } finally {
            pool.shutdownNow();
        }
    }

    private TaskReminderService laterService() {
        Clock later = Clock.fixed(clock.instant().plus(Duration.ofHours(2)), clock.getZone());
        return new TaskReminderService(reminders, tasks, users, notifications, later, manager);
    }

    private LocalDateTime future(int minutes) { return LocalDateTime.now(clock).plusMinutes(minutes).withNano(0); }

    private User user(User.Role role) {
        User user = new User("reminder_" + UUID.randomUUID(), "unused", role);
        user.setDailyTaskLimit(0);
        return users.save(user);
    }

    private SupportTask task(User author) {
        TaskRequest request = new TaskRequest();
        request.setTitle("Заявка для личного напоминания");
        request.setDepartment("123");
        request.setDurationMinutes(30);
        request.setAddressedToId(user(User.Role.OPERATOR).getId());
        return creation.create(request, TaskType.URGENT, author);
    }

    private MockHttpSession session(User user) {
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(
                new UsernamePasswordAuthenticationToken(user.getUsername(), "",
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return session;
    }
}
