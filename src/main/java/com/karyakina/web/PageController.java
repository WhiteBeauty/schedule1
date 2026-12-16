package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleExportService;
import com.karyakina.service.ScheduleService;
import java.time.LocalDate;
import java.util.List;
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

@Controller
public class PageController {
    private final ScheduleService scheduleService;
    private final ScheduleExportService scheduleExportService;
    private final UserRepository userRepository;
    private final com.karyakina.service.TaskReminderService reminders;
    private final com.karyakina.service.TaskDuplicateService duplicates;

    private final com.karyakina.service.TaskAttachmentService attachments;
    private final com.karyakina.service.TaskAccessService access;
    private final com.karyakina.service.DailyPlanningService dailyPlanning;

    public PageController(ScheduleService scheduleService, ScheduleExportService scheduleExportService,
        UserRepository userRepository, com.karyakina.service.TaskReminderService reminders,
        com.karyakina.service.TaskDuplicateService duplicates,
        com.karyakina.service.TaskAttachmentService attachments,
        com.karyakina.service.TaskAccessService access,
        com.karyakina.service.DailyPlanningService dailyPlanning) {
        this.scheduleService = scheduleService;
        this.scheduleExportService = scheduleExportService;
        this.userRepository = userRepository;
        this.reminders = reminders;
        this.duplicates = duplicates;
        this.attachments = attachments;
        this.access = access;
        this.dailyPlanning = dailyPlanning;
    }

    /** Общий список — пул неадресованных срочных заявок, доступных "Взять" любому оператору. */
    @GetMapping({"/", "/schedule"})
    public String schedulePage(@RequestParam(required = false) String type,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Integer priority, @RequestParam(required = false) String department,
        @RequestParam(defaultValue = "false") boolean dueSoon, Model model, Authentication authentication) {
        TaskType filterType = (type == null || type.isBlank()) ? null : TaskType.valueOf(type);
        List<SupportTask> tasks =
            filterTasks(type, from, to, priority, department, currentUser(authentication));

        model.addAttribute(
            "tasks", dueSoon ? tasks.stream().filter(scheduleService::isDueSoon).toList() : tasks);
        model.addAttribute("dueSoon", dueSoon);
        model.addAttribute("filterType", filterType);
        model.addAttribute("filterFrom", from);
        model.addAttribute("filterTo", to);
        model.addAttribute("filterPriority", priority);
        model.addAttribute("filterDepartment", department);

        boolean isOperator = authentication != null
            && authentication.getAuthorities().stream().anyMatch(
                a -> a.getAuthority().equals("ROLE_OPERATOR"));
        model.addAttribute("isOperator", isOperator);
        if (authentication != null) {
            User me = currentUser(authentication);
            model.addAttribute("meId", me.getId());
            if (isOperator) {
                model.addAttribute("dailyLimit", scheduleService.effectiveDailyLimit(me));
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
        @RequestParam(required = false) Integer priority, @RequestParam(required = false) String department,
        @RequestParam(defaultValue = "false") boolean dueSoon, Authentication authentication) {
        List<SupportTask> tasks =
            filterTasks(type, from, to, priority, department, currentUser(authentication));
        byte[] xlsx = scheduleExportService.exportToExcel(
            dueSoon ? tasks.stream().filter(scheduleService::isDueSoon).toList() : tasks);

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"schedule-export.xlsx\"")
            .contentType(
                MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(xlsx);
    }

    private List<SupportTask> filterTasks(
        String type, LocalDate from, LocalDate to, Integer priority, String department, User viewer) {
        TaskType filterType = (type == null || type.isBlank()) ? null : TaskType.valueOf(type);
        String departmentFilter = (department == null || department.isBlank()) ? null : department.trim();

        return scheduleService.getUnassignedTasks(viewer)
            .stream()
            .filter(task -> filterType == null || task.getType() == filterType)
            .filter(task -> from == null || !task.getStartTime().toLocalDate().isBefore(from))
            .filter(task -> to == null || !task.getStartTime().toLocalDate().isAfter(to))
            .filter(task -> priority == null || task.getPriority() == priority)
            .filter(task
                -> departmentFilter == null
                    || (task.getDepartment() != null
                        && task.getDepartment().toLowerCase().contains(departmentFilter.toLowerCase())))
            .toList();
    }

    @PostMapping("/schedule/{id}/claim")
    public String claimTask(@PathVariable Long id, Authentication authentication,
        @RequestParam(required = false) String from, @RequestParam(required = false) String date,
        RedirectAttributes redirectAttributes) {
        try {
            scheduleService.claimTask(id, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("importMessage", "Заявка взята в работу");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("importError", e.getMessage());
        }
        return "redirect:" + returnUrl(from, date);
    }

    @GetMapping("/schedule/{id}/edit")
    public String editTaskForm(@PathVariable Long id, @RequestParam(required = false) String from,
        @RequestParam(required = false) String date, Model model, Authentication authentication,
        RedirectAttributes redirectAttributes) {
        try {
            SupportTask task = scheduleService.getTask(id);
            User viewer = currentUser(authentication);
            boolean isAdmin = viewer.getRole() == User.Role.ADMIN;
            boolean isCreator =
                task.getCreatedBy() != null && task.getCreatedBy().getId().equals(viewer.getId());
            boolean isOperator =
                task.getOperator() != null && task.getOperator().getId().equals(viewer.getId());
            boolean isAddressee =
                task.getAddressedTo() != null && task.getAddressedTo().getId().equals(viewer.getId());
            access.requireRead(task, viewer);
            TaskRequest editRequest = new TaskRequest();
            editRequest.setTitle(task.getTitle());
            editRequest.setEstimatedWorkMinutes(task.getEstimatedWorkMinutes());
            editRequest.setCompletionDueAt(task.getCompletionDeadline() == null
                    ? null
                    : task.getCompletionDeadline().truncatedTo(java.time.temporal.ChronoUnit.MINUTES));
            editRequest.setDurationUnit(task.getRequestedDurationUnit());
            switch (task.getRequestedDurationUnit()) {
                case MONTH -> editRequest.setDurationMinutes(task.getDurationMonths());
                case DAY -> editRequest.setDurationMinutes(task.getDurationMinutes()/1440);
                case HOUR -> editRequest.setDurationMinutes(task.getDurationMinutes()/60);
                default -> editRequest.setDurationMinutes(task.getDurationMinutes());
            }
            editRequest.setStartTime(task.getStartTime());
            editRequest.setDepartment(task.getDepartment());
            editRequest.setPriority(task.getPriority());
            editRequest.setDescription(task.getDescription());
            editRequest.setBackdateComment(task.getBackdateComment());

            model.addAttribute("task", task);
        model.addAttribute("personalDeadline",scheduleService.personalDeadlineFor(task.getId()));
            model.addAttribute("startedToday",dailyPlanning.isStartedToday(task));
            model.addAttribute("canStart",task.getStatus()==TaskStatus.ASSIGNED && task.getOperator()!=null && (isAdmin || isOperator));
            model.addAttribute("dailyWorkHistory",dailyPlanning.history(task.getId()));
            model.addAttribute("attachments", attachments.forTask(task,viewer));
            model.addAttribute("duplicateMain", duplicates.mainStatus(task));
            model.addAttribute("canLinkDuplicate", isAdmin && duplicates.canLink(task));
            model.addAttribute("duplicateCandidates", isAdmin ? duplicates.candidates(task) : java.util.List.of());
                    model.addAttribute("linkedDuplicates",
                        isAdmin ? scheduleService.linkedDuplicates(id) : java.util.List.of());
                    model.addAttribute("history", scheduleService.getHistory(id));
                    model.addAttribute("personalReminders", reminders.forTask(task, viewer));
                    model.addAttribute("reminderDeliveryEnabled", reminders.isDeliveryEnabled(viewer));
                    model.addAttribute("canAddReminder", reminders.isActive(task));
                    model.addAttribute("suggestedReminderTime", reminders.suggestedTime());
                    model.addAttribute("reminderZone", reminders.zoneId());
                    model.addAttribute("editRequest", editRequest);
                    model.addAttribute("from", from);
                    model.addAttribute("date", date);
                    model.addAttribute("returnUrl", returnUrl(from, date));
                    model.addAttribute("canPromote", scheduleService.canPromote(task, viewer));
                    model.addAttribute("canComplete", canComplete(task, authentication));
                    model.addAttribute("priorityAccessDenied",
                        viewer.getRole() == User.Role.OPERATOR && task.getStatus() == TaskStatus.UNASSIGNED
                            && task.getPriority() > viewer.getMaxPriority());
                    model.addAttribute("maxPriority", viewer.getMaxPriority());
                    model.addAttribute("absenceWarning", scheduleService.absenceWarning(viewer.getId()));
                    var availability = scheduleService.claimAvailability(task, viewer);
                    model.addAttribute("canClaim", availability.allowed());
                    model.addAttribute("claimUnavailableReason", availability.reason());
                    if (task.getStatus() == TaskStatus.DONE && task.getOperator() != null) {
                        model.addAttribute("qualityReview", scheduleService.qualityReview(id));
                        model.addAttribute("canRequestQualityReview", isCreator || isAdmin);
                        model.addAttribute("canDecideQualityReview", isAdmin);
                    }
                    model.addAttribute("canDecline",
                        viewer.getRole() == User.Role.OPERATOR && isOperator
                            && task.getStatus() == TaskStatus.ASSIGNED);
                    model.addAttribute("canCancel", isCreator && task.getStatus() == TaskStatus.ASSIGNED);
                    model.addAttribute("canSetComplexity",
                        viewer.getRole() == User.Role.OPERATOR && isOperator
                            && (task.getStatus() == TaskStatus.ASSIGNED
                                || task.getStatus() == TaskStatus.DONE));
                    model.addAttribute("canAssign", isAdmin && task.getStatus() == TaskStatus.UNASSIGNED);
                    model.addAttribute("assignmentOperators",
                        isAdmin ? userRepository.findByRole(User.Role.OPERATOR)
                                      .stream()
                                      .filter(operator -> operator.getMaxPriority() >= task.getPriority())
                                      .sorted(java.util.Comparator.comparing(User::getUsername)
                                                  .thenComparing(User::getId))
                                      .toList()
                                : java.util.List.of());
                    model.addAttribute("canManage",
                        authentication != null
                            && scheduleService.canEditOrDelete(task, currentUser(authentication).getId()));
                    return "edit-task";
            }
            catch (IllegalArgumentException e) {
                redirectAttributes.addFlashAttribute("importError", e.getMessage());
                return "redirect:/schedule";
            }
        }

        @
        PostMapping("/schedule/{id}/assign") public String assign(@PathVariable Long id,
            @RequestParam Long operatorId, Authentication auth, @RequestParam(required = false) String from,
            @RequestParam(required = false) String date, RedirectAttributes flash) {
            User admin = currentUser(auth);
            if (admin.getRole() != User.Role.ADMIN)
                throw new org.springframework.security.access.AccessDeniedException(
                    "Требуется роль администратора");
            try {
                scheduleService.assignTask(id, operatorId, admin);
                flash.addFlashAttribute("importMessage", "Заявка назначена оператору");
            } catch (IllegalArgumentException e) {
                flash.addFlashAttribute("importError", e.getMessage());
            }
            if (from != null)
                flash.addAttribute("from", from);
            if (date != null)
                flash.addAttribute("date", date);
            return "redirect:/schedule/" + id + "/edit";
        }

        @PostMapping("/schedule/{id}/promote")
        public String promote(@PathVariable Long id, Authentication authentication,
            @RequestParam(required = false) String from, @RequestParam(required = false) String date,
            RedirectAttributes flash) {
            try {
                scheduleService.promote(id, currentUser(authentication));
                flash.addFlashAttribute("importMessage", "Заявка переведена в срочные");
            } catch (IllegalArgumentException exception) {
                flash.addFlashAttribute("importError", exception.getMessage());
            }
            if (from != null)
                flash.addAttribute("from", from);
            if (date != null)
                flash.addAttribute("date", date);
            return "redirect:/schedule/" + id + "/edit";
        }

        @PostMapping("/schedule/{id}/complete")
        public String completeTask(@PathVariable Long id, Authentication authentication,
            @RequestParam(required = false) String from, @RequestParam(required = false) String date,
            RedirectAttributes redirectAttributes) {
            try {
                scheduleService.completeTask(id, currentUser(authentication).getId());
                redirectAttributes.addFlashAttribute("importMessage", "Заявка завершена");
            } catch (IllegalArgumentException e) {
                redirectAttributes.addFlashAttribute("importError", e.getMessage());
            }
            return "redirect:" + returnUrl(from, date);
        }

        @PostMapping("/schedule/{id}/start-today")
        public String startToday(@PathVariable Long id, @RequestParam(required = false) String from,
            Authentication auth, RedirectAttributes flash) {
            try {
                dailyPlanning.startedToday(id, currentUser(auth));
                flash.addFlashAttribute("importMessage", "Начало работы сегодня отмечено");
            } catch (IllegalArgumentException ex) {
                flash.addFlashAttribute("importError", ex.getMessage());
            }
            return "redirect:/schedule/" + id + "/edit?from="
                + org.springframework.web.util.UriUtils.encodeQueryParam(
                    returnUrl(from, null), java.nio.charset.StandardCharsets.UTF_8);
        }
        @PostMapping("/schedule/{id}/edit")
        public String editTask(@PathVariable Long id, @ModelAttribute TaskRequest editRequest,
            @RequestParam(required = false) String from, @RequestParam(required = false) String date,
            Authentication authentication, RedirectAttributes redirectAttributes) {
            try {
                var due = editRequest.getCompletionDueAt();
                if (due == null && editRequest.getStartTime() != null)
                    due = com.karyakina.service.TaskTiming.relativeDeadline(editRequest.getStartTime(),
                        editRequest.durationInMinutes(), editRequest.durationMonths(),
                        editRequest.getDurationUnit());
                scheduleService.updateTask(id, editRequest.getTitle(), editRequest.durationInMinutes(),
                    editRequest.durationMonths(), editRequest.getStartTime(), editRequest.getDepartment(),
                    editRequest.getPriority(), editRequest.getDescription(), editRequest.getBackdateComment(),
                    currentUser(authentication).getId(), editRequest.getChangeComment(),
                    editRequest.getEstimatedWorkMinutes(), due, editRequest.getDurationUnit());
                redirectAttributes.addFlashAttribute("importMessage", "Задача обновлена");
            } catch (IllegalArgumentException e) {
                redirectAttributes.addFlashAttribute("importError", e.getMessage());
            }
            return "redirect:" + returnUrl(from, date);
        }

        @PostMapping("/schedule/{id}/complexity")
        public String setComplexity(@PathVariable Long id, @RequestParam(required = false) Integer complexity,
            @RequestParam(required = false) String from, @RequestParam(required = false) String date,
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

        /** Создатель отменяет уже взятую заявку — сразу, без одобрения админа (день 46). */
        @PostMapping("/schedule/{id}/cancel")
        public String cancelTask(@PathVariable Long id, @RequestParam(required = false) String from,
            @RequestParam(required = false) String date, Authentication authentication,
            RedirectAttributes redirectAttributes) {
            try {
                scheduleService.cancelTask(id, currentUser(authentication).getId());
                redirectAttributes.addFlashAttribute("importMessage", "Заявка отменена");
            } catch (IllegalArgumentException e) {
                redirectAttributes.addFlashAttribute("importError", e.getMessage());
            }
            return "redirect:" + returnUrl(from, date);
        }

        /** Оператор снимает с себя заявку, с причиной — сразу, без одобрения админа (день 46). */
        @PostMapping("/schedule/{id}/decline")
        public String declineTask(@PathVariable Long id, @RequestParam(required = false) String reason,
            @RequestParam(required = false) String from, @RequestParam(required = false) String date,
            Authentication authentication, RedirectAttributes redirectAttributes) {
            try {
                scheduleService.declineTask(id, currentUser(authentication).getId(), reason);
                redirectAttributes.addFlashAttribute(
                    "importMessage", "Вы отказались от заявки — она снова в общем списке");
            } catch (IllegalArgumentException e) {
                redirectAttributes.addFlashAttribute("importError", e.getMessage());
            }
            return "redirect:" + returnUrl(from, date);
        }

        @PostMapping("/schedule/{id}/delete")
        public String deleteTask(@PathVariable Long id, @RequestParam(required = false) String from,
            @RequestParam(required = false) String date, Authentication authentication,
            RedirectAttributes redirectAttributes) {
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
            if (TaskReturnLocation.isAllowed(from))
                return from;
            String dateQuery = (date != null && !date.isBlank()) ? "?date=" + date : "";
            if ("week".equals(from)) {
                return "/schedule/calendar/week" + dateQuery;
            }
            if ("month".equals(from)) {
                return "/schedule/calendar/month" + dateQuery;
            }
            if ("mytasks-due-soon".equals(from)) {
                return "/my-tasks?tab=due-soon";
            }
            if ("mytasks-completed".equals(from)) {
                return "/my-tasks?tab=completed";
            }
            if ("approvals".equals(from)) {
                return "/admin/approvals";
            }
            if ("declines".equals(from)) {
                return "/admin/approvals/declines";
            }
            if ("performance".equals(from)) {
                return "/performance";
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
            boolean isAssignedOperator =
                task.getOperator() != null && task.getOperator().getId().equals(me.getId());
            boolean isCreator = task.getCreatedBy() != null && task.getCreatedBy().getId().equals(me.getId());
            return isAssignedOperator || isCreator;
        }

        private User currentUser(Authentication authentication) {
            return userRepository.findByUsername(authentication.getName())
                .orElseThrow(()
                                 -> new IllegalStateException(
                                     "Текущий пользователь не найден: " + authentication.getName()));
        }
    }
