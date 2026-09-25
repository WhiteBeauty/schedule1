package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.dto.TaskRequest;
import com.karyakina.service.ScheduleService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tasks")
public class SupportTaskController {

    private final ScheduleService scheduleService;

    public SupportTaskController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping
    public List<SupportTask> getAll() {
        return scheduleService.getTasks();
    }

    @PostMapping("/planned")
    public List<SupportTask> addPlanned(@RequestBody TaskRequest request) {
        scheduleService.addPlannedTask(new SupportTask(request.getTitle(),
                TaskType.PLANNED, request.getStartTime(), request.getDurationMinutes()));
        return scheduleService.getTasks();
    }

    @PostMapping("/urgent")
    public List<SupportTask> addUrgent(@RequestBody TaskRequest request) {
        scheduleService.addUrgentTask(new SupportTask(request.getTitle(),
                TaskType.URGENT, request.getStartTime(), request.getDurationMinutes()));
        return scheduleService.getTasks();
    }
}
