package com.karyakina.dto;

import java.time.LocalDateTime;

/**
 * Одна строка файла импорта. Для FIXED заполнен startTime, для RECURRING —
 * intervalMonths; второе поле в каждом случае остаётся null/0.
 */
public record ImportRow(
        ImportRowType type,
        String title,
        int durationMinutes,
        LocalDateTime startTime,
        Integer intervalMonths
) {
}
