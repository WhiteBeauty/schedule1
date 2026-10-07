package com.karyakina.dto;

import java.util.List;

public record WeekSlaStats(
        List<DaySlaStat> days,
        int totalUrgent,
        int breachedCount,
        double breachPercentage,
        Double averageReactionMinutes
) {
}
