package com.karyakina.web;

import com.karyakina.model.SupportTask;
import com.karyakina.model.TaskType;
import com.karyakina.schedule.Schedule;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/tasks")
public class SupportTaskController {

    private final Schedule schedule;
    private final AtomicInteger idGenerator = new AtomicInteger(100);

    public SupportTaskController(Schedule schedule) {
        this.schedule = schedule;
    }

    @GetMapping
    public List<SupportTask> getAll() {
        return schedule.getTasks();
    }

    @PostMapping("/planned")
    public List<SupportTask> addPlanned(@RequestBody TaskRequest request) {
        SupportTask task = new SupportTask(idGenerator.getAndIncrement(), request.getTitle(),
                TaskType.PLANNED, request.getStartTime(), request.getDurationMinutes());
        schedule.addPlannedTask(task);
        return schedule.getTasks();
    }

    @PostMapping("/urgent")
    public List<SupportTask> addUrgent(@RequestBody TaskRequest request) {
        SupportTask task = new SupportTask(idGenerator.getAndIncrement(), request.getTitle(),
                TaskType.URGENT, request.getStartTime(), request.getDurationMinutes());
        schedule.addUrgentTask(task);
        return schedule.getTasks();
    }
}
