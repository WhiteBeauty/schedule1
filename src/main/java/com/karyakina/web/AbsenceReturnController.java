package com.karyakina.web;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.AbsenceReturnService;
import java.time.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
public class AbsenceReturnController {
    private final AbsenceReturnService returns;
    private final UserRepository users;
    public AbsenceReturnController(AbsenceReturnService returns, UserRepository users) {
        this.returns = returns;
        this.users = users;
    }
    private User actor(Authentication auth) {
        return users.findByUsername(auth.getName()).orElseThrow();
    }
    @PostMapping("/my-shifts/return")
    public String request(@RequestParam LocalDate workDate, @RequestParam LocalTime start,
        @RequestParam LocalTime end, Authentication auth, RedirectAttributes flash) {
        var actor = actor(auth);
        try {
            returns.request(actor.getId(), actor, workDate, start, end, false);
            flash.addFlashAttribute("importMessage", "Запрос отправлен администратору");
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("importError", ex.getMessage());
        }
        return "redirect:/my-shifts";
    }
    @PostMapping("/admin/shifts/return")
    public String direct(@RequestParam Long operatorId, @RequestParam LocalDate workDate,
        @RequestParam LocalTime start, @RequestParam LocalTime end, Authentication auth,
        RedirectAttributes flash) {
        try {
            returns.request(operatorId, actor(auth), workDate, start, end, true);
            flash.addFlashAttribute("importMessage", "Досрочный выход оформлен");
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("importError", ex.getMessage());
        }
        flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/shifts";
    }
    @PostMapping("/admin/shifts/returns/{id}")
    public String decide(@PathVariable Long id, @RequestParam boolean approve,
        @RequestParam LocalDate workDate, @RequestParam LocalTime start, @RequestParam LocalTime end,
        @RequestParam String reason, @RequestParam(required = false) Long operatorId, Authentication auth,
        RedirectAttributes flash) {
        try {
            returns.decide(id, actor(auth), approve, workDate, start, end, reason);
            flash.addFlashAttribute("importMessage", "Решение сохранено");
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("importError", ex.getMessage());
        }
        if (operatorId != null)
            flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/shifts";
    }
}
