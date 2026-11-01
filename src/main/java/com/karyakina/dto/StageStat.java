package com.karyakina.dto;

/**
 * Одна строка в разборе по стадиям жизненного цикла заявки (день 48, замена
 * старого SLA 15/20 минут): сколько заявок прошло эту стадию за неделю,
 * сколько из них уложилось в настраиваемый норматив ({@code targetMinutes}),
 * средняя длительность стадии.
 */
public record StageStat(String label, int measured, int onTarget, Double averageMinutes, int targetMinutes) {

    public double onTargetPercentage() {
        return measured == 0 ? 0 : onTarget * 100.0 / measured;
    }
}
