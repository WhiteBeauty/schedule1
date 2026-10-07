package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.dto.DaySlaStat;
import com.karyakina.dto.WeekSlaStats;
import com.karyakina.repository.SupportTaskRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Считает статистику по SLA срочных заявок за неделю: сколько их было,
 * сколько превысили целевое время реакции, средняя реакция — по дням и
 * в целом за неделю. Берёт только то, что уже есть на SupportTask
 * (reactionMinutes/isSlaBreached), никаких новых хранимых данных не заводит.
 */
@Service
public class SlaStatsService {

    private final SupportTaskRepository repository;

    public SlaStatsService(SupportTaskRepository repository) {
        this.repository = repository;
    }

    public WeekSlaStats computeWeekStats(LocalDate weekStart) {
        LocalDate weekEnd = weekStart.plusDays(7);
        List<SupportTask> urgentTasks = repository.findAllByTypeAndStartTimeBetween(
                TaskType.URGENT, weekStart.atStartOfDay(), weekEnd.atStartOfDay());

        List<DaySlaStat> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate day = weekStart.plusDays(i);
            List<SupportTask> dayTasks = urgentTasks.stream()
                    .filter(task -> task.getStartTime().toLocalDate().equals(day))
                    .toList();
            days.add(new DaySlaStat(day, dayTasks.size(), countBreached(dayTasks), averageReaction(dayTasks)));
        }

        int totalUrgent = urgentTasks.size();
        int breachedCount = countBreached(urgentTasks);
        double breachPercentage = totalUrgent == 0 ? 0 : (breachedCount * 100.0 / totalUrgent);
        Double averageReaction = urgentTasks.isEmpty() ? null : averageReaction(urgentTasks);

        return new WeekSlaStats(days, totalUrgent, breachedCount, breachPercentage, averageReaction);
    }

    private int countBreached(List<SupportTask> tasks) {
        return (int) tasks.stream().filter(SupportTask::isSlaBreached).count();
    }

    private double averageReaction(List<SupportTask> tasks) {
        return tasks.stream()
                .mapToLong(SupportTask::getReactionMinutes)
                .average()
                .orElse(0);
    }
}
