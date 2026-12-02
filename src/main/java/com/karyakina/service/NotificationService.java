package com.karyakina.service;

import com.karyakina.domain.Notification;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.User;
import com.karyakina.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class NotificationService {

    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public void notify(User recipient, NotificationType type, String message, String linkUrl) {
        Notification notification = new Notification(recipient, type, message, linkUrl);
        notification.setCreatedAt(LocalDateTime.now(clock));
        repository.save(notification);
    }

    /** Произвольное сообщение от админа конкретному пользователю/оператору (день 34). */
    @Transactional
    public void sendAdminMessage(User recipient, String text, User sender) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Текст сообщения не может быть пустым");
        }
        if (recipient.getId().equals(sender.getId())) {
            throw new IllegalArgumentException("Нельзя отправить сообщение самому себе");
        }
        Notification notification = new Notification(recipient, NotificationType.ADMIN_MESSAGE, text.trim(), null);
        notification.setSender(sender);
        notification.setCreatedAt(LocalDateTime.now(clock));
        repository.save(notification);
    }

    public List<Notification> findForUser(Long userId) {
        return repository.findAllByRecipientIdOrderByCreatedAtDesc(userId);
    }

    /** Сообщения, отправленные конкретным админом (день 43) — чтобы проверить, прочитаны ли. */
    public List<Notification> findSentBy(Long senderId) {
        return repository.findAllByTypeAndSenderIdOrderByCreatedAtDesc(NotificationType.ADMIN_MESSAGE, senderId);
    }

    public long countUnread(Long userId) {
        return repository.countByRecipientIdAndIsReadFalse(userId);
    }

    @Transactional
    public String open(Long id, Long currentUserId) {
        Notification notification = repository.findById(id)
                .filter(item -> item.getRecipient().getId().equals(currentUserId))
                .orElseThrow(() -> new IllegalArgumentException("Уведомление не найдено"));
        notification.setRead(true);
        String link = notification.getLinkUrl();
        if (link == null || !link.startsWith("/") || link.startsWith("//")
                || link.contains("\\") || link.chars().anyMatch(Character::isISOControl)) {
            return "/notifications";
        }
        if (link.matches("/my-tasks\\?highlight=[0-9]+")) {
            String taskId = link.substring(link.indexOf('=') + 1);
            return "/schedule/" + taskId + "/edit?from=%2Fnotifications";
        }
        if (link.matches("/schedule/[0-9]+/edit")) {
            return link + "?from=%2Fnotifications";
        }
        return link;
    }

    @Transactional
    public void markRead(Long id, Long currentUserId) {
        Notification notification = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Уведомление не найдено"));
        if (!notification.getRecipient().getId().equals(currentUserId)) {
            throw new IllegalArgumentException("Это не ваше уведомление");
        }
        notification.setRead(true);
    }

    @Transactional
    public void markAllRead(Long userId) {
        repository.markAllReadForRecipient(userId);
    }
}
