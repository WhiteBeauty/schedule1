package com.karyakina.web;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.PerformanceEvidenceService;
import com.karyakina.service.ScheduleService;
import java.time.LocalDate;
import java.time.LocalTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class PerformanceEvidenceController {
    private final PerformanceEvidenceService evidence;
    private final ScheduleService schedule;
    private final com.karyakina.service.AbsenceReturnService returns;
    private final com.karyakina.service.ShiftQueryService shiftQuery;
    private final UserRepository users;
    private final java.time.Clock clock;
    private final com.karyakina.service.OperatorAbsenceService absences;

    public PerformanceEvidenceController(PerformanceEvidenceService evidence, ScheduleService schedule,
        UserRepository users, java.time.Clock clock, com.karyakina.service.OperatorAbsenceService absences,
        com.karyakina.service.ShiftQueryService shiftQuery,
        com.karyakina.service.AbsenceReturnService returns) {
        this.evidence = evidence;
        this.schedule = schedule;
        this.users = users;
        this.clock = clock;
        this.absences = absences;
        this.shiftQuery = shiftQuery;
        this.returns = returns;
    }

    @GetMapping("/admin/performance-inputs")
    public String inputs(@RequestParam(required = false) Long operatorId, Model model) {
        var operators =
            users.findByRole(User.Role.OPERATOR)
                .stream()
                .sorted(java.util.Comparator.comparing(User::getUsername).thenComparing(User::getId))
                .toList();
        User selected = operatorId == null
            ? operators.stream().findFirst().orElse(null)
            : operators.stream().filter(user -> operatorId.equals(user.getId())).findFirst().orElse(null);
        model.addAttribute("operators", operators);
        model.addAttribute("selected", selected);

        var pendingReviews = evidence.pendingReviews();
        model.addAttribute("pendingReviews", pendingReviews);
        model.addAttribute("availableReviewTaskIds",
            schedule.findExistingTaskIds(
                pendingReviews.stream().map(com.karyakina.domain.TaskQualityReview::getTaskId).toList()));
        var taskIds = pendingReviews.stream().map(com.karyakina.domain.TaskQualityReview::getTaskId).toList();
        model.addAttribute("taskNumbers", schedule.taskNumbers(taskIds));
        model.addAttribute(
            "absenceWarning", selected != null ? schedule.absenceWarning(selected.getId()) : null);
        model.addAttribute("freeTasks", schedule.getUnassignedTasks());
        return "admin-performance-inputs";
    }

    @GetMapping("/admin/shifts")
    public String shifts(@RequestParam(required = false) Long operatorId,
        @RequestParam(required = false) String q, @RequestParam(required = false) OperatorShift.Status status,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "desc") String order, Model model) {
        var operators =
            users.findByRole(User.Role.OPERATOR)
                .stream()
                .sorted(java.util.Comparator.comparing(User::getUsername).thenComparing(User::getId))
                .toList();
        User selected = operatorId == null
            ? operators.stream().findFirst().orElse(null)
            : operators.stream().filter(user -> operatorId.equals(user.getId())).findFirst().orElse(null);
        model.addAttribute("operators", operators);
        model.addAttribute("selected", selected);
        model.addAttribute("shiftStatuses", OperatorShift.Status.values());
        addShiftList(model, selected != null ? selected.getId() : null, q, status, from, to, order, false);
        model.addAttribute(
            "absenceWarning", selected != null ? schedule.absenceWarning(selected.getId()) : null);
        model.addAttribute("today", LocalDate.now(clock));
        model.addAttribute("returnRequests", returns.pending());
        model.addAttribute("returnAdmin", true);
        return "admin-shifts";
    }

    @GetMapping("/my-shifts")
    public String myShifts(@RequestParam(required = false) String q,
        @RequestParam(required = false) OperatorShift.Status status,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "desc") String order, Model model, Authentication auth) {
        User me = currentUser(auth);
        if (me.getRole() != User.Role.OPERATOR)
            throw new org.springframework.security.access.AccessDeniedException("Доступно оператору");
        model.addAttribute("returnRequests", returns.own(me.getId()));
        model.addAttribute("returnAdmin", false);
        model.addAttribute("today", LocalDate.now(clock));
        model.addAttribute("canReturnFromAbsence",
            shiftQuery.search(me.getId(), null, null, LocalDate.now(clock), LocalDate.now(clock), "asc")
                .rows()
                .stream()
                .anyMatch(shift
                    -> shift.getStatus() == OperatorShift.Status.VACATION
                        || shift.getStatus() == OperatorShift.Status.SICK));
        model.addAttribute("selected", me);
        model.addAttribute("shiftStatuses", OperatorShift.Status.values());
        addShiftList(model, me.getId(), q, status, from, to, order, true);
        return "my-shifts";
    }
    private void addShiftList(Model model, Long id, String q, OperatorShift.Status status, LocalDate from,
        LocalDate to, String order, boolean readOnly) {
        var result = shiftQuery.search(id, q, status, from, to, order);
        model.addAttribute("shifts", result.rows());
        model.addAttribute("shiftTotal", result.total());
        model.addAttribute("shiftFilterError", result.error());
        model.addAttribute("filterQ", q);
        model.addAttribute("filterStatus", status);
        model.addAttribute("filterFrom", from);
        model.addAttribute("filterTo", to);
        model.addAttribute("filterOrder", "asc".equals(order) ? "asc" : "desc");
        model.addAttribute("readOnly", readOnly);
        model.addAttribute("shiftFilterAction", readOnly ? "/my-shifts" : "/admin/shifts");
    }

    @PostMapping({"/admin/shifts", "/admin/performance-inputs/shift"})
    public String shift(@RequestParam Long operatorId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
        @RequestParam OperatorShift.Status status,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime start,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime end,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate absenceTo,
        RedirectAttributes flash) {
        perform(() -> {
            if (status == OperatorShift.Status.VACATION || status == OperatorShift.Status.SICK) {
                absences.setPeriod(operatorId, workDate, absenceTo != null ? absenceTo : workDate, status);
            } else {
                evidence.setShift(operatorId, workDate, status, start, end);
            }
        }, "Отметка сохранена", flash);
        flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/shifts";
    }

    @PostMapping("/admin/shifts/absence")
    public String absence(@RequestParam Long operatorId,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam OperatorShift.Status status, RedirectAttributes flash) {
        perform(() -> absences.setPeriod(operatorId, from, to, status), "Период отсутствия сохранён", flash);
        flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/shifts";
    }

    @PostMapping("/admin/performance-inputs/assign")
    public String assign(@RequestParam Long taskId, @RequestParam Long operatorId, Authentication auth,
        RedirectAttributes flash) {
        perform(() -> schedule.assignTask(taskId, operatorId, currentUser(auth)), "Заявка назначена", flash);
        flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/performance-inputs";
    }

    @PostMapping("/schedule/{id}/quality/request")
    public String requestReview(@PathVariable Long id, @RequestParam String reason,
        @RequestParam(required = false) String from, @RequestParam(required = false) String date,
        Authentication auth, RedirectAttributes flash) {
        perform(()
                    -> evidence.requestReview(id, currentUser(auth), reason),
            "Запрос на проверку отправлен", flash);
        if (from != null)
            flash.addAttribute("from", from);
        if (date != null)
            flash.addAttribute("date", date);
        return "redirect:/schedule/" + id + "/edit";
    }

    @PostMapping("/admin/performance-inputs/quality/{id}")
    public String decideReview(@PathVariable Long id, @RequestParam boolean operatorFault,
        @RequestParam String reason, @RequestParam(defaultValue = "false") boolean returnToTask,
        @RequestParam(required = false) String from, @RequestParam(required = false) String date,
        Authentication auth, RedirectAttributes flash) {
        perform(()
                    -> evidence.decideReview(id, currentUser(auth), operatorFault, reason),
            "Решение сохранено", flash);
        if (returnToTask && from != null)
            flash.addAttribute("from", from);
        if (returnToTask && date != null)
            flash.addAttribute("date", date);
        return returnToTask ? "redirect:/schedule/" + id + "/edit" : "redirect:/admin/performance-inputs";
    }

    private void perform(Runnable action, String success, RedirectAttributes flash) {
        try {
            action.run();
            flash.addFlashAttribute("importMessage", success);
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("importError", exception.getMessage());
        }
    }

    private User currentUser(Authentication auth) {
        return users.findByUsername(auth.getName()).orElseThrow();
    }
}
