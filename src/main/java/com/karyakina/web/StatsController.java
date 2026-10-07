package com.karyakina.web;

import com.karyakina.dto.WeekSlaStats;
import com.karyakina.service.SlaStatsService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;

@Controller
@RequestMapping("/schedule/stats")
public class StatsController {

    private final SlaStatsService statsService;

    public StatsController(SlaStatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping
    public String stats(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         Model model) {
        LocalDate anchor = date != null ? date : LocalDate.now();
        LocalDate weekStart = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        WeekSlaStats stats = statsService.computeWeekStats(weekStart);

        model.addAttribute("stats", stats);
        model.addAttribute("weekLabel", formatRange(weekStart, weekStart.plusDays(6)));
        model.addAttribute("prevDate", weekStart.minusDays(7));
        model.addAttribute("nextDate", weekStart.plusDays(7));

        return "stats";
    }

    private String formatRange(LocalDate from, LocalDate to) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        return from.format(fmt) + " – " + to.format(fmt);
    }
}
