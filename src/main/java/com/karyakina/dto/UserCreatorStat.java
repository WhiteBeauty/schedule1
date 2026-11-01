package com.karyakina.dto;

/**
 * Личная статистика пользователя за неделю — сколько завёл заявок, сколько
 * из них завершены позже допустимого отклонения от плана (день 48, раньше
 * считалось через нарушения SLA срочных).
 */
public record UserCreatorStat(String username, int createdCount, int overdueCount) {
}
