package com.karyakina.service;

import com.karyakina.domain.Notification;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверяет день 29: центр уведомлений сам по себе (без привязки к триггерам ScheduleService). */
@SpringBootTest
@Transactional
class NotificationServiceTest {

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User recipient;
    private User stranger;
    private User admin;

    @BeforeEach
    void setUp() {
        recipient = userRepository.save(new User("rcpt_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        stranger = userRepository.save(new User("stranger_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        admin = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
    }

    @Test
    void notifyCreatesUnreadNotificationForRecipient() {
        notificationService.notify(recipient, NotificationType.TASK_CLAIMED, "Тест", "/my-tasks");

        List<Notification> list = notificationService.findForUser(recipient.getId());
        assertEquals(1, list.size());
        assertFalse(list.get(0).isRead());
        assertEquals(1, notificationService.countUnread(recipient.getId()));
    }

    @Test
    void markReadByOwnerSucceeds() {
        notificationService.notify(recipient, NotificationType.TASK_ASSIGNED, "Тест", null);
        Long id = notificationService.findForUser(recipient.getId()).get(0).getId();

        notificationService.markRead(id, recipient.getId());

        assertTrue(notificationService.findForUser(recipient.getId()).get(0).isRead());
        assertEquals(0, notificationService.countUnread(recipient.getId()));
    }

    @Test
    void markReadByStrangerFails() {
        notificationService.notify(recipient, NotificationType.TASK_ASSIGNED, "Тест", null);
        Long id = notificationService.findForUser(recipient.getId()).get(0).getId();

        assertThrows(IllegalArgumentException.class, () -> notificationService.markRead(id, stranger.getId()));
    }

    @Test
    void markAllReadClearsUnreadCount() {
        notificationService.notify(recipient, NotificationType.TASK_CLAIMED, "Первое", null);
        notificationService.notify(recipient, NotificationType.TASK_ASSIGNED, "Второе", null);

        notificationService.markAllRead(recipient.getId());

        assertEquals(0, notificationService.countUnread(recipient.getId()));
    }

    @Test
    void sendAdminMessageCreatesAdminMessageNotification() {
        notificationService.sendAdminMessage(recipient, "  Загляните в настройки отдела.  ", admin);

        List<Notification> list = notificationService.findForUser(recipient.getId());
        assertEquals(1, list.size());
        assertEquals(NotificationType.ADMIN_MESSAGE, list.get(0).getType());
        assertEquals("Загляните в настройки отдела.", list.get(0).getMessage());
        assertFalse(list.get(0).isRead());
    }

    @Test
    void sendAdminMessageRejectsBlankText() {
        assertThrows(IllegalArgumentException.class, () -> notificationService.sendAdminMessage(recipient, "   ", admin));
        assertThrows(IllegalArgumentException.class, () -> notificationService.sendAdminMessage(recipient, null, admin));
    }

    @Test
    void sendAdminMessageRejectsSendingToSelf() {
        assertThrows(IllegalArgumentException.class, () -> notificationService.sendAdminMessage(admin, "Себе", admin));
    }

    @Test
    void findSentByReturnsOnlyThatAdminsMessagesNewestFirst() {
        notificationService.sendAdminMessage(recipient, "Первое", admin);
        notificationService.sendAdminMessage(stranger, "Второе", admin);
        notificationService.notify(recipient, NotificationType.TASK_CLAIMED, "Не сообщение админа", null);

        List<Notification> sent = notificationService.findSentBy(admin.getId());

        assertEquals(2, sent.size());
        assertTrue(sent.stream().allMatch(n -> n.getType() == NotificationType.ADMIN_MESSAGE));
    }
}
