package com.karyakina.web;

import com.karyakina.repository.UserRepository;
import com.karyakina.service.TaskDuplicateService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class TaskDuplicateController {
    private final TaskDuplicateService duplicates;
    private final UserRepository users;

    public TaskDuplicateController(TaskDuplicateService duplicates, UserRepository users) {
        this.duplicates = duplicates;
        this.users = users;
    }

    @PostMapping("/admin/tasks/{id}/duplicate")
    public String link(@PathVariable Long id, @RequestParam Long mainId, @RequestParam String reason,
        @RequestParam(required = false) String from,
        @RequestParam(defaultValue = "false") boolean confirmMain, Authentication auth,
        RedirectAttributes flash) {
        try {
            if (!confirmMain)
                throw new IllegalArgumentException("Подтвердите, какая заявка основная, а какая дубль");
            duplicates.link(id, mainId, users.findByUsername(auth.getName()).orElseThrow().getId(), reason);
            flash.addFlashAttribute(
                "importMessage", "Дубль связан с основной заявкой и убран из рабочей очереди");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("importError", exception.getMessage());
        }
        flash.addAttribute("from", TaskReturnLocation.isAllowed(from) ? from : "/schedule");
        return "redirect:/schedule/" + id + "/edit";
    }
}
