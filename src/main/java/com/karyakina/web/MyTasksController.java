package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.ImportSummary;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.RecurringPlacementService;
import com.karyakina.service.ScheduleImportService;
import com.karyakina.service.ScheduleService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Locale;

/**
 * "Моё расписание" — личная страница: тут пользователь создаёт заявки и видит
 * свои (активные/завершённые), а оператор видит, что сейчас у него на руках.
 * Общий список (/schedule) — только пул неадресованных задач для "Взять".
 */
@Controller
@RequestMapping("/my-tasks")
public class MyTasksController {

    private final ScheduleService scheduleService;
    private final ScheduleImportService scheduleImportService;
    private final RecurringPlacementService recurringPlacementService;
    private final RecurringTaskDefinitionRepository recurringRepository;
    private final UserRepository userRepository;

    public MyTasksController(ScheduleService scheduleService,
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

    @GetMapping
    public String myTasksPage(@RequestParam(required = false) String q,
                               @RequestParam(required = false) String type,
                               @RequestParam(required = false) Integer priority,
                               @RequestParam(required = false, defaultValue = "active") String tab,
                               @RequestParam(required = false) Long highlight,
                               Model model, Authentication authentication) {
        User me = currentUser(authentication);
        boolean isOperator = hasRole(authentication, "ROLE_OPERATOR");
        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        boolean isUser = hasRole(authentication, "ROLE_USER");

        List<SupportTask> mine = scheduleService.getTasks().stream()
                .filter(task -> isOperator
                        ? (task.getOperator() != null && task.getOperator().getId().equals(me.getId()))
                        : (task.getCreatedBy() != null && task.getCreatedBy().getId().equals(me.getId())))
                .toList();

        // Переход с уведомления на конкретную задачу (highlight) игнорирует текущий
        // фильтр и открывает нужную вкладку — иначе подсвечивать было бы нечего,
        // если задача не проходит по q/type/priority из предыдущего состояния формы.
        boolean highlighting = highlight != null && mine.stream().anyMatch(t -> t.getId().equals(highlight));
        List<SupportTask> filtered = highlighting ? mine : filterMine(mine, q, type, priority);
        if (highlighting) {
            SupportTask target = mine.stream().filter(t -> t.getId().equals(highlight)).findFirst().orElseThrow();
            tab = target.getStatus() == TaskStatus.DONE ? "completed" : "active";
        }

        var active = filtered.stream().filter(t -> t.getStatus() != TaskStatus.DONE).toList();
        var dueSoon = active.stream()
                .filter(t -> t.getStatus() == TaskStatus.ASSIGNED || t.getStatus() == TaskStatus.UNASSIGNED)
                .filter(scheduleService::isDueSoon)
                .sorted(java.util.Comparator.comparing(SupportTask::getCompletionDeadline)
                        .thenComparing(java.util.Comparator.comparingInt(SupportTask::getPriority).reversed())
                        .thenComparing(SupportTask::getId)).toList();
        model.addAttribute("scheduleNow", java.time.LocalDateTime.now());
        model.addAttribute("activeCount", active.size());
        model.addAttribute("dueSoonCount", dueSoon.size());
        model.addAttribute("activeTasks", "due-soon".equals(tab) ? dueSoon : active);
        model.addAttribute("completedTasks", filtered.stream().filter(t -> t.getStatus() == TaskStatus.DONE).toList());
        model.addAttribute("isOperator", isOperator);
        model.addAttribute("isUser", isUser);
        model.addAttribute("isAdmin", isAdmin);
        model.addAttribute("canCreateTasks", isUser || isAdmin);
        model.addAttribute("meId", me.getId());
        model.addAttribute("operators", userRepository.findByRole(User.Role.OPERATOR));
        model.addAttribute("recurringDefinitions", recurringPlacementService.pendingDefinitions(me.getId(), java.time.LocalDateTime.now()));
        model.addAttribute("importedDrafts", scheduleImportService.pending(me.getId()));
        model.addAttribute("plannedRequest", new TaskRequest());
        model.addAttribute("urgentRequest", new TaskRequest());
        model.addAttribute("filterQ", highlighting ? null : q);
        model.addAttribute("filterType", highlighting ? null : type);
        model.addAttribute("filterPriority", highlighting ? null : priority);
        model.addAttribute("activeTab", tab);
        model.addAttribute("highlightId", highlighting ? highlight : null);
        return "my-tasks";
    }

    private List<SupportTask> filterMine(List<SupportTask> mine, String q, String type, Integer priority) {
        String search = (q == null || q.isBlank()) ? null : q.trim().toLowerCase(Locale.ROOT);
        TaskType filterType = (type == null || type.isBlank()) ? null : TaskType.valueOf(type);

        return mine.stream()
                .filter(task -> search == null || task.getTitle().toLowerCase(Locale.ROOT).contains(search))
                .filter(task -> filterType == null || task.getType() == filterType)
                .filter(task -> priority == null || task.getPriority() == priority)
                .toList();
    }

    /**
     * Заявки создаёт пользователь или админ — оператор только выполняет (может
     * назначать админ, см. фидбэк 22.10.2026). Заявка от пользователя (не от
     * админа) уходит на одобрение админу, а не становится активной сразу
     * (день 36) — админ сам себя не одобряет, его создание проходит напрямую.
     */
    @PostMapping("/planned")
    public String addPlanned(@ModelAttribute TaskRequest plannedRequest, Authentication authentication,
                              RedirectAttributes redirectAttributes) {
        try {
            requireCanCreateTasks(authentication);
            boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
            if (plannedRequest.isRecurring()) {
                recurringPlacementService.registerRecurringPlanned(
                        plannedRequest.getTitle(), plannedRequest.durationInMinutes(), plannedRequest.getDepartment(),
                        plannedRequest.getPriority(), plannedRequest.getAddressedToId(), currentUser(authentication).getId(),
                        plannedRequest.getIntervalAmount(), plannedRequest.getRecurrenceUnit(),
                        plannedRequest.durationMonths(), plannedRequest.getStartTime(), plannedRequest.getDescription());
            } else {
                SupportTask task = new SupportTask(plannedRequest.getTitle(),
                        TaskType.PLANNED, plannedRequest.getStartTime(), plannedRequest.durationInMinutes());
            task.setDurationMonths(plannedRequest.durationMonths());
                task.setDepartment(plannedRequest.getDepartment());
                task.setDescription(plannedRequest.getDescription());
                task.setPriority(plannedRequest.getPriority());
                task.setBackdateComment(plannedRequest.getBackdateComment());
                task.setCreatedBy(currentUser(authentication));
                if (isAdmin) {
                    scheduleService.addPlannedTask(task, plannedRequest.getAddressedToId());
                } else {
                    scheduleService.submitPlannedForApproval(task, plannedRequest.getAddressedToId());
                    redirectAttributes.addFlashAttribute("importMessage", "Заявка отправлена на рассмотрение администратору");
                }
            }
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/my-tasks";
    }

    @PostMapping("/urgent")
    public String addUrgent(@ModelAttribute TaskRequest urgentRequest, Authentication authentication,
                             RedirectAttributes redirectAttributes) {
        try {
            requireCanCreateTasks(authentication);
            SupportTask task = new SupportTask(urgentRequest.getTitle(),
                    TaskType.URGENT, urgentRequest.getStartTime(), urgentRequest.durationInMinutes());
            task.setDurationMonths(urgentRequest.durationMonths());
            task.setDepartment(urgentRequest.getDepartment());
            task.setDescription(urgentRequest.getDescription());
            task.setPriority(urgentRequest.getPriority());
            task.setBackdateComment(urgentRequest.getBackdateComment());
            task.setCreatedBy(currentUser(authentication));
            scheduleService.addUrgentTask(task, urgentRequest.getAddressedToId());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:/my-tasks";
    }

    private void requireCanCreateTasks(Authentication authentication) {
        if (!hasRole(authentication, "ROLE_USER") && !hasRole(authentication, "ROLE_ADMIN")) {
            throw new IllegalArgumentException("Создавать заявки может пользователь или администратор, не оператор");
        }
    }

    @PostMapping("/import")
    public String importFile(@RequestParam("file") MultipartFile file, Authentication authentication, RedirectAttributes redirectAttributes) {
        if (file.isEmpty()) {
            redirectAttributes.addFlashAttribute("importError", "Файл не выбран");
            return "redirect:/my-tasks";
        }

        try {
            ImportSummary summary = scheduleImportService.importFile(file, currentUser(authentication));
            redirectAttributes.addFlashAttribute("importMessage",
                    "Импортировано: " + summary.fixedCount() + " плановых, "
                            + summary.recurringCount() + " повторяющихся шаблонов");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }

        return "redirect:/my-tasks";
    }

    @PostMapping("/distribute")
    public String distributeRecurringTasks(Authentication authentication, RedirectAttributes redirectAttributes) {
        User owner = currentUser(authentication);
        int fixed = scheduleImportService.distributeFixed(owner);
        var result = recurringPlacementService.distributeDueRecurringTasks(java.time.LocalDateTime.now(), owner.getId());
        redirectAttributes.addFlashAttribute("importMessage", "В общий список и расписание добавлено задач: " + (fixed + result.placed()));
        if (!result.failures().isEmpty()) {
            redirectAttributes.addFlashAttribute("importError", result.failures().stream()
                    .map(failure -> "«" + failure.title() + "»: " + failure.reason())
                    .collect(java.util.stream.Collectors.joining("; ")));
        }
        return "redirect:/my-tasks";
    }

    private boolean hasRole(Authentication authentication, String role) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(role));
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
