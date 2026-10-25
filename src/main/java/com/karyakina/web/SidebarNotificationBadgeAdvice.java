package com.karyakina.web;

import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import com.karyakina.service.ScheduleService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Счётчики для сайдбара (непрочитанные уведомления, заявки на одобрение) нужны
 * на каждой странице — чтобы не дублировать их вычисление в каждом контроллере,
 * выносим сюда. Намеренно ограничено только контроллерами, которые рендерят
 * layout с сайдбаром ({@code assignableTypes}) — REST-контроллеры (JWT API)
 * сюда не попадают, им эти атрибуты не нужны.
 */
@ControllerAdvice(assignableTypes = {
        PageController.class,
        MyTasksController.class,
        CalendarController.class,
        AdminUserController.class,
        AdminSettingsController.class,
        AdminApprovalController.class,
        DashboardController.class,
        NotificationController.class
})
public class SidebarNotificationBadgeAdvice {

    private final NotificationService notificationService;
    private final ScheduleService scheduleService;
    private final UserRepository userRepository;

    public SidebarNotificationBadgeAdvice(NotificationService notificationService, ScheduleService scheduleService,
                                           UserRepository userRepository) {
        this.notificationService = notificationService;
        this.scheduleService = scheduleService;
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

    /** Считает и очередь создания (день 36), и запросы на отмену/отказ (день 37) — один счётчик на пункт меню. */
    @ModelAttribute("pendingApprovalsCount")
    public Integer pendingApprovalsCount(Authentication authentication) {
        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        if (!isAdmin) {
            return 0;
        }
        return scheduleService.getPendingApprovalTasks().size() + scheduleService.getPendingActionTasks().size();
    }
}
