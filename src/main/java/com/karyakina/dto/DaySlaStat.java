package com.karyakina.dto;

import java.time.LocalDate;

public record DaySlaStat(LocalDate day, int total, int breached, double averageReactionMinutes) {
}
