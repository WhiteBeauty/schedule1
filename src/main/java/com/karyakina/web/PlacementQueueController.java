package com.karyakina.web;

import com.karyakina.repository.UserRepository;
import com.karyakina.service.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/placement-queue")
public class PlacementQueueController {
    private final PlacementQueueService queue;
    private final ScheduleImportService imports;
    private final RecurringPlacementService recurrence;
    private final UserRepository users;

    public PlacementQueueController(PlacementQueueService queue, ScheduleImportService imports,
                                    RecurringPlacementService recurrence, UserRepository users) {
        this.queue=queue; this.imports=imports; this.recurrence=recurrence; this.users=users;
    }

    @GetMapping
    public String page(Model model,Authentication auth) {
        var viewer=users.findByUsername(auth.getName()).orElseThrow();
        model.addAttribute("queueAdmin",viewer.getRole()==com.karyakina.domain.User.Role.ADMIN);
        model.addAttribute("planningConflicts",queue.conflictsFor(viewer));
        model.addAttribute("queuedTasks",queue.tasksFor(viewer));
        model.addAttribute("failedDefinitions",queue.definitionsFor(viewer));
        model.addAttribute("failedDrafts",queue.draftsFor(viewer));
        return "placement-queue";
    }

    @PostMapping("/{kind}/{id}/retry")
    public String retry(@PathVariable String kind,@PathVariable Long id,Authentication auth,RedirectAttributes flash) {
        var viewer=users.findByUsername(auth.getName()).orElseThrow();
        try {
            switch(kind) {
                case "orphan" -> queue.recoverOrphan(id,viewer);
                case "task" -> queue.retryTask(id,viewer);
                case "draft" -> imports.retryFixed(id,viewer);
                case "definition" -> recurrence.retryDefinition(id,viewer);
                default -> throw new IllegalArgumentException("Неизвестный вид работы");
            }
            flash.addFlashAttribute("queueMessage","Попытка размещения выполнена. Неразмещённые работы остаются здесь с причиной.");
        } catch(IllegalArgumentException exception) { flash.addFlashAttribute("queueError",exception.getMessage()); }
        return "redirect:/placement-queue";
    }
}
