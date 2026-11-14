package com.karyakina.dto;

/** Коэффициент и его выборки, плюс справочные показатели завершённых заявок. */
public record OperatorPerformance(Long operatorId, String username, int completedCount,
                                   double avgPriority, Double avgComplexity,
                                   int overdueCount, double overdueRate,
                                   PerformanceScore score) {
    public double coefficient() {
        return score.coefficient();
    }
}
