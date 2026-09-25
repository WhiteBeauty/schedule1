package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.dto.TaskRequest;
import com.karyakina.service.ScheduleService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class PageController {

    private final ScheduleService scheduleService;

    public PageController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping({"/", "/schedule"})
    public String schedulePage(Model model) {
        model.addAttribute("tasks", scheduleService.getTasks());
        model.addAttribute("plannedRequest", new TaskRequest());
        model.addAttribute("urgentRequest", new TaskRequest());
        return "schedule";
    }

    @PostMapping("/schedule/planned")
    public String addPlanned(@ModelAttribute TaskRequest plannedRequest) {
        scheduleService.addPlannedTask(new SupportTask(plannedRequest.getTitle(),
                TaskType.PLANNED, plannedRequest.getStartTime(), plannedRequest.getDurationMinutes()));
        return "redirect:/schedule";
    }

    @PostMapping("/schedule/urgent")
    public String addUrgent(@ModelAttribute TaskRequest urgentRequest) {
        scheduleService.addUrgentTask(new SupportTask(urgentRequest.getTitle(),
                TaskType.URGENT, urgentRequest.getStartTime(), urgentRequest.getDurationMinutes()));
        return "redirect:/schedule";
    }
}
