package com.karyakina.dto;

/** Личная статистика оператора за неделю — сколько выполнил, сколько из его срочных заявок нарушили SLA. */
public record OperatorStat(String username, int completedCount, int breachedCount) {
}
