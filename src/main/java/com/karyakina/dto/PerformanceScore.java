package com.karyakina.dto;

public record PerformanceScore(double deadlines, double quality, int deadlineCount, int qualityCount,
                               double coefficient) {
    public static PerformanceScore calculate(int deadlineCount, double deadlineSum,
                                             int qualityCount, double qualitySum) {
        double deadlines = rate(deadlineCount, deadlineSum);
        double quality = rate(qualityCount, qualitySum);
        double coefficient = Math.round(800 * (0.8 * deadlines + 0.2 * quality)) / 100.0;
        return new PerformanceScore(deadlines, quality, deadlineCount, qualityCount, coefficient);
    }

    public static double deadlineScore(double workingHoursLate) {
        return Math.pow(2, -workingHoursLate / 16);
    }

    private static double rate(int count, double sum) {
        return (sum + 0.5 * Math.max(0, 5 - count)) / Math.max(5, count);
    }
}
