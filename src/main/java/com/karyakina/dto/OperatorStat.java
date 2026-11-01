package com.karyakina.dto;

/**
 * Личная статистика оператора за неделю — сколько выполнил, сколько из
 * завершённых заявок закончены позже допустимого отклонения от плана
 * (день 48, раньше считалось через нарушения SLA срочных).
 */
public record OperatorStat(String username, int completedCount, int overdueCount) {
}
