package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.repository.SupportTaskRepository;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class StatisticsChartService {
    private final SupportTaskRepository tasks;
    private final Clock clock;
    public StatisticsChartService(SupportTaskRepository tasks, Clock clock) {
        this.tasks = tasks;
        this.clock = clock;
    }
    public record Day(LocalDate date, long completed, long late, int height, int lateHeight) {}
    @Transactional(readOnly = true)
    public List<Day> days(User viewer) {
        var to = LocalDate.now(clock);
        var from = to.minusDays(13);
        var completed =
            tasks.findAll()
                .stream()
                .filter(task -> viewer.getRole()==User.Role.ADMIN || viewer.getPerformanceResetAt()==null || task.getClaimedAt()!=null && !task.getClaimedAt().isBefore(viewer.getPerformanceResetAt()))
                .filter(task -> task.getStatus() == TaskStatus.DONE && task.getCompletedAt() != null)
                .filter(task
                    -> viewer.getRole() == User.Role.ADMIN
                        || task.getOperator() != null && task.getOperator().getId().equals(viewer.getId()))
                .filter(task
                    -> !task.getCompletedAt().toLocalDate().isBefore(from)
                        && !task.getCompletedAt().toLocalDate().isAfter(to))
                .toList();
        var counts = new LinkedHashMap<LocalDate, long[]>();
        for (var day = from; !day.isAfter(to); day = day.plusDays(1)) counts.put(day, new long[2]);
        for (var task : completed) {
            var count = counts.get(task.getCompletedAt().toLocalDate());
            count[0]++;
            if (task.getCompletionDeadline() != null
                && task.getCompletedAt().isAfter(task.getCompletionDeadline()))
                count[1]++;
        }
        long maximum = counts.values().stream().mapToLong(count -> count[0]).max().orElse(1);
        final long scale = Math.max(1, maximum);
        return counts.entrySet()
            .stream()
            .map(entry
                -> new Day(entry.getKey(), entry.getValue()[0], entry.getValue()[1],
                    (int) (160 * entry.getValue()[0] / scale), (int) (160 * entry.getValue()[1] / scale)))
            .toList();
    }
}
