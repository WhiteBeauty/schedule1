package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.ImportSummary;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.RecurringPlacementService;
import com.karyakina.service.ScheduleImportService;
import com.karyakina.service.ScheduleService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@Controller
public class PageController {

    private final ScheduleService scheduleService;
    private final ScheduleImportService scheduleImportService;
    private final RecurringPlacementService recurringPlacementService;
    private final RecurringTaskDefinitionRepository recurringRepository;
    private final UserRepository userRepository;

    public PageController(ScheduleService scheduleService,
                           ScheduleImportService scheduleImportService,
                           RecurringPlacementService recurringPlacementService,
                           RecurringTaskDefinitionRepository recurringRepository,
                           UserRepository userRepository) {
        this.scheduleService = scheduleService;
        this.scheduleImportService = scheduleImportService;
        this.recurringPlacementService = recurringPlacementService;
        this.recurringRepository = recurringRepository;
        this.userRepository = userRepository;
    }

    @GetMapping({"/", "/schedule"})
    public String schedulePage(@RequestParam(required = false) String type,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                @RequestParam(required = false, defaultValue = "false") boolean onlyBreached,
                                Model model) {
        TaskType filterType = (type == null || type.isBlank()) ? null : TaskType.valueOf(type);

        List<SupportTask> tasks = scheduleService.getTasks().stream()
                .filter(task -> filterType == null || task.getType() == filterType)
                .filter(task -> from == null || !task.getStartTime().toLocalDate().isBefore(from))
                .filter(task -> to == null || !task.getStartTime().toLocalDate().isAfter(to))
                .filter(task -> !onlyBreached || task.isSlaBreached())
                .toList();

        model.addAttribute("tasks", tasks);
        model.addAttribute("filterType", filterType);
        model.addAttribute("filterFrom", from);
        model.addAttribute("filterTo", to);
        model.addAttribute("filterOnlyBreached", onlyBreached);
        model.addAttribute("recurringDefinitions", recurringRepository.findAll());
        model.addAttribute("operators", userRepository.findByRole(User.Role.OPERATOR));
        model.addAttribute("plannedRequest", new TaskRequest());
        model.addAttribute("urgentRequest", new TaskRequest());
        return "schedule";
    }

    @PostMapping("/schedule/planned")
    public String addPlanned(@ModelAttribute TaskRequest plannedRequest, Principal principal,
                              RedirectAttributes redirectAttributes) {
        try {
            SupportTask task = new SupportTask(plannedRequest.getTitle(),
                    TaskType.PLANNED, plannedRequest.getStartTime(), plannedRequest.getDurationMinutes());
            task.setDepartment(plannedRequest.getDepartment());
            task.setPriority(plannedRequest.getPriority());
            task.setCreatedBy(currentUser(principal));
            scheduleService.addPlannedTask(task, plannedRequest.getAddressedToId());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/schedule";
    }

    @PostMapping("/schedule/urgent")
    public String addUrgent(@ModelAttribute TaskRequest urgentRequest, Principal principal,
                             RedirectAttributes redirectAttributes) {
        try {
            SupportTask task = new SupportTask(urgentRequest.getTitle(),
                    TaskType.URGENT, urgentRequest.getStartTime(), urgentRequest.getDurationMinutes());
            task.setDepartment(urgentRequest.getDepartment());
            task.setPriority(urgentRequest.getPriority());
            task.setCreatedBy(currentUser(principal));
            scheduleService.addUrgentTask(task, urgentRequest.getAddressedToId());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/schedule";
    }

    @PostMapping("/schedule/import")
    public String importFile(@RequestParam("file") MultipartFile file, RedirectAttributes redirectAttributes) {
        if (file.isEmpty()) {
            redirectAttributes.addFlashAttribute("importError", "Файл не выбран");
            return "redirect:/schedule";
        }

        try {
            ImportSummary summary = scheduleImportService.importFile(file);
            redirectAttributes.addFlashAttribute("importMessage",
                    "Импортировано: " + summary.fixedCount() + " плановых, "
                            + summary.recurringCount() + " повторяющихся шаблонов");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }

        return "redirect:/schedule";
    }

    @PostMapping("/schedule/distribute")
    public String distributeRecurringTasks(RedirectAttributes redirectAttributes) {
        int placed = recurringPlacementService.placeDueRecurringTasks();
        redirectAttributes.addFlashAttribute("importMessage", "Распределено задач: " + placed);
        return "redirect:/schedule";
    }

    @GetMapping("/schedule/{id}/edit")
    public String editTaskForm(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        try {
            SupportTask task = scheduleService.getTask(id);

            TaskRequest editRequest = new TaskRequest();
            editRequest.setTitle(task.getTitle());
            editRequest.setDurationMinutes(task.getDurationMinutes());
            editRequest.setStartTime(task.getStartTime());
            editRequest.setDepartment(task.getDepartment());
            editRequest.setPriority(task.getPriority());

            model.addAttribute("task", task);
            model.addAttribute("editRequest", editRequest);
            return "edit-task";
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
            return "redirect:/schedule";
        }
    }

    @PostMapping("/schedule/{id}/edit")
    public String editTask(@PathVariable Long id, @ModelAttribute TaskRequest editRequest,
                            RedirectAttributes redirectAttributes) {
        try {
            scheduleService.updateTask(id, editRequest.getTitle(), editRequest.getDurationMinutes(),
                    editRequest.getStartTime(), editRequest.getDepartment(), editRequest.getPriority());
            redirectAttributes.addFlashAttribute("importMessage", "Задача обновлена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/schedule";
    }

    @PostMapping("/schedule/{id}/delete")
    public String deleteTask(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.deleteTask(id);
            redirectAttributes.addFlashAttribute("importMessage", "Задача удалена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/schedule";
    }

    private User currentUser(Principal principal) {
        return userRepository.findByUsername(principal.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + principal.getName()));
    }
}
