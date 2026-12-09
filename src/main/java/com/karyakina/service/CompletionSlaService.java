package com.karyakina.service;

import com.karyakina.domain.SlaClock;
import com.karyakina.domain.SupportTask;
import com.karyakina.dto.CompletionSla;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** SLA всегда измеряет календарное отклонение от исходного срока, без допуска. */
@Service
public class CompletionSlaService {
    public CompletionSla calculate(Long operatorId, List<SupportTask> completed, SettingsService.SlaSettings options) {
        Map<Long, CompletionSla.Result> results = new LinkedHashMap<>();
        for (SupportTask task : completed) {
            Duration deviation = task.getCompletionDeadline() == null || task.getCompletedAt() == null
                    ? null : Duration.between(task.getCompletionDeadline(), task.getCompletedAt());
            results.put(task.getId(), new CompletionSla.Result(deviation == null ? null : deviation.toMinutes(),
                    deviation != null && !deviation.isNegative() && !deviation.isZero()));
        }
        return new CompletionSla(SlaClock.CALENDAR, Map.copyOf(results));
    }
}
