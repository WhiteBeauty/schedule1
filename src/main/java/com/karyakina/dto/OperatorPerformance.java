package com.karyakina.dto;

/** Коэффициент и его выборки, плюс справочные показатели завершённых заявок. */
public record OperatorPerformance(Long operatorId, String username, int completedCount,
                                   double avgPriority, Double avgComplexity,
                                   CompletionSla sla,
                                   PerformanceScore score, AdjustmentSummary adjustments) {
    public int measuredCount() {
        return (int) sla.results().values().stream().filter(result -> result.minutes() != null).count();
    }

    public int overdueCount() {
        return (int) sla.results().values().stream().filter(CompletionSla.Result::breached).count();
    }

    public double overdueRate() {
        int measuredCount = measuredCount();
        return measuredCount == 0 ? 0 : overdueCount() / (double) measuredCount;
    }

    public double coefficient() {
        return adjustments.finalCoefficient();
    }
}
