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
    private final NotificationPreferencesService preferences;

    public NotificationService(NotificationRepository repository, Clock clock, NotificationPreferencesService preferences) {
        this.repository = repository;
        this.clock = clock;
        this.preferences = preferences;
    }

    @Transactional
    public boolean notify(User recipient, NotificationType type, String message, String linkUrl) {
        if (!preferences.isEnabled(recipient.getId(), type)) return false;
        Notification notification = new Notification(recipient, type, message, linkUrl);
        notification.setCreatedAt(LocalDateTime.now(clock));
        repository.save(notification);
        return true;
    }

    public boolean isEnabled(Long userId, NotificationType type) {
        return preferences.isEnabled(userId, type);
    }

    /** Произвольное сообщение от админа конкретному пользователю/оператору (день 34). */
    @Transactional
    public boolean sendAdminMessage(User recipient, String text, User sender) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Текст сообщения не может быть пустым");
        }
        if (recipient.getId().equals(sender.getId())) {
            throw new IllegalArgumentException("Нельзя отправить сообщение самому себе");
        }
        if (!preferences.isEnabled(recipient.getId(), NotificationType.ADMIN_MESSAGE)) return false;
        Notification notification = new Notification(recipient, NotificationType.ADMIN_MESSAGE, text.trim(), null);
        notification.setSender(sender);
        notification.setCreatedAt(LocalDateTime.now(clock));
        repository.save(notification);
        return true;
    }

    public List<Notification> findForUser(Long userId) {
        return repository.findAllByRecipientIdOrderByCreatedAtDesc(userId);
    }

    /** Сообщения, отправленные конкретным админом (день 43) — чтобы проверить, прочитаны ли. */
    public List<Notification> findSentBy(Long senderId) {
        return repository.findAllByTypeAndSenderIdOrderByCreatedAtDesc(NotificationType.ADMIN_MESSAGE, senderId);
    }

    public long latestId(Long userId) {
        return repository.findTopByRecipientIdOrderByIdDesc(userId).map(Notification::getId).orElse(0L);
    }
    public List<Notification> newUnread(Long userId,long after) {
        return repository.findTop20ByRecipientIdAndIdGreaterThanAndIsReadFalseOrderByIdAsc(userId,after);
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
