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
import com.karyakina.service.TaskCreationService;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Locale;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * "Моё расписание" — личная страница: тут пользователь создаёт заявки и видит
 * свои (активные/завершённые), а оператор видит, что сейчас у него на руках.
 * Общий список (/schedule) — только пул неадресованных задач для "Взять".
 */
@Controller
@RequestMapping("/my-tasks")
public class MyTasksController {
    private final java.time.Clock clock;
    private final com.karyakina.repository.ProblemTemplateRepository problemTemplates;
    private final ScheduleService scheduleService;
    private final TaskCreationService taskCreation;
    private final com.karyakina.service.TaskCarryoverService carryover;
    private final com.karyakina.service.WebTaskSubmissionService submission;
    private final com.karyakina.service.TaskAttachmentService attachments;
    private final ScheduleImportService scheduleImportService;
    private final RecurringPlacementService recurringPlacementService;
    private final RecurringTaskDefinitionRepository recurringRepository;
    private final UserRepository userRepository;

    public MyTasksController(ScheduleService scheduleService, ScheduleImportService scheduleImportService,
        RecurringPlacementService recurringPlacementService,
        RecurringTaskDefinitionRepository recurringRepository, UserRepository userRepository,
        TaskCreationService taskCreation, com.karyakina.service.WebTaskSubmissionService submission,
        com.karyakina.service.TaskAttachmentService attachments,
        com.karyakina.service.TaskCarryoverService carryover, java.time.Clock clock,
        com.karyakina.repository.ProblemTemplateRepository problemTemplates) {
        this.problemTemplates = problemTemplates;
        this.clock = clock;
        this.scheduleService = scheduleService;
        this.taskCreation = taskCreation;
        this.submission = submission;
        this.attachments = attachments;
        this.carryover = carryover;
        this.scheduleImportService = scheduleImportService;
        this.recurringPlacementService = recurringPlacementService;
        this.recurringRepository = recurringRepository;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String myTasksPage(@RequestParam(required = false) String q,
        @RequestParam(required = false) String type, @RequestParam(required = false) Integer priority,
        @RequestParam(required = false, defaultValue = "active") String tab,
        @RequestParam(required = false) Long highlight, @RequestParam(defaultValue = "all") String period,
        Model model, Authentication authentication) {
        carryover.carryOver();
        User me = currentUser(authentication);
        boolean isOperator = hasRole(authentication, "ROLE_OPERATOR");
        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        boolean isUser = hasRole(authentication, "ROLE_USER");

        List<SupportTask> mine =
            scheduleService.getTasks()
                .stream()
                .filter(task
                    -> isOperator
                        ? (task.getOperator() != null && task.getOperator().getId().equals(me.getId()))
                        : (task.getCreatedBy() != null && task.getCreatedBy().getId().equals(me.getId())))
                .toList();

        // Переход с уведомления на конкретную задачу (highlight) игнорирует текущий
        // фильтр и открывает нужную вкладку — иначе подсвечивать было бы нечего,
        // если задача не проходит по q/type/priority из предыдущего состояния формы.
        boolean highlighting = highlight != null && mine.stream().anyMatch(t -> t.getId().equals(highlight));
        List<SupportTask> filtered = highlighting ? mine : filterMine(mine, q, type, priority);
        if (highlighting) {
            SupportTask target =
                mine.stream().filter(t -> t.getId().equals(highlight)).findFirst().orElseThrow();
            tab = target.getStatus() == TaskStatus.DONE      ? "completed"
                : target.getStatus() == TaskStatus.DUPLICATE ? "duplicates"
                                                             : "active";
        }

        var active = filtered.stream()
                         .filter(t
                             -> t.getStatus() != TaskStatus.DONE && t.getStatus() != TaskStatus.DUPLICATE
                                 && t.getStatus() != TaskStatus.PLACEMENT_PENDING)
                         .toList();
        model.addAttribute(
            "duplicateTasks", filtered.stream().filter(t -> t.getStatus() == TaskStatus.DUPLICATE).toList());
        var dueSoon =
            active.stream()
                .filter(t -> t.getStatus() == TaskStatus.ASSIGNED || t.getStatus() == TaskStatus.UNASSIGNED)
                .filter(scheduleService::isDueSoon)
                .sorted(
                    java.util.Comparator.comparing(SupportTask::getCompletionDeadline)
                        .thenComparing(java.util.Comparator.comparingInt(SupportTask::getPriority).reversed())
                        .thenComparing(SupportTask::getId))
                .toList();
        model.addAttribute("scheduleNow", java.time.LocalDateTime.now());
        model.addAttribute("activeCount", active.size());
        model.addAttribute("dueSoonCount", dueSoon.size());
        model.addAttribute("activeTasks", "due-soon".equals(tab) ? dueSoon : active);
        var today = java.time.LocalDate.now(clock);
        var periodStart = switch (period) {
            case "week" -> today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            case "month" -> today.withDayOfMonth(1);
            case "year" -> today.withDayOfYear(1);
            default -> null;
        };
        var periodEnd = switch (period) {
            case "week" -> periodStart.plusWeeks(1);
            case "month" -> periodStart.plusMonths(1);
            case "year" -> periodStart.plusYears(1);
            default -> null;
        };
        model.addAttribute("completedPeriod", periodStart == null ? "all" : period);
                model.addAttribute("completedTasks",
                    filtered.stream()
                        .filter(t -> t.getStatus() == TaskStatus.DONE)
                        .filter(t
                            -> periodStart == null
                                || t.getCompletedAt() != null
                                    && !t.getCompletedAt().toLocalDate().isBefore(periodStart)
                                    && t.getCompletedAt().toLocalDate().isBefore(periodEnd))
                        .sorted(java.util.Comparator.comparing(SupportTask::getCompletedAt,
                            java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                        .toList());
                model.addAttribute("isOperator", isOperator);
                model.addAttribute("isUser", isUser);
                model.addAttribute("isAdmin", isAdmin);
                model.addAttribute("canCreateTasks", isUser || isAdmin);
                model.addAttribute(
                    "problemTemplates", problemTemplates.findAllByActiveTrueOrderByTitleAscIdAsc());
                model.addAttribute("meId", me.getId());
                model.addAttribute("operators", userRepository.findByRole(User.Role.OPERATOR));
                model.addAttribute("recurringDefinitions",
                    recurringPlacementService.pendingDefinitions(me.getId(), java.time.LocalDateTime.now()));
                model.addAttribute("importedDrafts", scheduleImportService.pending(me.getId()));
                if (!model.containsAttribute("plannedRequest"))
                    model.addAttribute("plannedRequest", new TaskRequest());
                if (!model.containsAttribute("urgentRequest"))
                    model.addAttribute("urgentRequest", new TaskRequest());
                model.addAttribute("plannedSubmissionId", java.util.UUID.randomUUID().toString());
                model.addAttribute("urgentSubmissionId", java.util.UUID.randomUUID().toString());
                model.addAttribute("filterQ", highlighting ? null : q);
                model.addAttribute("filterType", highlighting ? null : type);
                model.addAttribute("filterPriority", highlighting ? null : priority);
                model.addAttribute("activeTab", tab);
                model.addAttribute("highlightId", highlighting ? highlight : null);
                return "my-tasks";
        }

        private List<SupportTask> filterMine(
            List<SupportTask> mine, String q, String type, Integer priority) {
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
        public String addPlanned(@ModelAttribute("plannedRequest") TaskRequest request, BindingResult binding,
            @RequestParam(required = false) String requestId, Authentication auth, HttpSession session,
            RedirectAttributes flash) {
            try {
                requireCanCreateTasks(auth);
                if (binding.hasErrors()) {
                    attachments.stage(request, currentUser(auth));
                    throw new IllegalArgumentException(
                        "Проверьте длительность, даты и выбранные значения. Заполненные поля и принятые вложения сохранены.");
                }
                User author = currentUser(auth);
                String message = TaskSubmissionGuard.execute(session, author.getId(), "planned", requestId,
                    request, () -> submission.create(request, TaskType.PLANNED, author));
                creationSucceeded(flash, "planned", message);
            } catch (IllegalArgumentException exception) {
                preserveDraft(flash, "planned", request, binding, exception.getMessage());
                if (exception instanceof TaskSubmissionGuard.ReusedFormException)
                    flash.addFlashAttribute("renewSubmissionKind", "planned");
            }
            return "redirect:/my-tasks";
        }

        @PostMapping("/urgent")
        public String addUrgent(@ModelAttribute("urgentRequest") TaskRequest request, BindingResult binding,
            @RequestParam(required = false) String requestId, Authentication auth, HttpSession session,
            RedirectAttributes flash) {
            try {
                requireCanCreateTasks(auth);
                if (binding.hasErrors()) {
                    attachments.stage(request, currentUser(auth));
                    throw new IllegalArgumentException(
                        "Проверьте длительность, даты и выбранные значения. Заполненные поля и принятые вложения сохранены.");
                }
                User author = currentUser(auth);
                String message = TaskSubmissionGuard.execute(session, author.getId(), "urgent", requestId,
                    request, () -> submission.create(request, TaskType.URGENT, author));
                creationSucceeded(flash, "urgent", message);
            } catch (IllegalArgumentException exception) {
                preserveDraft(flash, "urgent", request, binding, exception.getMessage());
                if (exception instanceof TaskSubmissionGuard.ReusedFormException)
                    flash.addFlashAttribute("renewSubmissionKind", "urgent");
            }
            return "redirect:/my-tasks";
        }

        private void creationSucceeded(RedirectAttributes flash, String kind, String message) {
            flash.addFlashAttribute("importMessage", message);
            flash.addFlashAttribute("createdKind", kind);
        }

        private void preserveDraft(
            RedirectAttributes flash, String kind, TaskRequest request, BindingResult binding, String error) {
            String modelName = kind + "Request";
            flash.addFlashAttribute(modelName, request);
            flash.addFlashAttribute(BindingResult.MODEL_KEY_PREFIX + modelName, binding);
            flash.addFlashAttribute("draftKind", kind);
            flash.addFlashAttribute("importError", error);
        }

        private void requireCanCreateTasks(Authentication authentication) {
            if (!hasRole(authentication, "ROLE_USER") && !hasRole(authentication, "ROLE_ADMIN")) {
                throw new IllegalArgumentException(
                    "Создавать заявки может пользователь или администратор, не оператор");
            }
        }

        @GetMapping("/attachment-drafts")
        @org.springframework.web.bind.annotation.ResponseBody
        public org.springframework.http.ResponseEntity<?> attachmentDrafts(
            @RequestParam List<String> ids, Authentication auth) {
            try {
                var rows = attachments.drafts(ids, currentUser(auth))
                               .stream()
                               .map(file
                                   -> java.util.Map.of("id", file.getId(), "filename", file.getFilename(),
                                       "size", file.getSize()))
                               .toList();
                return org.springframework.http.ResponseEntity.ok(rows);
            } catch (IllegalArgumentException exception) {
                return org.springframework.http.ResponseEntity.badRequest().body(
                    java.util.Map.of("message", exception.getMessage()));
            }
        }

        @GetMapping("/import-example.csv")
        public org.springframework.http.ResponseEntity<byte[]> importExample(Authentication auth) {
            if (currentUser(auth).getRole() == User.Role.OPERATOR) {
                throw new org.springframework.security.access.AccessDeniedException(
                    "Импорт доступен автору заявок и администратору");
            }
            String date = java.time.LocalDate.now().plusDays(1).atTime(9, 0).format(
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
            String csv = "type,title,duration_minutes,date,interval_months\n"
                + "FIXED,Проверка компьютера,30," + date + ",\n"
                + "RECURRING,Ежемесячная профилактика,60,,1\n";
            return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=import-example.csv")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        @PostMapping("/import")
        public String importFile(@RequestParam("file") MultipartFile file, Authentication authentication,
            RedirectAttributes redirectAttributes) {
            if (file.isEmpty()) {
                redirectAttributes.addFlashAttribute("importError", "Файл не выбран");
                return "redirect:/my-tasks";
            }

            try {
                requireCanCreateTasks(authentication);
                ImportSummary summary = scheduleImportService.importFile(file, currentUser(authentication));
                redirectAttributes.addFlashAttribute("importMessage",
                    "Импортировано: " + summary.fixedCount() + " плановых, " + summary.recurringCount()
                        + " повторяющихся шаблонов");
            } catch (IllegalArgumentException e) {
                redirectAttributes.addFlashAttribute("importError", e.getMessage());
            }

            return "redirect:/my-tasks";
        }

        @PostMapping("/distribute")
        public String distributeRecurringTasks(
            Authentication authentication, RedirectAttributes redirectAttributes) {
            if (!hasRole(authentication, "ROLE_USER") && !hasRole(authentication, "ROLE_ADMIN")) {
                throw new org.springframework.security.access.AccessDeniedException(
                    "Распределение импорта недоступно оператору");
            }
            User owner = currentUser(authentication);
            int fixed = scheduleImportService.distributeFixed(owner);
            var result = recurringPlacementService.distributeDueRecurringTasks(
                java.time.LocalDateTime.now(), owner.getId());
            redirectAttributes.addFlashAttribute(
                "importMessage", "В общий список и расписание добавлено задач: " + (fixed + result.placed()));
            if (!result.failures().isEmpty()) {
                redirectAttributes.addFlashAttribute("importError",
                    result.failures()
                        .stream()
                        .map(failure -> "«" + failure.title() + "»: " + failure.reason())
                        .collect(java.util.stream.Collectors.joining("; ")));
            }
            return "redirect:/my-tasks";
        }

        private boolean hasRole(Authentication authentication, String role) {
            return authentication != null
                && authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(role));
        }

        private User currentUser(Authentication authentication) {
            return userRepository.findByUsername(authentication.getName())
                .orElseThrow(()
                                 -> new IllegalStateException(
                                     "Текущий пользователь не найден: " + authentication.getName()));
        }
    }
