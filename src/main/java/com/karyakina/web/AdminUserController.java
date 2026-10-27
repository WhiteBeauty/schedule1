package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import com.karyakina.service.UserAdminService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/users")
public class AdminUserController {

    private final UserAdminService userAdminService;
    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public AdminUserController(UserAdminService userAdminService, NotificationService notificationService,
                                UserRepository userRepository) {
        this.userAdminService = userAdminService;
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String usersPage(Model model) {
        model.addAttribute("users", userAdminService.getAllUsers());
        model.addAttribute("roles", User.Role.values());
        return "admin-users";
    }

    @PostMapping("/{id}/edit")
    public String editUser(@PathVariable Long id, @RequestParam String username,
                            @RequestParam(required = false) String password, @RequestParam User.Role role,
                            RedirectAttributes redirectAttributes) {
        try {
            userAdminService.updateUser(id, username, password, role);
            redirectAttributes.addFlashAttribute("settingsMessage", "Пользователь обновлён");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/delete")
    public String deleteUser(@PathVariable Long id, Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            userAdminService.deleteUser(id, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("settingsMessage", "Пользователь удалён");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/message")
    public String sendMessage(@PathVariable Long id, @RequestParam String text, Authentication authentication,
                               RedirectAttributes redirectAttributes) {
        try {
            User recipient = userRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
            notificationService.sendAdminMessage(recipient, text, currentUser(authentication));
            redirectAttributes.addFlashAttribute("settingsMessage", "Сообщение отправлено");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
