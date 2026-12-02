package com.karyakina.web;

import com.karyakina.domain.NotificationType;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationPreferencesService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.EnumSet;
import java.util.List;

@Controller
@RequestMapping("/notifications/settings")
public class NotificationSettingsController {
    private final NotificationPreferencesService preferences;
    private final UserRepository users;

    public NotificationSettingsController(NotificationPreferencesService preferences, UserRepository users) {
        this.preferences = preferences;
        this.users = users;
    }

    @GetMapping
    public String page(Model model, Authentication auth) {
        model.addAttribute("notificationOptions", preferences.options(currentUser(auth).getId()));
        return "notification-settings";
    }

    @PostMapping
    public String save(@RequestParam(required = false) List<String> enabledTypes,
                        Authentication auth, RedirectAttributes flash) {
        try {
            var enabled = EnumSet.noneOf(NotificationType.class);
            if (enabledTypes != null) {
                for (String type : enabledTypes) enabled.add(NotificationType.valueOf(type));
            }
            preferences.save(currentUser(auth), enabled);
            flash.addFlashAttribute("settingsMessage", "Настройки внутренних уведомлений сохранены");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("settingsError", "Не удалось сохранить настройки. Проверьте выбранные виды уведомлений.");
        }
        return "redirect:/notifications/settings";
    }

    @PostMapping("/reset")
    public String reset(Authentication auth, RedirectAttributes flash) {
        preferences.save(currentUser(auth), EnumSet.allOf(NotificationType.class));
        flash.addFlashAttribute("settingsMessage", "Все виды уведомлений включены. Пропущенные не досылаются.");
        return "redirect:/notifications/settings";
    }

    private User currentUser(Authentication auth) {
        return users.findByUsername(auth.getName()).orElseThrow();
    }
}
