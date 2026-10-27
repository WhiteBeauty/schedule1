package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.OperatorPerformanceService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * "Статистика" — отдельная вкладка (не путать с /dashboard — там еженедельный
 * SLA-срез): кто сколько сделал и с каким коэффициентом за всё время (день 46).
 * Полную сводную таблицу по всем операторам видит только админ; сам оператор
 * видит только свою карточку с коэффициентом и может раскрыть только свой
 * собственный разбор — доступ на уровне /performance/{id} проверяется в коде,
 * не в SecurityConfig, потому что правило "только свой id" декларативно не выразить.
 */
@Controller
@RequestMapping("/performance")
public class PerformanceController {

    private final OperatorPerformanceService performanceService;
    private final UserRepository userRepository;

    public PerformanceController(OperatorPerformanceService performanceService, UserRepository userRepository) {
        this.performanceService = performanceService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String performancePage(Model model, Authentication authentication) {
        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        model.addAttribute("isAdmin", isAdmin);

        if (isAdmin) {
            model.addAttribute("operators", performanceService.computeAll());
        } else {
            User me = currentUser(authentication);
            model.addAttribute("myPerformance", performanceService.computeFor(me.getId()));
        }

        return "performance";
    }

    @GetMapping("/{operatorId}")
    public String performanceDetail(@PathVariable Long operatorId, Model model,
                                     Authentication authentication, RedirectAttributes redirectAttributes) {
        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        User me = currentUser(authentication);

        if (!isAdmin && !me.getId().equals(operatorId)) {
            redirectAttributes.addFlashAttribute("importError", "Можно посмотреть только свою статистику");
            return "redirect:/performance";
        }

        try {
            model.addAttribute("performance", performanceService.computeFor(operatorId));
            model.addAttribute("tasks", performanceService.completedTasksFor(operatorId));
            return "performance-detail";
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
            return "redirect:/performance";
        }
    }

    private boolean hasRole(Authentication authentication, String role) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(role));
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
