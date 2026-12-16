package com.karyakina.web;

import com.karyakina.domain.Notification;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class NotificationController {
    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final com.karyakina.repository.TaskReminderRepository reminders;

    public NotificationController(NotificationService notificationService, UserRepository userRepository,
        com.karyakina.repository.TaskReminderRepository reminders) {
        this.reminders = reminders;
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @GetMapping("/notifications")
    public String notificationsPage(Model model, Authentication authentication) {
        User me = currentUser(authentication);
        List<Notification> all = notificationService.findForUser(me.getId());
        model.addAttribute("scheduledReminders",
            reminders.findAllByOwnerIdAndStateOrderByDueAtAsc(
                me.getId(), com.karyakina.domain.TaskReminder.State.PENDING));
        model.addAttribute("unreadList", all.stream().filter(n -> !n.isRead()).toList());
        model.addAttribute("readList", all.stream().filter(Notification::isRead).toList());
        return "notifications";
    }

    public record FeedItem(Long id, String message, java.time.LocalDateTime createdAt) {}
    public record Feed(long unread, List<FeedItem> items) {}

    @GetMapping("/notifications/feed")
    @org.springframework.web.bind.annotation.ResponseBody
    public Feed feed(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") long after,
        Authentication authentication) {
        var owner = currentUser(authentication);
        var items = notificationService.newUnread(owner.getId(),after).stream()
                .map(n -> new FeedItem(n.getId(), n.getMessage(), n.getCreatedAt()))
                        .toList();
        return new Feed(notificationService.countUnread(owner.getId()), items);
    }

    @PostMapping("/notifications/{id}/open")
    public String open(@PathVariable Long id, Authentication authentication, RedirectAttributes flash) {
        try {
            return "redirect:" + notificationService.open(id, currentUser(authentication).getId());
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("importError", exception.getMessage());
            return "redirect:/notifications";
        }
    }

    @PostMapping("/notifications/{id}/read")
    public String markRead(
        @PathVariable Long id, Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            notificationService.markRead(id, currentUser(authentication).getId());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/notifications";
    }

    @PostMapping("/notifications/mark-all-read")
    public String markAllRead(Authentication authentication) {
        notificationService.markAllRead(currentUser(authentication).getId());
        return "redirect:/notifications";
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
            .orElseThrow(()
                             -> new IllegalStateException(
                                 "Текущий пользователь не найден: " + authentication.getName()));
    }
}
