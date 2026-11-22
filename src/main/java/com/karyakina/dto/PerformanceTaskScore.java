package com.karyakina.dto;

public record PerformanceTaskScore(Long taskId, Long number, String title, boolean available, boolean ownAccess,
                                   Integer priority, int maximumPriority, double weight, boolean capturedPriority, Double workingHoursLate, Double deadlineScore,
                                   Double qualityScore, String qualityStatus) {
}
