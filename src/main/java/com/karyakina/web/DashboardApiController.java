package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.dto.DashboardStatsResponse;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.WorkflowStatsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/**
 * Дашборд/статистика через REST (день 57, зеркалит DashboardController) — та
 * же разбивка по ролям, что и в веб-версии: админ получает сводные таблицы по
 * всем операторам/пользователям, оператор/пользователь — только свою строку.
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardApiController {

    private final WorkflowStatsService statsService;
    private final UserRepository userRepository;

    public DashboardApiController(WorkflowStatsService statsService, UserRepository userRepository) {
        this.statsService = statsService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public DashboardStatsResponse dashboard(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                             Authentication authentication) {
        LocalDate anchor = date != null ? date : LocalDate.now();
        LocalDate weekStart = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var stages = statsService.computeWeekStageStats(weekStart).stages();

        boolean isAdmin = hasRole(authentication, "ROLE_ADMIN");
        boolean isOperator = hasRole(authentication, "ROLE_OPERATOR");

        if (isAdmin) {
            return new DashboardStatsResponse(weekStart, stages,
                    statsService.computeOperatorStats(weekStart), statsService.computeUserStats(weekStart), null, null);
        }

        User me = currentUser(authentication);
        if (isOperator) {
            return new DashboardStatsResponse(weekStart, stages, null, null,
                    statsService.computeOperatorStat(weekStart, me.getId()), null);
        }
        return new DashboardStatsResponse(weekStart, stages, null, null, null,
                statsService.computeUserStat(weekStart, me.getId()));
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
