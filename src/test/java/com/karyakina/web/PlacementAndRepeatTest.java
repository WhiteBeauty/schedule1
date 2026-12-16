package com.karyakina.web;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.karyakina.domain.*;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Отдельные реальные транзакции: ошибка размещения не должна откатывать очередь. */
@SpringBootTest
@AutoConfigureMockMvc
class PlacementAndRepeatTest {
    @Autowired SupportTaskRepository tasks;
    @Autowired UserRepository users;
    @Autowired ImportedTaskDraftRepository drafts;
    @Autowired RecurringTaskDefinitionRepository definitions;
    @Autowired TaskReminderRepository reminders;
    @Autowired TaskCreationService creation;
    @Autowired PlacementQueueService queue;
    @Autowired ScheduleService schedule;
    @Autowired ScheduleImportService imports;
    @Autowired RecurringPlacementService recurring;
    @Autowired TaskReminderService reminderService;
    @Autowired NotificationService notifications;
    @Autowired NotificationPreferencesService preferences;
    @Autowired NotificationPreferencesRepository preferenceRows;
    @Autowired PlatformTransactionManager manager;
    @Autowired Clock clock;
    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;

    record Fixture(User author, User operator, Long task) {}
    private Fixture fixture(boolean blocked) {
        return tx(() -> {
            User author = user(User.Role.USER), operator = user(User.Role.OPERATOR);
            operator.setWorkWithoutConfirmedShift(!blocked);
            var request = new TaskRequest();
            request.setTitle("queue_" + UUID.randomUUID());
            request.setDepartment("123");
            request.setAddressedToId(operator.getId());
            SupportTask task = creation.create(request, TaskType.PLANNED, author);
            return new Fixture(author, operator, task.getId());
        });
    }

    @Test
    void unavailableOperatorKeepsTheSameTaskInSeparateQueueAndRetryDoesNotDuplicate() {
        Fixture f = fixture(true);
        assertEquals(TaskStatus.PLACEMENT_PENDING, tasks.findById(f.task()).orElseThrow().getStatus());
        assertEquals(1, queue.tasksFor(f.author()).size());
        assertTrue(queue.tasksFor(f.operator()).stream().anyMatch(t -> t.getId().equals(f.task())));
        assertTrue(schedule.getUnassignedTasks().stream().noneMatch(t -> t.getId().equals(f.task())));
        assertThrows(IllegalArgumentException.class, () -> queue.retryTask(f.task(), f.author()));
        tx(() -> {
            users.findById(f.operator().getId()).orElseThrow().setWorkWithoutConfirmedShift(true);
            return null;
        });
        queue.retryTask(f.task(), f.author());
        queue.retryTask(f.task(), f.author());
        SupportTask saved = tasks.findById(f.task()).orElseThrow();
        assertEquals(TaskStatus.ASSIGNED, saved.getStatus());
        assertEquals(f.operator().getId(), saved.getOperator().getId());
        assertNull(saved.getPlacementFailure());
        assertTrue(queue.tasksFor(f.author()).isEmpty());
    }

    @Test
    void queueHasOwnerChecksCsrfAndPreservesReturnLocation() throws Exception {
        Fixture f = fixture(true);
        User stranger = tx(() -> user(User.Role.USER));
        assertTrue(queue.tasksFor(stranger).isEmpty());
        mvc.perform(get("/api/tasks")
                        .header("Authorization", "Bearer " + jwt.generateToken(stranger.getUsername())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.id == " + f.task() + ")]").isEmpty());
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> queue.retryTask(f.task(), stranger));
        var session = session(tx(() -> user(User.Role.ADMIN)));
        mvc.perform(get("/placement-queue").session(session(f.author()))).andExpect(status().isForbidden());
        var result = mvc.perform(get("/placement-queue").session(session))
                         .andExpect(status().isOk())
                         .andExpect(content().string(containsString("На сегодня не подтверждена смена")))
                         .andReturn();
        mvc.perform(post("/placement-queue/task/" + f.task() + "/retry").session(session))
            .andExpect(status().isForbidden());
        CsrfToken csrf = (CsrfToken) result.getRequest().getAttribute("_csrf");
        mvc.perform(post("/placement-queue/task/" + f.task() + "/retry")
                        .session(session)
                        .param(csrf.getParameterName(), csrf.getToken()))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attributeExists("queueError"));
        mvc.perform(get("/schedule/" + f.task() + "/edit?from=/placement-queue").session(session))
            .andExpect(status().isOk())
            .andExpect(model().attribute("returnUrl", "/placement-queue"));
    }

    @Test
    void malformedImportedRowDoesNotRollBackValidRowsAndFailureSurvivesReload() {
        User owner = tx(() -> user(User.Role.USER));
        long[] ids = tx(
            ()
                -> new long[] {
                    drafts.save(new ImportedTaskDraft(owner.getId(), "bad_" + UUID.randomUUID(), 0, now()))
                        .getId(),
                    drafts.save(new ImportedTaskDraft(owner.getId(), "good_" + UUID.randomUUID(), 15, now()))
                        .getId()});
        assertEquals(1, imports.distributeFixed(owner));
        assertNotNull(drafts.findById(ids[0]).orElseThrow().getPlacementFailure());
        assertNotNull(drafts.findById(ids[1]).orElseThrow().getPublishedTaskId());
        assertEquals(ids[0], queue.draftsFor(owner).getFirst().getId());
        assertTrue(imports.pending(owner.getId()).isEmpty());
        assertFalse(imports.retryFixed(ids[1], owner));
    }

    @Test
    void failedRecurringDefinitionCanBeRetriedAfterAccessIsCorrected() {
        User owner = tx(() -> user(User.Role.USER)), operator = tx(() -> user(User.Role.OPERATOR));
        Long id = tx(() -> {
            users.findById(operator.getId()).orElseThrow().setMaxPriority(5);
            var def =
                new RecurringTaskDefinition("failed_cycle_" + UUID.randomUUID(), 15, 1, RecurrenceUnit.DAY);
            def.setCreatedBy(owner);
            def.setAddressedTo(operator);
            def.setDepartment("123");
            def.setPriority(7);
            return definitions.save(def).getId();
        });
        recurring.distributeDueRecurringTasks(now(), owner.getId());
        assertNotNull(definitions.findById(id).orElseThrow().getPlacementFailure());
        assertEquals(id, queue.definitionsFor(owner).getFirst().getId());
        tx(() -> {
            users.findById(operator.getId()).orElseThrow().setMaxPriority(7);
            return null;
        });
        recurring.retryDefinition(id, owner);
        assertNull(definitions.findById(id).orElseThrow().getPlacementFailure());
        assertTrue(tasks.findAll().stream().anyMatch(
            t -> id.equals(t.getRecurringDefinitionId()) && t.getStatus() == TaskStatus.ASSIGNED));
    }

    @Test
    void queuedRecurringInstanceBlocksAnotherOccurrenceAndKeepsItsOperator() {
        User owner = tx(() -> user(User.Role.USER)), operator = tx(() -> {
            User op = user(User.Role.OPERATOR);
            op.setWorkWithoutConfirmedShift(false);
            return op;
        });
        Long id = recurring
                      .registerRecurringPlanned("queued_cycle_" + UUID.randomUUID(), 15, "123", 2,
                          operator.getId(), owner.getId(), 1, RecurrenceUnit.DAY)
                      .getId();
        assertEquals(0, recurring.placeDueRecurringTasks(now().plusDays(3), owner.getId()));
        var instances =
            tasks.findAll().stream().filter(t -> id.equals(t.getRecurringDefinitionId())).toList();
        assertEquals(1, instances.size());
        assertEquals(TaskStatus.PLACEMENT_PENDING, instances.getFirst().getStatus());
        assertEquals(operator.getId(), instances.getFirst().getAddressedTo().getId());
    }

    @Test
    void exampleCsvCanBeDownloadedAndImportedAsDocumented() throws Exception {
        User owner = tx(() -> user(User.Role.USER));
        byte[] csv =
            mvc.perform(get("/my-tasks/import-example.csv").session(session(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("import-example.csv")))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        var result = imports.importFile(new MockMultipartFile("file", "example.csv", "text/csv", csv), owner);
        assertEquals(1, result.fixedCount());
        assertEquals(1, result.recurringCount());
    }

    @Test
    void reminderCannotBeCreatedBeforeClaimingEvenByAuthorOrAdmin() {
        Fixture f = fixture(true);
        assertThrows(IllegalArgumentException.class,
            () -> reminderService.create(f.task(), f.author(), now().plusHours(1), "Нельзя"));
        tx(() -> {
            var task = tasks.findById(f.task()).orElseThrow();
            task.setStatus(TaskStatus.UNASSIGNED);
            return null;
        });
        assertThrows(IllegalArgumentException.class,
            () -> reminderService.create(f.task(), f.author(), now().plusHours(1), "Нельзя"));
    }

    @Test
    void repeatUsesEveryNDaysAtSameTimeAndProducesOnlyOneFutureOccurrence() {
        Fixture f = fixture(false);
        LocalDateTime due = now().plusHours(1);
        reminderService.create(f.task(), f.author(), due, "Повтор", 2);
        var later = later(now().plusHours(2));
        later.deliverDue();
        later.deliverDue();
        var list = reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(f.task(), f.author().getId());
        assertEquals(2, list.size());
        assertEquals(TaskReminder.State.SENT, list.getFirst().getState());
        assertEquals(due.plusDays(2), list.getLast().getDueAt());
        assertEquals(TaskReminder.State.PENDING, list.getLast().getState());
        assertEquals(1,
            notifications.findForUser(f.author().getId())
                .stream()
                .filter(n -> n.getType() == NotificationType.TASK_REMINDER)
                .count());
        reminderService.cancel(f.task(), list.getFirst().getId(), f.author());
        later(now().plusDays(5)).deliverDue();
        assertTrue(reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(f.task(), f.author().getId())
                       .stream()
                       .allMatch(TaskReminder::isRepeatsStopped));
    }

    @Test
    void reEnablingAfterMissedRepeatDoesNotSendCatchupButSchedulesFuture() {
        Fixture f = fixture(false);
        LocalDateTime due = now().plusHours(1);
        reminderService.create(f.task(), f.author(), due, "Пропустить", 2);
        var enabled = EnumSet.allOf(NotificationType.class);
        enabled.remove(NotificationType.TASK_REMINDER);
        preferences.save(f.author(), enabled);
        later(now().plusDays(7)).deliverDue();
        var list = reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(f.task(), f.author().getId());
        assertEquals(2, list.size());
        assertEquals(TaskReminder.State.SKIPPED, list.getFirst().getState());
        assertTrue(list.getLast().getDueAt().isAfter(now().plusDays(7)));
        preferences.save(f.author(), EnumSet.allOf(NotificationType.class));
        assertTrue(notifications.findForUser(f.author().getId())
                       .stream()
                       .noneMatch(n -> n.getType() == NotificationType.TASK_REMINDER));
        tx(() -> {
            tasks.findById(f.task()).orElseThrow().setStatus(TaskStatus.DONE);
            return null;
        });
        later(now().plusDays(20)).deliverDue();
        assertEquals(
            2, reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(f.task(), f.author().getId()).size());
    }

    @Test
    void enablingNotificationsBeforeSchedulerSkipsOverdueButKeepsTheSeries() {
        Fixture f = fixture(false);
        reminderService.create(f.task(), f.author(), now().plusHours(1), "Периодическое", 2);
        var enabled = EnumSet.allOf(NotificationType.class);
        enabled.remove(NotificationType.TASK_REMINDER);
        preferences.save(f.author(), enabled);
        LocalDateTime future = now().plusDays(3);
        var futureClock = Clock.fixed(future.atZone(clock.getZone()).toInstant(), clock.getZone());
        tx(() -> {
            new NotificationPreferencesService(preferenceRows, users, reminders, futureClock)
                .save(f.author(), EnumSet.allOf(NotificationType.class));
            return null;
        });
        later(future).deliverDue();
        var series = reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(f.task(), f.author().getId());
        assertEquals(2, series.size());
        assertEquals(TaskReminder.State.SKIPPED, series.getFirst().getState());
        assertTrue(series.getLast().getDueAt().isAfter(future));
        assertTrue(notifications.findForUser(f.author().getId())
                       .stream()
                       .noneMatch(n -> n.getType() == NotificationType.TASK_REMINDER));
    }

    @Test
    void invalidRepeatIntervalAndForeignCancellationAreRejected() {
        Fixture f = fixture(false);
        assertThrows(IllegalArgumentException.class,
            () -> reminderService.create(f.task(), f.author(), now().plusHours(1), "Ошибка", 0));
        reminderService.create(f.task(), f.author(), now().plusHours(1), "Личное", 1);
        Long id = reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(f.task(), f.author().getId())
                      .getFirst()
                      .getId();
        User stranger = tx(() -> user(User.Role.USER));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> reminderService.cancel(f.task(), id, stranger));
    }

    @Test
    void brandLinkAndResetButtonsAppearForAllRoles() throws Exception {
        for (User.Role role : User.Role.values()) {
            User viewer = tx(() -> user(role));
            mvc.perform(get("/my-tasks").session(session(viewer)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Техподдержка — общий список")))
                .andExpect(content().string(containsString("filter-reset")));
        }
    }

    private <T> T tx(Supplier<T> action) {
        return new TransactionTemplate(manager).execute(status -> action.get());
    }
    private User user(User.Role role) {
        return users.save(new User("batch105_" + UUID.randomUUID(), "unused", role));
    }
    private LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }
    private TaskReminderService later(LocalDateTime time) {
        return new TaskReminderService(reminders, tasks, users, notifications,
            Clock.fixed(time.atZone(clock.getZone()).toInstant(), clock.getZone()), manager);
    }
    private MockHttpSession session(User user) {
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT",
            new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
                user.getUsername(), "", List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return session;
    }
}
