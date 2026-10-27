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
    public String sentMessagesPage(Model model, Authentication authentication) {
        User me = currentUser(authentication);
        model.addAttribute("messages", notificationService.findSentBy(me.getId()));
        return "admin-messages";
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
