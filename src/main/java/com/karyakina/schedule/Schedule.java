package com.karyakina.schedule;

import com.karyakina.model.SupportTask;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class Schedule {

    private final List<SupportTask> tasks = new ArrayList<>();

    public void addPlannedTask(SupportTask task) {
        addTask(task);
    }

    public void addUrgentTask(SupportTask task) {
        if (task.getStartTime() == null) {
            task.setStartTime(LocalDateTime.now());
        }
        addTask(task);
    }

    private void addTask(SupportTask task) {
        tasks.add(task);
        tasks.sort(Comparator.comparing(SupportTask::getStartTime));
        resolveOverlaps();
    }

    private void resolveOverlaps() {
        for (int i = 0; i < tasks.size() - 1; i++) {
            SupportTask current = tasks.get(i);
            SupportTask next = tasks.get(i + 1);
            if (next.getStartTime().isBefore(current.getEndTime())) {
                next.setStartTime(current.getEndTime());
            }
        }
    }

    public List<SupportTask> getTasks() {
        return tasks;
    }
}
