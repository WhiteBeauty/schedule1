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
@ControllerAdvice(
    assignableTypes = {PageController.class, RecurringManagementController.class,
        ProblemTemplateController.class, DuplicateReviewController.class, PlacementQueueController.class,
        MyTasksController.class, RecurringLinkController.class, CalendarController.class,
        ProductionCalendarController.class, AdminUserController.class, AdminSettingsController.class,
        AdminApprovalController.class, PerformanceController.class, PerformanceEvidenceController.class,
        AdminMessagesController.class, NotificationController.class, NotificationSettingsController.class})
public class SidebarNotificationBadgeAdvice {
    private final NotificationService notificationService;
    private final ScheduleService scheduleService;
    private final UserRepository userRepository;

    public SidebarNotificationBadgeAdvice(NotificationService notificationService,
        ScheduleService scheduleService, UserRepository userRepository) {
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

    @ModelAttribute("notificationCursor")
    public Long notificationCursor(Authentication authentication) {
        if (authentication == null)
            return 0L;
        return userRepository.findByUsername(authentication.getName())
                .map(user -> notificationService.latestId(user.getId())).orElse(0L);
    }

    /**
     * Очередь создания заявок от пользователей (день 36) — запросы на отмену/
     * отказ в этот счётчик больше не входят: с дня 46 они применяются сразу,
     * без решения админа.
     */
    @ModelAttribute("pendingApprovalsCount")
    public Integer pendingApprovalsCount(Authentication authentication) {
        boolean isAdmin = authentication != null
            && authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        if (!isAdmin) {
            return 0;
        }
        return scheduleService.getPendingApprovalTasks().size();
    }
}
