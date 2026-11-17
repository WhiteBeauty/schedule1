package com.karyakina.dto;

public record PerformanceScore(double deadlines, double acceptance, double quality,
                               int deadlineCount, int acceptanceCount, int qualityCount,
                               double coefficient) {
    public static PerformanceScore calculate(int deadlineCount, double deadlineSum,
                                             int acceptanceCount, double acceptanceSum,
                                             int qualityCount, double qualitySum) {
        double deadlines = rate(deadlineCount, deadlineSum);
        double acceptance = rate(acceptanceCount, acceptanceSum);
        double quality = rate(qualityCount, qualitySum);
        double weighted = acceptanceCount == 0
                ? 8 * (0.60 * deadlines + 0.15 * quality) / 0.75
                : 8 * (0.60 * deadlines + 0.25 * acceptance + 0.15 * quality);
        double ceiling = acceptanceCount == 0 ? 8 : 2 + 6 * acceptance;
        double coefficient = Math.round(100 * Math.min(weighted, ceiling)) / 100.0;
        return new PerformanceScore(deadlines, acceptance, quality, deadlineCount,
                acceptanceCount, qualityCount, coefficient);
    }

    public static double deadlineScore(double workingHoursLate) {
        return Math.pow(2, -workingHoursLate / 16);
    }

    private static double rate(int count, double sum) {
        return (sum + 0.5 * Math.max(0, 5 - count)) / Math.max(5, count);
    }
}
