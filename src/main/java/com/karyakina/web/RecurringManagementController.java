package com.karyakina.web;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.RecurringManagementService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
@RequestMapping("/admin/recurring")
public class RecurringManagementController {
    private final RecurringManagementService recurring;
    private final UserRepository users;
    public RecurringManagementController(RecurringManagementService recurring, UserRepository users) {
        this.recurring = recurring;
        this.users = users;
    }
    @GetMapping
    public String page(Model model, Authentication auth) {
        model.addAttribute("definitions", recurring.list(users.findByUsername(auth.getName()).orElseThrow()));
        return "recurring-management";
    }
    @PostMapping("/{id}/pause")
    public String pause(
        @PathVariable Long id, @RequestParam boolean paused, Authentication auth, RedirectAttributes flash) {
        try {
            recurring.pause(id, paused, users.findByUsername(auth.getName()).orElseThrow());
            flash.addFlashAttribute("importMessage",
                paused ? "Следующие повторы остановлены. Текущая заявка сохраняется" : "Повторения включены");
        } catch (IllegalArgumentException error) {
            flash.addFlashAttribute("importError", error.getMessage());
        }
        return "redirect:/admin/recurring";
    }
}
