package com.karyakina.dto;

/**
 * Итоговая оценка оператора за всё время (не за неделю, в отличие от {@link OperatorStat})
 * — "кто как работает" (день 46). Коэффициент считается по среднему ВЗВЕШЕННОМУ приоритету
 * завершённых задач ({@code avgPriority}, 1.0–8.0), а не по их количеству — иначе оператор
 * мог бы накрутить себе показатели, набирая много простых (низкоприоритетных) заявок.
 * Самооценка сложности ({@code avgComplexity}) в коэффициент осознанно НЕ входит — это
 * субъективная оценка самого оператора (день 33), её легко накрутить; показывается отдельно,
 * только для информации (и чтобы было видно, насколько самооценка разъезжается с приоритетом).
 */
public record OperatorPerformance(Long operatorId, String username, int completedCount,
                                   double avgPriority, Double avgComplexity,
                                   int urgentCompletedCount, int breachedCount, double breachRate,
                                   double coefficient) {
}
