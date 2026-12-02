package com.karyakina.web;

import com.karyakina.domain.Notification;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
public class NotificationController {

    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public NotificationController(NotificationService notificationService, UserRepository userRepository) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @GetMapping("/notifications")
    public String notificationsPage(Model model, Authentication authentication) {
        User me = currentUser(authentication);
        List<Notification> all = notificationService.findForUser(me.getId());
        model.addAttribute("unreadList", all.stream().filter(n -> !n.isRead()).toList());
        model.addAttribute("readList", all.stream().filter(Notification::isRead).toList());
        return "notifications";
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
    public String markRead(@PathVariable Long id, Authentication authentication, RedirectAttributes redirectAttributes) {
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
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
