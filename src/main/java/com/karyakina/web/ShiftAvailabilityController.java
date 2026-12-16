package com.karyakina.web;
import com.karyakina.domain.*;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import java.time.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
public class ShiftAvailabilityController {
    private final UserRepository users;
    private final NotificationService notifications;
    private final Clock clock;
    public ShiftAvailabilityController(UserRepository users, NotificationService notifications, Clock clock) {
        this.users = users;
        this.notifications = notifications;
        this.clock = clock;
    }
    @PostMapping("/my-shifts/unavailable")
    public String unavailable(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
        @RequestParam String reason, Authentication auth, RedirectAttributes flash) {
        var actor = users.findByUsername(auth.getName()).orElseThrow();
        if (actor.getRole() != User.Role.OPERATOR)
            throw new org.springframework.security.access.AccessDeniedException("Доступно оператору");
        if (reason == null || reason.isBlank() || reason.length() > 2000
            || date.isBefore(LocalDate.now(clock))) {
            flash.addFlashAttribute(
                "importError", "Укажите сегодняшний или будущий день и причину до 2000 символов");
        } else {
            for (var admin : users.findByRole(User.Role.ADMIN))
                notifications.notify(admin, NotificationType.SHIFT_UNAVAILABLE,
                    actor.getUsername() + " не может выйти на работу " + date + ". Причина: " + reason.trim(),
                    "/admin/shifts?operatorId=" + actor.getId());
            flash.addFlashAttribute("importMessage",
                "Сообщение отправлено администратору. Отметку отсутствия подтверждает администратор");
        }
        return "redirect:/my-shifts";
    }
}
