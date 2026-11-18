package com.karyakina.web;

import com.karyakina.service.SettingsService;
import com.karyakina.domain.SlaClock;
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

    public AdminSettingsController(SettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping
    public String settingsPage(Model model) {
        model.addAttribute("operatorDailyTaskLimit", settingsService.getOperatorDailyTaskLimit());
        model.addAttribute("operatorLimitLookbackDays", settingsService.getOperatorLimitLookbackDays());
        model.addAttribute("slaClock", settingsService.getSlaClock());
        model.addAttribute("slaClocks", SlaClock.values());
        model.addAttribute("stageCompletionDeviationTargetHours", settingsService.getStageCompletionDeviationTargetHours());
        return "admin-settings";
    }

    @PostMapping
    public String updateSettings(@RequestParam int operatorDailyTaskLimit, @RequestParam int operatorLimitLookbackDays,
                                  RedirectAttributes redirectAttributes) {
        try {
            settingsService.setOperatorDailyTaskLimit(operatorDailyTaskLimit);
            settingsService.setOperatorLimitLookbackDays(operatorLimitLookbackDays);
            redirectAttributes.addFlashAttribute("settingsMessage", "Настройки сохранены");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/settings";
    }

    @PostMapping("/sla")
    public String updateSla(@RequestParam SlaClock slaClock,
                                      @RequestParam int stageCompletionDeviationTargetHours,
                                      RedirectAttributes redirectAttributes) {
        try {
            settingsService.setCompletionSla(slaClock, stageCompletionDeviationTargetHours);
            redirectAttributes.addFlashAttribute("settingsMessage", "Настройки SLA сохранены");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/settings";
    }
}
