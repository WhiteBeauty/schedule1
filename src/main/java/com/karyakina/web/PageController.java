package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleExportService;
import com.karyakina.service.ScheduleService;
import com.karyakina.service.SettingsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.List;

@Controller
public class PageController {

    private final ScheduleService scheduleService;
    private final SettingsService settingsService;
    private final ScheduleExportService scheduleExportService;
    private final UserRepository userRepository;

    public PageController(ScheduleService scheduleService,
                           SettingsService settingsService,
                           ScheduleExportService scheduleExportService,
                           UserRepository userRepository) {
        this.scheduleService = scheduleService;
        this.settingsService = settingsService;
        this.scheduleExportService = scheduleExportService;
        this.userRepository = userRepository;
    }

    /** Общий список — пул неадресованных срочных заявок, доступных "Взять" любому оператору. */
    @GetMapping({"/", "/schedule"})
    public String schedulePage(@RequestParam(required = false) String type,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                @RequestParam(required = false, defaultValue = "false") boolean onlyBreached,
                                @RequestParam(required = false) Integer priority,
                                @RequestParam(required = false) String department,
                                Model model, Authentication authentication) {
        TaskType filterType = (type == null || type.isBlank()) ? null : TaskType.valueOf(type);
        List<SupportTask> tasks = filterTasks(type, from, to, onlyBreached, priority, department);

        model.addAttribute("tasks", tasks);
        model.addAttribute("filterType", filterType);
        model.addAttribute("filterFrom", from);
        model.addAttribute("filterTo", to);
        model.addAttribute("filterOnlyBreached", onlyBreached);
        model.addAttribute("filterPriority", priority);
        model.addAttribute("filterDepartment", department);

        boolean isOperator = authentication != null
                && authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_OPERATOR"));
        model.addAttribute("isOperator", isOperator);
        if (authentication != null) {
            User me = currentUser(authentication);
            model.addAttribute("meId", me.getId());
            if (isOperator) {
                model.addAttribute("dailyLimit", settingsService.getOperatorDailyTaskLimit());
                model.addAttribute("myTodayCount", scheduleService.countActiveTasksToday(me));
            }
        }

        return "schedule";
    }

    /** Экспорт в .xlsx — тот же отфильтрованный список, что сейчас на экране (те же query-параметры). */
    @GetMapping("/schedule/export")
    public ResponseEntity<byte[]> exportTasks(@RequestParam(required = false) String type,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                               @RequestParam(required = false, defaultValue = "false") boolean onlyBreached,
                                               @RequestParam(required = false) Integer priority,
                                               @RequestParam(required = false) String department) {
        List<SupportTask> tasks = filterTasks(type, from, to, onlyBreached, priority, department);
        byte[] xlsx = scheduleExportService.exportToExcel(tasks);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"schedule-export.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(xlsx);
    }

    private List<SupportTask> filterTasks(String type, LocalDate from, LocalDate to, boolean onlyBreached,
                                           Integer priority, String department) {
        TaskType filterType = (type == null || type.isBlank()) ? null : TaskType.valueOf(type);
        String departmentFilter = (department == null || department.isBlank()) ? null : department.trim();

        return scheduleService.getUnassignedTasks().stream()
                .filter(task -> filterType == null || task.getType() == filterType)
                .filter(task -> from == null || !task.getStartTime().toLocalDate().isBefore(from))
                .filter(task -> to == null || !task.getStartTime().toLocalDate().isAfter(to))
                .filter(task -> !onlyBreached || task.isSlaBreached())
                .filter(task -> priority == null || task.getPriority() == priority)
                .filter(task -> departmentFilter == null
                        || (task.getDepartment() != null
                        && task.getDepartment().toLowerCase().contains(departmentFilter.toLowerCase())))
                .toList();
    }

    /** Ручной запуск автоназначения просроченных срочных (день 38) — обычно это делает планировщик раз в минуту. */
    @PostMapping("/schedule/auto-assign-overdue")
    public String autoAssignOverdue(RedirectAttributes redirectAttributes) {
        int assigned = scheduleService.autoAssignOverdueUrgentTasks();
        redirectAttributes.addFlashAttribute("importMessage",
                assigned > 0 ? "Автоназначено просроченных заявок: " + assigned : "Просроченных заявок нет");
        return "redirect:/schedule";
    }

    @PostMapping("/schedule/{id}/claim")
    public String claimTask(@PathVariable Long id, Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.claimTask(id, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("importMessage", "Заявка взята в работу");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/schedule";
    }

    @GetMapping("/schedule/{id}/edit")
    public String editTaskForm(@PathVariable Long id,
                                @RequestParam(required = false) String from,
                                @RequestParam(required = false) String date,
                                Model model, Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            SupportTask task = scheduleService.getTask(id);

            TaskRequest editRequest = new TaskRequest();
            editRequest.setTitle(task.getTitle());
            editRequest.setDurationMinutes(task.getDurationMinutes());
            editRequest.setStartTime(task.getStartTime());
            editRequest.setDepartment(task.getDepartment());
            editRequest.setPriority(task.getPriority());
            editRequest.setDescription(task.getDescription());

            model.addAttribute("task", task);
            model.addAttribute("editRequest", editRequest);
            model.addAttribute("from", from);
            model.addAttribute("date", date);
            model.addAttribute("returnUrl", returnUrl(from, date));
            model.addAttribute("canComplete", canComplete(task, authentication));
            model.addAttribute("canManage", authentication != null
                    && scheduleService.canEditOrDelete(task, currentUser(authentication).getId()));
            return "edit-task";
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
            return "redirect:/schedule";
        }
    }

    @PostMapping("/schedule/{id}/complete")
    public String completeTask(@PathVariable Long id, Authentication authentication,
                                @RequestParam(required = false) String from,
                                @RequestParam(required = false) String date,
                                RedirectAttributes redirectAttributes) {
        try {
            scheduleService.completeTask(id, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("importMessage", "Заявка завершена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:" + returnUrl(from, date);
    }

    @PostMapping("/schedule/{id}/edit")
    public String editTask(@PathVariable Long id, @ModelAttribute TaskRequest editRequest,
                            @RequestParam(required = false) String from,
                            @RequestParam(required = false) String date,
                            Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.updateTask(id, editRequest.getTitle(), editRequest.getDurationMinutes(),
                    editRequest.getStartTime(), editRequest.getDepartment(), editRequest.getPriority(),
                    editRequest.getDescription(), currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("importMessage", "Задача обновлена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:" + returnUrl(from, date);
    }

    @PostMapping("/schedule/{id}/complexity")
    public String setComplexity(@PathVariable Long id, @RequestParam(required = false) Integer complexity,
                                 @RequestParam(required = false) String from,
                                 @RequestParam(required = false) String date,
                                 Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            if (complexity == null) {
                throw new IllegalArgumentException("Выберите значение сложности");
            }
            scheduleService.setComplexity(id, currentUser(authentication).getId(), complexity);
            redirectAttributes.addFlashAttribute("importMessage", "Сложность обновлена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:" + returnUrl(from, date);
    }

    /** Создатель просит отменить уже взятую заявку — решает админ (день 37). */
    @PostMapping("/schedule/{id}/request-cancellation")
    public String requestCancellation(@PathVariable Long id,
                                       @RequestParam(required = false) String from,
                                       @RequestParam(required = false) String date,
                                       Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.requestCancellation(id, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("importMessage", "Запрос на отмену отправлен администратору");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:" + returnUrl(from, date);
    }

    /** Оператор просит снять с себя заявку, с причиной — решает админ (день 37). */
    @PostMapping("/schedule/{id}/request-decline")
    public String requestDecline(@PathVariable Long id, @RequestParam(required = false) String reason,
                                  @RequestParam(required = false) String from,
                                  @RequestParam(required = false) String date,
                                  Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.requestDecline(id, currentUser(authentication).getId(), reason);
            redirectAttributes.addFlashAttribute("importMessage", "Запрос на отказ отправлен администратору");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:" + returnUrl(from, date);
    }

    @PostMapping("/schedule/{id}/delete")
    public String deleteTask(@PathVariable Long id,
                              @RequestParam(required = false) String from,
                              @RequestParam(required = false) String date,
                              Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            scheduleService.deleteTask(id, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("importMessage", "Задача удалена");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:" + returnUrl(from, date);
    }

    /** Куда вернуться после изменения/удаления задачи — туда же, откуда пришли. */
    static String returnUrl(String from, String date) {
        String dateQuery = (date != null && !date.isBlank()) ? "?date=" + date : "";
        if ("week".equals(from)) {
            return "/schedule/calendar/week" + dateQuery;
        }
        if ("month".equals(from)) {
            return "/schedule/calendar/month" + dateQuery;
        }
        if ("mytasks".equals(from)) {
            return "/my-tasks";
        }
        return "/schedule";
    }

    private boolean canComplete(SupportTask task, Authentication authentication) {
        if (authentication == null || task.getStatus() != TaskStatus.ASSIGNED) {
            return false;
        }
        User me = currentUser(authentication);
        boolean isAssignedOperator = task.getOperator() != null && task.getOperator().getId().equals(me.getId());
        boolean isCreator = task.getCreatedBy() != null && task.getCreatedBy().getId().equals(me.getId());
        return isAssignedOperator || isCreator;
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
