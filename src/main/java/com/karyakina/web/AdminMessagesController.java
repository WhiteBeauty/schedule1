package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** Админ видит все сообщения, которые сам отправлял, и прочитаны ли они (день 43). */
@Controller
@RequestMapping("/admin/messages")
public class AdminMessagesController {

    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public AdminMessagesController(NotificationService notificationService, UserRepository userRepository) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String sentMessagesPage(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "all") String tab, Model model, Authentication authentication) {
        User me = currentUser(authentication);
        var all = notificationService.findSentBy(me.getId()).stream()
                .sorted(java.util.Comparator.comparing(com.karyakina.domain.Notification::getCreatedAt).reversed()
                        .thenComparing(com.karyakina.domain.Notification::getId, java.util.Comparator.reverseOrder())).toList();
        String selected = java.util.Set.of("all", "unread", "read").contains(tab) ? tab : "all";
        model.addAttribute("messages", all.stream().filter(message -> selected.equals("all")
                || (selected.equals("read") == message.isRead())).toList());
        model.addAttribute("activeTab", selected);
        model.addAttribute("allCount", all.size());
        model.addAttribute("unreadCount", all.stream().filter(message -> !message.isRead()).count());
        model.addAttribute("readCount", all.stream().filter(com.karyakina.domain.Notification::isRead).count());
        return "admin-messages";
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
