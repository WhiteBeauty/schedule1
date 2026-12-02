package com.karyakina.web;

import com.karyakina.repository.UserRepository;
import com.karyakina.service.TaskReworkService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;

@Controller
public class TaskReworkController {
    private final TaskReworkService rework;
    private final UserRepository users;

    public TaskReworkController(TaskReworkService rework, UserRepository users) {
        this.rework = rework;
        this.users = users;
    }

    @PostMapping("/admin/tasks/{id}/rework")
    public String rework(@PathVariable Long id, @RequestParam String reason,
                          @RequestParam TaskReworkService.Destination destination,
                          @RequestParam TaskReworkService.DeadlineMode deadlineMode,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime newDeadline,
                          @RequestParam(required = false) String from, Authentication auth, RedirectAttributes flash) {
        try {
            rework.reopen(id, users.findByUsername(auth.getName()).orElseThrow(), reason, destination, deadlineMode, newDeadline);
            flash.addFlashAttribute("importMessage", "Заявка отправлена на переделку");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("importError", exception.getMessage());
        }
        flash.addAttribute("from", TaskReturnLocation.isAllowed(from) ? from : "/performance");
        return "redirect:/schedule/" + id + "/edit";
    }
}
