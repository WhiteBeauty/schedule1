package com.karyakina.web;

import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Счётчик непрочитанных уведомлений нужен в сайдбаре на каждой странице —
 * чтобы не дублировать его вычисление в каждом контроллере, выносим сюда.
 * Намеренно ограничено только контроллерами, которые рендерят layout с
 * сайдбаром ({@code assignableTypes}) — REST-контроллеры (JWT API) сюда не
 * попадают, им этот атрибут не нужен.
 */
@ControllerAdvice(assignableTypes = {
        PageController.class,
        MyTasksController.class,
        CalendarController.class,
        AdminUserController.class,
        AdminSettingsController.class,
        DashboardController.class,
        NotificationController.class
})
public class SidebarNotificationBadgeAdvice {

    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public SidebarNotificationBadgeAdvice(NotificationService notificationService, UserRepository userRepository) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @ModelAttribute("unreadNotifications")
    public Long unreadNotifications(Authentication authentication) {
        if (authentication == null) {
            return 0L;
        }
        return userRepository.findByUsername(authentication.getName())
                .map(user -> notificationService.countUnread(user.getId()))
                .orElse(0L);
    }
}
