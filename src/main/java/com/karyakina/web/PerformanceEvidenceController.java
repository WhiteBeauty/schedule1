package com.karyakina.web;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.PerformanceEvidenceService;
import com.karyakina.service.ScheduleService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Controller
public class PerformanceEvidenceController {
    private final PerformanceEvidenceService evidence;
    private final ScheduleService schedule;
    private final UserRepository users;

    public PerformanceEvidenceController(PerformanceEvidenceService evidence, ScheduleService schedule,
                                         UserRepository users) {
        this.evidence = evidence;
        this.schedule = schedule;
        this.users = users;
    }

    @GetMapping("/admin/performance-inputs")
    public String inputs(@RequestParam(required = false) Long operatorId, Model model) {
        var operators = users.findByRole(User.Role.OPERATOR).stream()
                .sorted(java.util.Comparator.comparing(User::getUsername).thenComparing(User::getId)).toList();
        User selected = operatorId == null ? operators.stream().findFirst().orElse(null)
                : operators.stream().filter(user -> operatorId.equals(user.getId())).findFirst().orElse(null);
        model.addAttribute("operators", operators);
        model.addAttribute("selected", selected);
        model.addAttribute("shiftStatuses", OperatorShift.Status.values());
        model.addAttribute("shifts", selected != null ? evidence.shiftsFor(selected.getId()) : java.util.List.of());
        var offers = selected != null ? evidence.operatorOffers(selected.getId()) : java.util.List.<com.karyakina.domain.TaskOffer>of();
        model.addAttribute("offers", offers);
        var pendingReviews = evidence.pendingReviews();
        model.addAttribute("pendingReviews", pendingReviews);
        model.addAttribute("availableReviewTaskIds", schedule.findExistingTaskIds(
                pendingReviews.stream().map(com.karyakina.domain.TaskQualityReview::getTaskId).toList()));
        var taskIds = java.util.stream.Stream.concat(offers.stream().map(com.karyakina.domain.TaskOffer::getTaskId),
                        pendingReviews.stream().map(com.karyakina.domain.TaskQualityReview::getTaskId)).distinct().toList();
        model.addAttribute("taskNumbers", schedule.taskNumbers(taskIds));
        model.addAttribute("freeTasks", schedule.getUnassignedTasks());
        return "admin-performance-inputs";
    }

    @PostMapping("/admin/performance-inputs/shift")
    public String shift(@RequestParam Long operatorId,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
                        @RequestParam OperatorShift.Status status,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime start,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime end,
                        RedirectAttributes flash) {
        perform(() -> evidence.setShift(operatorId, workDate, status, start, end), "Отметка сохранена", flash);
        flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/performance-inputs";
    }

    @PostMapping("/admin/performance-inputs/offer")
    public String offer(@RequestParam Long taskId, @RequestParam Long operatorId,
                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime answerBy,
                        RedirectAttributes flash) {
        perform(() -> {
            User operator = users.findById(operatorId).orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
            evidence.offer(taskId, operatorId, answerBy, schedule.effectiveDailyLimit(operator));
        }, "Предложение отправлено", flash);
        flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/performance-inputs";
    }

    @PostMapping("/admin/performance-inputs/excuse")
    public String excuse(@RequestParam Long taskId, @RequestParam Long offerId, @RequestParam Long operatorId,
                         @RequestParam String reason, Authentication auth, RedirectAttributes flash) {
        perform(() -> evidence.excuseOffer(taskId, offerId, reason, auth.getName()),
                "Предложение исключено из оценки", flash);
        flash.addAttribute("operatorId", operatorId);
        return "redirect:/admin/performance-inputs";
    }

    @GetMapping("/performance/offers")
    public String offers(Authentication auth, Model model) {
        User viewer = currentUser(auth);
        var offers = evidence.pendingOffersFor(viewer.getId());
        model.addAttribute("offers", offers);
        model.addAttribute("taskNumbers", schedule.taskNumbers(offers.stream()
                .map(com.karyakina.domain.TaskOffer::getTaskId).toList()));
        return "performance-offers";
    }

    @PostMapping("/schedule/{id}/offer/decline")
    public String declineOffer(@PathVariable Long id, Authentication auth, RedirectAttributes flash) {
        perform(() -> evidence.declineOffer(id, currentUser(auth).getId()), "Ответ записан", flash);
        return "redirect:/performance/offers";
    }

    @PostMapping("/schedule/{id}/quality/request")
    public String requestReview(@PathVariable Long id, @RequestParam String reason,
                                Authentication auth, RedirectAttributes flash) {
        perform(() -> evidence.requestReview(id, currentUser(auth), reason), "Запрос на проверку отправлен", flash);
        return "redirect:/schedule/" + id + "/edit";
    }

    @PostMapping("/admin/performance-inputs/quality/{id}")
    public String decideReview(@PathVariable Long id, @RequestParam boolean operatorFault,
                               @RequestParam String reason, Authentication auth, RedirectAttributes flash) {
        perform(() -> evidence.decideReview(id, currentUser(auth), operatorFault, reason), "Решение сохранено", flash);
        return "redirect:/admin/performance-inputs";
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
