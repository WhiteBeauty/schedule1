package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.dto.WeekStageStats;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.WorkflowStatsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;

/**
 * Дашборд — объединяет разбор по стадиям жизненного цикла заявки (день 48,
 * замена старой SLA-статистики на /schedule/stats) с персональной
 * статистикой по людям (день 30, по просьбе Елизаветы: не только проценты
 * нарушений, но и "кто сколько сделал/у кого сколько сломалось"). Содержимое
 * зависит от роли: админ видит сводные таблицы по всем операторам и
 * пользователям, оператор/пользователь — только свою строку.
 */
@Controller
@RequestMapping("/dashboard")
public class DashboardController {

    private final WorkflowStatsService statsService;
    private final UserRepository userRepository;

    public DashboardController(WorkflowStatsService statsService, UserRepository userRepository) {
        this.statsService = statsService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String dashboard(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                             Model model, Authentication authentication) {
        LocalDate anchor = date != null ? date : LocalDate.now();
        LocalDate weekStart = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        WeekStageStats stats = statsService.computeWeekStageStats(weekStart);

        model.addAttribute("stats", stats);
        model.addAttribute("weekLabel", formatRange(weekStart, weekStart.plusDays(6)));
        model.addAttribute("prevDate", weekStart.minusDays(7));
        model.addAttribute("nextDate", weekStart.plusDays(7));

        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        boolean isOperator = hasRole(authentication, "ROLE_OPERATOR");
        model.addAttribute("isAdmin", isAdmin);
        model.addAttribute("isOperator", isOperator);

        if (isAdmin) {
            model.addAttribute("operatorStats", statsService.computeOperatorStats(weekStart));
            model.addAttribute("userStats", statsService.computeUserStats(weekStart));
        } else {
            User me = currentUser(authentication);
            if (isOperator) {
                model.addAttribute("myOperatorStat", statsService.computeOperatorStat(weekStart, me.getId()));
            } else {
                model.addAttribute("myUserStat", statsService.computeUserStat(weekStart, me.getId()));
            }
        }

        return "dashboard";
    }

    private boolean hasRole(Authentication authentication, String role) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(role));
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }

    private String formatRange(LocalDate from, LocalDate to) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        return from.format(fmt) + " – " + to.format(fmt);
    }
}
