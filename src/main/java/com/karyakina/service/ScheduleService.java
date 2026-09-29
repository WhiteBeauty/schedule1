package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.repository.SupportTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

@Service
public class ScheduleService {

    private final SupportTaskRepository repository;
    private final Clock clock;

    public ScheduleService(SupportTaskRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public List<SupportTask> getTasks() {
        return repository.findAllByOrderByStartTimeAsc();
    }

    @Transactional
    public void addPlannedTask(SupportTask task) {
        addTask(task);
    }

    @Transactional
    public void addUrgentTask(SupportTask task) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null) {
            task.setStartTime(now);
        }
        task.setRequestedAt(now);

        addTask(task);
    }

    private void addTask(SupportTask task) {
        if (task.getDurationMinutes() > SupportTask.MAX_TASK_DURATION_MINUTES) {
            throw new IllegalArgumentException(
                    "Задача не может занимать больше " + SupportTask.MAX_TASK_DURATION_MINUTES
                            + " минут — один человек на линии не тратит на одно обращение больше времени");
        }

        task.setStartTime(WorkCalendar.fitIntoWorkingWindow(task.getStartTime(), task.getDurationMinutes()));
        repository.save(task);
        resolveOverlaps();
    }

    private void resolveOverlaps() {
        List<SupportTask> tasks = repository.findAllByOrderByStartTimeAsc();

        boolean changed = true;
        while (changed) {
            changed = false;
            tasks.sort(Comparator.comparing(SupportTask::getStartTime).thenComparing(SupportTask::getId));

            for (int i = 0; i < tasks.size() - 1; i++) {
                SupportTask current = tasks.get(i);
                SupportTask next = tasks.get(i + 1);

                if (next.getStartTime().isBefore(current.getEndTime())) {
                    if (current.getType() == TaskType.PLANNED && next.getType() == TaskType.URGENT) {
                        current.setStartTime(WorkCalendar.fitIntoWorkingWindow(next.getEndTime(), current.getDurationMinutes()));
                    } else {
                        next.setStartTime(WorkCalendar.fitIntoWorkingWindow(current.getEndTime(), next.getDurationMinutes()));
                    }
                    changed = true;
                }
            }
        }
    }
}
