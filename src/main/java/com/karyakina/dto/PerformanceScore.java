package com.karyakina.dto;

import java.util.List;

public record PerformanceScore(double deadlines, double quality, int deadlineCount, int qualityCount,
    double coefficient, List<PerformanceTaskScore> details) {
    public static PerformanceScore calculate(
        int deadlineCount, double deadlineSum, int qualityCount, double qualitySum) {
        return calculateWeighted(deadlineCount, 8 * deadlineSum, 8 * deadlineCount, qualityCount,
            8 * qualitySum, 8 * qualityCount);
    }

    public static PerformanceScore calculateWeighted(int deadlineCount, double deadlineSum,
        double deadlineWeight, int qualityCount, double qualitySum, double qualityWeight) {
        double deadlines = (5 + deadlineSum / 8) / (10 + deadlineWeight / 8);
        double quality = (5 + qualitySum / 8) / (10 + qualityWeight / 8);
        double coefficient = Math.round(800 * (0.8 * deadlines + 0.2 * quality)) / 100.0;
        return new PerformanceScore(deadlines, quality, deadlineCount, qualityCount, coefficient, List.of());
    }

    public static double priorityWeight(int priority, int maximumPriority) {
        return maximumPriority == 0 ? 1 : 1 + 7.0 * Math.min(priority, maximumPriority) / maximumPriority;
    }

    public static double deadlineScore(double workingHoursLate) {
        return Math.pow(2, -workingHoursLate / 16);
    }

    private static double rate(int count, double sum) {
        return (sum + 0.5 * Math.max(0, 5 - count)) / Math.max(5, count);
    }
}
