package com.karyakina.web;

import com.karyakina.domain.Notification;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Уведомления через REST (день 57, зеркалит NotificationController) — свои, только чтение чужих нет смысла. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationApiController {

    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public NotificationApiController(NotificationService notificationService, UserRepository userRepository) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public List<Notification> getAll(Authentication authentication) {
        return notificationService.findForUser(currentUser(authentication).getId());
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(Authentication authentication) {
        return Map.of("count", notificationService.countUnread(currentUser(authentication).getId()));
    }

    @PostMapping("/{id}/read")
    public List<Notification> markRead(@PathVariable Long id, Authentication authentication) {
        Long userId = currentUser(authentication).getId();
        notificationService.markRead(id, userId);
        return notificationService.findForUser(userId);
    }

    @PostMapping("/read-all")
    public List<Notification> markAllRead(Authentication authentication) {
        Long userId = currentUser(authentication).getId();
        notificationService.markAllRead(userId);
        return notificationService.findForUser(userId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleValidationError(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
