package com.karyakina.web;

import com.karyakina.repository.UserRepository;
import com.karyakina.service.RecurringLinkService;
import org.springframework.stereotype.Controller;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/recurring-links")
public class RecurringLinkController {
    private final RecurringLinkService links;
    private final UserRepository users;
    public RecurringLinkController(RecurringLinkService links, UserRepository users) { this.links = links; this.users = users; }
    @GetMapping public String page(Model model) {
        model.addAttribute("candidates", links.candidates());
        return "admin-recurring-links";
    }
    @PostMapping public String link(@RequestParam Long definitionId, @RequestParam Long taskId,
                                    Authentication auth, RedirectAttributes flash) {
        var admin = users.findByUsername(auth.getName()).orElseThrow();
        try {
            links.link(definitionId, taskId, admin);
            flash.addFlashAttribute("importMessage", "Связь подтверждена. Пока эта заявка не завершена, новый повтор не создаётся");
        } catch (IllegalArgumentException e) { flash.addFlashAttribute("importError", e.getMessage()); }
        return "redirect:/admin/recurring-links";
    }
}
