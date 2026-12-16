package com.karyakina.web;

import com.karyakina.domain.SlaClock;
import com.karyakina.domain.User;
import com.karyakina.dto.CompletionSla;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.OperatorPerformanceService;
import com.karyakina.service.SettingsService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Статистика выполнения заявок и коэффициента операторов.
 * Полную сводную таблицу по всем операторам видит только админ; сам оператор
 * видит только свою карточку с коэффициентом и может раскрыть только свой
 * собственный разбор — доступ на уровне /performance/{id} проверяется в коде,
 * не в SecurityConfig, потому что правило "только свой id" декларативно не выразить.
 */
@Controller
@RequestMapping("/performance")
public class PerformanceController {
    private final OperatorPerformanceService performanceService;
    private final com.karyakina.service.StatisticsChartService charts;
    private final UserRepository userRepository;
    private final SettingsService settings;
    private final com.karyakina.service.OverallSlaService overallSla;
    private final com.karyakina.service.PerformanceAdjustmentService adjustments;

    public PerformanceController(OperatorPerformanceService performanceService, UserRepository userRepository,
        SettingsService settings, com.karyakina.service.PerformanceAdjustmentService adjustments,
        com.karyakina.service.OverallSlaService overallSla,
        com.karyakina.service.StatisticsChartService charts) {
        this.charts = charts;
        this.performanceService = performanceService;
        this.userRepository = userRepository;
        this.settings = settings;
        this.adjustments = adjustments;
        this.overallSla = overallSla;
    }

    @GetMapping
    public String performancePage(
        @RequestParam(required = false) SlaClock clock, Model model, Authentication authentication) {
        var slaOptions = addSlaOptions(model, clock, "/performance");
        model.addAttribute("chartDays", charts.days(currentUser(authentication)));
        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        model.addAttribute("isAdmin", isAdmin);
        model.addAttribute("rankingVisible", isAdmin || settings.isOperatorRankingVisible());

        if (isAdmin) {
            model.addAttribute("overallSla", overallSla.forAdministrator());
            var operators = performanceService.computeAll(slaOptions);
            model.addAttribute("operators", operators);
            model.addAttribute("slaSummary",
                CompletionSla.Summary.of(
                    operators.stream().flatMap(operator -> operator.sla().results().values().stream())));
        } else {
            User me = currentUser(authentication);
            var performance = performanceService.computeFor(me.getId(), slaOptions);
            model.addAttribute("myPerformance", performance);
            model.addAttribute("slaSummary", performance.sla().summary());
        }

        return "performance";
    }

    public record RankingRow(int place, String username, double coefficient, boolean own) {}
    @GetMapping("/ranking")
    public String ranking(Model model, Authentication auth) {
        User viewer = currentUser(auth);
        if (viewer.getRole() != User.Role.ADMIN && !settings.isOperatorRankingVisible())
            throw new org.springframework.security.access.AccessDeniedException(
                "Рейтинг скрыт администратором");
        var scores = performanceService.computeAll(settings.slaSettings(null))
                         .stream()
                         .sorted(java.util.Comparator
                                     .comparingDouble(com.karyakina.dto.OperatorPerformance::coefficient)
                                     .reversed()
                                     .thenComparing(com.karyakina.dto.OperatorPerformance::username))
                         .toList();
        var rows = new java.util.ArrayList<RankingRow>();
        int place = 0;
        Double previous = null;
        for (int i = 0; i < scores.size(); i++) {
            var score = scores.get(i);
            if (previous == null || Double.compare(previous, score.coefficient()) != 0)
                place = i + 1;
            rows.add(new RankingRow(
                place, score.username(), score.coefficient(), score.operatorId().equals(viewer.getId())));
            previous = score.coefficient();
        }
        model.addAttribute("ranking", rows);
        return "operator-ranking";
    }

    @GetMapping("/{operatorId}")
    public String performanceDetail(@PathVariable Long operatorId,
        @RequestParam(required = false) SlaClock clock, Model model, Authentication authentication,
        RedirectAttributes redirectAttributes) {
        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        User me = currentUser(authentication);

        if (!isAdmin && !me.getId().equals(operatorId)) {
            redirectAttributes.addFlashAttribute("importError", "Можно посмотреть только свою статистику");
            return "redirect:/performance";
        }

        try {
            var slaOptions = addSlaOptions(model, clock, "/performance/" + operatorId);
            var detail = performanceService.computeDetail(operatorId, slaOptions);
            model.addAttribute("isAdmin", isAdmin);
            model.addAttribute("performance", detail.performance());
            model.addAttribute("resetUser",userRepository.findById(operatorId).orElseThrow());
            model.addAttribute("tasks", detail.tasks());
            model.addAttribute("slaSummary", detail.performance().sla().summary());
            return "performance-detail";
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
            return "redirect:/performance";
        }
    }

    @org.springframework.web.bind.annotation.PostMapping("/adjustments/{id}/cancel")
    public String cancelAdjustment(
        @PathVariable Long id, @RequestParam String reason, Authentication auth, RedirectAttributes flash) {
        User viewer = currentUser(auth);
        if (viewer.getRole() != User.Role.ADMIN) {
            throw new org.springframework.security.access.AccessDeniedException(
                "Требуется роль администратора");
        }
        try {
            Long operatorId = adjustments.cancel(id, viewer, reason);
            flash.addFlashAttribute("importMessage", "Начисление отменено");
            return "redirect:/performance/" + operatorId;
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("importError", exception.getMessage());
            return "redirect:/performance";
        }
    }

    private SettingsService.SlaSettings addSlaOptions(Model model, SlaClock clock, String path) {
        var options = settings.slaSettings(clock);
        model.addAttribute("slaClock", options.clock());
        model.addAttribute("slaClocks", new SlaClock[] {SlaClock.CALENDAR});
        model.addAttribute("slaPath", path);
        return options;
    }

    private boolean hasRole(Authentication authentication, String role) {
        return authentication != null
            && authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(role));
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
            .orElseThrow(()
                             -> new IllegalStateException(
                                 "Текущий пользователь не найден: " + authentication.getName()));
    }
}
