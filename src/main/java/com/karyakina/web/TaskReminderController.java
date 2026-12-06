package com.karyakina.web;

import com.karyakina.repository.UserRepository;
import com.karyakina.service.TaskReminderService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;

@Controller
@RequestMapping("/schedule/{taskId}/reminders")
public class TaskReminderController {
    private final TaskReminderService reminders;
    private final UserRepository users;

    public TaskReminderController(TaskReminderService reminders, UserRepository users) {
        this.reminders = reminders;
        this.users = users;
    }

    @PostMapping
    public String create(@PathVariable Long taskId,
                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dueAt,
                          @RequestParam String message, @RequestParam(required = false) Integer repeatEveryDays,
                          @RequestParam(required = false) String from,
                          Authentication auth, RedirectAttributes flash) {
        try {
            reminders.create(taskId, users.findByUsername(auth.getName()).orElseThrow(), dueAt, message, repeatEveryDays);
            flash.addFlashAttribute("importMessage", "Личное напоминание добавлено");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("importError", exception.getMessage());
        }
        return card(taskId, from, flash);
    }

    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable Long taskId, @PathVariable Long id,
                          @RequestParam(required = false) String from, Authentication auth, RedirectAttributes flash) {
        try {
            reminders.cancel(taskId, id, users.findByUsername(auth.getName()).orElseThrow());
            flash.addFlashAttribute("importMessage", "Напоминание отменено, если ещё не было отправлено");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("importError", exception.getMessage());
        }
        return card(taskId, from, flash);
    }

    private String card(Long id, String from, RedirectAttributes flash) {
        if (TaskReturnLocation.isAllowed(from)) flash.addAttribute("from", from);
        return "redirect:/schedule/" + id + "/edit";
    }
}
