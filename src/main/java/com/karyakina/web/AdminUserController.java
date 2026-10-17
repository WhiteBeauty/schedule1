package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.service.UserAdminService;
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

    public AdminUserController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    @GetMapping
    public String usersPage(Model model) {
        model.addAttribute("users", userAdminService.getAllUsers());
        model.addAttribute("roles", User.Role.values());
        return "admin-users";
    }

    @PostMapping("/{id}/role")
    public String changeRole(@PathVariable Long id, @RequestParam User.Role role,
                              RedirectAttributes redirectAttributes) {
        try {
            userAdminService.changeRole(id, role);
            redirectAttributes.addFlashAttribute("settingsMessage", "Роль обновлена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }
}
