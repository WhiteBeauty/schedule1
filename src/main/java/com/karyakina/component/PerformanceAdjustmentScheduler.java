package com.karyakina.component;

import com.karyakina.service.PerformanceAdjustmentService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PerformanceAdjustmentScheduler {
    private final PerformanceAdjustmentService adjustments;

    public PerformanceAdjustmentScheduler(PerformanceAdjustmentService adjustments) {
        this.adjustments = adjustments;
    }

    @Scheduled(fixedDelay = 60_000)
    public void evaluateAdjustments() {
        adjustments.refreshAll();
    }
}
