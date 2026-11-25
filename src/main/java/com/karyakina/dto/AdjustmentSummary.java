package com.karyakina.dto;

import com.karyakina.domain.PerformanceAdjustment;
import java.util.List;

public record AdjustmentSummary(double raw, double applied, double finalCoefficient, List<Entry> entries) {
    public record Entry(PerformanceAdjustment adjustment, boolean counted) {}
}
