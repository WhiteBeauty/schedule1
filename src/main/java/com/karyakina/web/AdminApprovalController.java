package com.karyakina.web;

import com.karyakina.service.ScheduleService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Очередь одобрения заявок, созданных пользователями, не админом (день 36). */
@Controller
@RequestMapping("/admin/approvals")
public class AdminApprovalController {

    private final ScheduleService scheduleService;

    public AdminApprovalController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping
    public String approvalsPage(Model model) {
        model.addAttribute("tasks", scheduleService.getPendingApprovalTasks());
        return "admin-approvals";
    }

    @GetMapping("/declines")
    public String declinesPage(Model model) {
        var declines = scheduleService.getOperatorDeclines();
        model.addAttribute("declines", declines);
        var taskIds = declines.stream().map(com.karyakina.domain.TaskHistory::getTaskId).distinct().toList();
        model.addAttribute("availableTaskIds", scheduleService.findExistingTaskIds(taskIds));
        model.addAttribute("taskNumbers", scheduleService.taskNumbers(taskIds));
        return "admin-declines";
    }

    @PostMapping("/{id}/approve")
    public String approve(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.approveTask(id);
            redirectAttributes.addFlashAttribute("settingsMessage", "Заявка одобрена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/approvals";
    }

    @PostMapping("/{id}/reject")
    public String reject(@PathVariable Long id, @RequestParam String comment, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.rejectTask(id, comment);
            redirectAttributes.addFlashAttribute("settingsMessage", "Заявка отклонена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/approvals";
    }
}
