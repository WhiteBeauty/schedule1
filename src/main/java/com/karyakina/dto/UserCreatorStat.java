package com.karyakina.dto;

/** Личная статистика пользователя за неделю — сколько завёл заявок, сколько из его срочных нарушили SLA. */
public record UserCreatorStat(String username, int createdCount, int breachedCount) {
}
