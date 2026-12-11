package com.karyakina.web;

import com.karyakina.domain.SlaClock;
import com.karyakina.service.SettingsService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/settings")
public class AdminSettingsController {
    private final SettingsService settingsService;
    private final com.karyakina.service.PerformanceAdjustmentService adjustments;

    public AdminSettingsController(
        SettingsService settingsService, com.karyakina.service.PerformanceAdjustmentService adjustments) {
        this.settingsService = settingsService;
        this.adjustments = adjustments;
    }

    @GetMapping
    public String settingsPage(Model model) {
        model.addAttribute("operatorDailyTaskLimit", settingsService.getOperatorDailyTaskLimit());
        model.addAttribute("operatorLimitLookbackDays", settingsService.getOperatorLimitLookbackDays());
        model.addAttribute("defaultWorkMinutes", settingsService.getDefaultWorkMinutes());
        model.addAttribute("qualityWaitDays", settingsService.getQualityWaitDays());
        model.addAttribute("rankingVisible", settingsService.isOperatorRankingVisible());
        model.addAttribute("slaClock", settingsService.getSlaClock());
        model.addAttribute("slaClocks", SlaClock.values());
        return "admin-settings";
    }

    @PostMapping
    public String updateSettings(@RequestParam int operatorDailyTaskLimit,
        @RequestParam int operatorLimitLookbackDays, RedirectAttributes redirectAttributes) {
        try {
            settingsService.setOperatorDailyTaskLimit(operatorDailyTaskLimit);
            settingsService.setOperatorLimitLookbackDays(operatorLimitLookbackDays);
            redirectAttributes.addFlashAttribute("settingsMessage", "Настройки сохранены");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/settings";
    }

    @PostMapping("/planning")
    public String planning(@RequestParam int defaultWorkMinutes, @RequestParam int qualityWaitDays,
        @RequestParam(defaultValue = "false") boolean rankingVisible, RedirectAttributes flash) {
        try {
            settingsService.setPlanningOptions(defaultWorkMinutes, qualityWaitDays, rankingVisible);
            adjustments.refreshAll();
            flash.addFlashAttribute("settingsMessage", "Настройки сохранены");
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("settingsError", ex.getMessage());
        }
        return "redirect:/admin/settings";
    }
    @PostMapping("/sla")
    public String updateSla(@RequestParam SlaClock slaClock, RedirectAttributes redirectAttributes) {
        try {
            settingsService.setCompletionSla(slaClock);
            redirectAttributes.addFlashAttribute("settingsMessage", "Настройки SLA сохранены");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/settings";
    }
}
