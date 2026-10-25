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
    public void sendAdminMessage(User recipient, String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Текст сообщения не может быть пустым");
        }
        notify(recipient, NotificationType.ADMIN_MESSAGE, text.trim(), null);
    }

    public List<Notification> findForUser(Long userId) {
        return repository.findAllByRecipientIdOrderByCreatedAtDesc(userId);
    }

    public long countUnread(Long userId) {
        return repository.countByRecipientIdAndIsReadFalse(userId);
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
