package com.karyakina.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Ответ REST-дашборда (день 57, зеркалит DashboardController) — разбор по
 * стадиям виден всем, а дальше ровно та же разбивка по ролям, что и в
 * веб-версии: у админа заполнены {@code operatorStats}/{@code userStats}
 * (остальным — null), у оператора/пользователя — только своя строка
 * ({@code myOperatorStat}/{@code myUserStat}), остальное null.
 */
public record DashboardStatsResponse(
        LocalDate weekStart,
        List<StageStat> stages,
        List<OperatorStat> operatorStats,
        List<UserCreatorStat> userStats,
        OperatorStat myOperatorStat,
        UserCreatorStat myUserStat
) {
}
