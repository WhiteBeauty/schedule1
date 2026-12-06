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
import java.util.*;
import java.util.concurrent.*;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NotificationSettingsTest {
    @Autowired private NotificationPreferencesService preferences;
    @Autowired private NotificationPreferencesRepository settings;
    @Autowired private UserRepository users;
    @Autowired private SupportTaskRepository tasks;
    @Autowired private TaskReminderRepository reminders;
    @Autowired private NotificationService notifications;
    @Autowired private TaskReminderService reminderService;
    @Autowired private TaskCreationService creation;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private Clock clock;
    @Autowired private EntityManager entities;
    @Autowired private MockMvc mvc;

    @Test
    void defaultsKeepEveryTypeEnabledWithoutChangingExistingUsers() {
        User owner = user(User.Role.USER);
        assertEquals(EnumSet.allOf(NotificationType.class), preferences.enabledTypes(owner.getId()));
        assertFalse(settings.existsById(owner.getId()));
        for (NotificationType type : NotificationType.values()) {
            assertTrue(notifications.notify(owner, type, "По умолчанию", null));
        }
        assertEquals(NotificationType.values().length, notifications.countUnread(owner.getId()));
    }

    @Test
    void everyTypeCanBeDisabledButReceivedHistoryRemains() {
        User owner = user(User.Role.USER);
        notifications.notify(owner, NotificationType.TASK_COMPLETED, "Ранее получено", null);
        for (NotificationType type : NotificationType.values()) {
            var enabled = EnumSet.allOf(NotificationType.class);
            enabled.remove(type);
            preferences.save(owner, enabled);
            assertFalse(notifications.notify(owner, type, "Отключено", null));
        }
        assertEquals(1, notifications.findForUser(owner.getId()).size());
        assertEquals("Ранее получено", notifications.findForUser(owner.getId()).getFirst().getMessage());
        entities.flush();
        entities.clear();
        assertFalse(preferences.isEnabled(owner.getId(), NotificationType.TASK_COMPLETED));
    }

    @Test
    void preferencesArePersonalAndSuppressedEventsAreNotReplayed() {
        User owner = user(User.Role.USER);
        User another = user(User.Role.OPERATOR);
        preferences.save(owner, EnumSet.noneOf(NotificationType.class));
        assertFalse(notifications.notify(owner, NotificationType.TASK_ASSIGNED, "Отключённое событие", null));
        assertTrue(notifications.notify(another, NotificationType.TASK_ASSIGNED, "Другой получатель", null));
        preferences.save(owner, EnumSet.allOf(NotificationType.class));
        assertTrue(notifications.findForUser(owner.getId()).isEmpty());
        assertTrue(notifications.notify(owner, NotificationType.TASK_ASSIGNED, "Новое событие", null));
        assertEquals(1, notifications.findForUser(owner.getId()).size());
        assertEquals(1, notifications.findForUser(another.getId()).size());
    }

    @Test
    void disabledAdminMessagesAreNotReportedAsSent() throws Exception {
        User admin = user(User.Role.ADMIN);
        User owner = user(User.Role.USER);
        preferences.save(owner, withoutRemindersAndMessages());
        assertFalse(notifications.sendAdminMessage(owner, "Отключённое сообщение", admin));
        assertTrue(notifications.findSentBy(admin.getId()).isEmpty());
        var session = session(admin);
        var token = csrf(session);
        mvc.perform(post("/admin/users/" + owner.getId() + "/message").session(session)
                        .param(token.getParameterName(), token.getToken()).param("text", "Сообщение из формы"))
                .andExpect(redirectedUrl("/admin/users"))
                .andExpect(flash().attribute("settingsError", containsString("не доставлено")));
        assertTrue(notifications.findForUser(owner.getId()).isEmpty());
        preferences.save(owner, EnumSet.allOf(NotificationType.class));
        assertTrue(notifications.sendAdminMessage(owner, "Теперь включено", admin));
    }

    @Test
    void disabledReminderIsSkippedAtDeliveryAndDoesNotReappearAfterEnabling() {
        User owner = user(User.Role.USER);
        SupportTask task = task(owner);
        preferences.save(owner, withoutRemindersAndMessages());
        reminderService.create(task.getId(), owner, now().plusMinutes(10), "Пропустить");
        laterReminders().deliverDue();
        entities.flush();
        entities.clear();
        var reminder = reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(task.getId(), owner.getId()).getFirst();
        assertEquals(TaskReminder.State.SKIPPED, reminder.getState());
        assertTrue(reminder.getCancellationReason().contains("отключена"));
        preferences.save(owner, EnumSet.allOf(NotificationType.class));
        laterReminders().deliverDue();
        assertTrue(notifications.findForUser(owner.getId()).isEmpty());
    }

    @Test
    void enablingSkipsOverdueEvenIfSchedulerWasNotRunningButKeepsFutureDates() {
        User owner = user(User.Role.USER);
        SupportTask task = task(owner);
        preferences.save(owner, withoutRemindersAndMessages());
        reminderService.create(task.getId(), owner, now().plusMinutes(10), "Пропущено во время простоя");
        reminderService.create(task.getId(), owner, now().plusHours(3), "Будущее напоминание");
        laterPreferences().save(owner, EnumSet.allOf(NotificationType.class));
        entities.flush();
        entities.clear();
        var entries = reminders.findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(task.getId(), owner.getId());
        assertEquals(TaskReminder.State.SKIPPED, entries.getFirst().getState());
        assertEquals(TaskReminder.State.PENDING, entries.getLast().getState());
        laterReminders().deliverDue();
        assertTrue(notifications.findForUser(owner.getId()).isEmpty());
    }

    @Test
    void enablingBeforeDueAllowsFutureReminder() {
        User owner = user(User.Role.USER);
        SupportTask task = task(owner);
        reminderService.create(task.getId(), owner, now().plusMinutes(10), "Сохранить будущую доставку");
        preferences.save(owner, withoutRemindersAndMessages());
        preferences.save(owner, EnumSet.allOf(NotificationType.class));
        laterReminders().deliverDue();
        assertEquals(1, notifications.findForUser(owner.getId()).size());
    }

    @Test
    void allRolesSaveOnlyTheirOwnSettingsWithCsrfAndCanReset() throws Exception {
        User untouched = user(User.Role.USER);
        for (User.Role role : User.Role.values()) {
            User owner = user(role);
            var session = session(owner);
            var token = csrf(session);
            mvc.perform(post("/notifications/settings").session(session)
                            .param(token.getParameterName(), token.getToken())
                            .param("userId", untouched.getId().toString())
                            .param("enabledTypes", "TASK_ASSIGNED", "TASK_COMPLETED"))
                    .andExpect(redirectedUrl("/notifications/settings"));
            assertEquals(Set.of(NotificationType.TASK_ASSIGNED, NotificationType.TASK_COMPLETED), preferences.enabledTypes(owner.getId()));
            mvc.perform(post("/notifications/settings/reset").session(session)
                            .param(token.getParameterName(), token.getToken()))
                    .andExpect(redirectedUrl("/notifications/settings"));
            assertEquals(EnumSet.allOf(NotificationType.class), preferences.enabledTypes(owner.getId()));
        }
        assertFalse(settings.existsById(untouched.getId()));
    }

    @Test
    void invalidTypeOrMissingCsrfCannotOverwriteSettingsAndUnreadBadgeRemains() throws Exception {
        User owner = user(User.Role.USER);
        notifications.notify(owner, NotificationType.TASK_COMPLETED, "Непрочитанное", null);
        preferences.save(owner, Set.of(NotificationType.TASK_COMPLETED));
        var session = session(owner);
        var token = csrf(session);
        mvc.perform(post("/notifications/settings").session(session).param("enabledTypes", "TASK_ASSIGNED"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/notifications/settings").session(session)
                        .param(token.getParameterName(), token.getToken()).param("enabledTypes", "UNKNOWN"))
                .andExpect(flash().attributeExists("settingsError"));
        assertEquals(Set.of(NotificationType.TASK_COMPLETED), preferences.enabledTypes(owner.getId()));
        mvc.perform(get("/notifications/settings").session(session))
                .andExpect(status().isOk()).andExpect(model().attribute("unreadNotifications", 1L));
        mvc.perform(get("/notifications/settings")).andExpect(status().is3xxRedirection());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void simultaneousEnablingAndDeliveryCannotSendAnOverdueDisabledReminder() throws Exception {
        User owner = new TransactionTemplate(manager).execute(status -> {
            User user = user(User.Role.USER);
            SupportTask task = task(user);
            preferences.save(user, withoutRemindersAndMessages());
            reminderService.create(task.getId(), user, now().plusMinutes(1), "Гонка включения и доставки");
            return user;
        });
        var pool = Executors.newFixedThreadPool(2);
        var go = new CountDownLatch(1);
        try {
            var toggle = pool.submit(() -> {
                go.await();
                new TransactionTemplate(manager).executeWithoutResult(status ->
                        laterPreferences().save(owner, EnumSet.allOf(NotificationType.class)));
                return null;
            });
            var deliver = pool.submit(() -> { go.await(); laterReminders().deliverDue(); return null; });
            go.countDown();
            toggle.get(20, TimeUnit.SECONDS);
            deliver.get(20, TimeUnit.SECONDS);
            assertTrue(notifications.findForUser(owner.getId()).isEmpty());
        } finally { pool.shutdownNow(); }
    }

    private Set<NotificationType> withoutRemindersAndMessages() {
        var enabled = EnumSet.allOf(NotificationType.class);
        enabled.remove(NotificationType.TASK_REMINDER);
        enabled.remove(NotificationType.ADMIN_MESSAGE);
        return enabled;
    }

    private Clock laterClock() { return Clock.fixed(clock.instant().plus(Duration.ofHours(2)), clock.getZone()); }
    private LocalDateTime now() { return LocalDateTime.now(clock).withNano(0); }
    private TaskReminderService laterReminders() { return new TaskReminderService(reminders, tasks, users, notifications, laterClock(), manager); }
    private NotificationPreferencesService laterPreferences() { return new NotificationPreferencesService(settings, users, reminders, laterClock()); }

    private User user(User.Role role) {
        return users.save(new User("preferences_" + UUID.randomUUID(), "unused", role));
    }

    private SupportTask task(User owner) {
        var request = new TaskRequest();
        request.setTitle("Заявка для настроек");
        request.setDepartment("123");
        request.setDurationMinutes(30);
        request.setAddressedToId(user(User.Role.OPERATOR).getId());
        return creation.create(request, TaskType.URGENT, owner);
    }

    private MockHttpSession session(User user) {
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
                user.getUsername(), "", List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return session;
    }

    private CsrfToken csrf(MockHttpSession session) throws Exception {
        return (CsrfToken) mvc.perform(get("/notifications/settings").session(session)).andExpect(status().isOk())
                .andReturn().getRequest().getAttribute("_csrf");
    }
}
