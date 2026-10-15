package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.dto.TaskRequest;
import com.karyakina.service.ScheduleService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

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
    @DeleteMapping("/{id}")
    public List<SupportTask> delete(@PathVariable Long id) {
        scheduleService.deleteTask(id);
        return scheduleService.getTasks();
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleValidationError(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }
}
