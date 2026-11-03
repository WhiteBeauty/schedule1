package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistory;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
public class SupportTaskController {
    private final ScheduleService scheduleService;
    private final UserRepository userRepository;

    public SupportTaskController(ScheduleService scheduleService, UserRepository userRepository) {
        this.scheduleService = scheduleService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public List<SupportTask> getAll() {
        return scheduleService.getTasks();
    }

    /** Заявка от пользователя (не от админа) уходит на одобрение админу, не становится активной сразу (день 36). */
    @PostMapping("/planned")
    public List<SupportTask> addPlanned(@RequestBody TaskRequest request, Authentication authentication) {
        requireCanCreateTasks(authentication);
        SupportTask task = new SupportTask(request.getTitle(),
                TaskType.PLANNED, request.getStartTime(), request.getDurationMinutes());
        task.setDepartment(request.getDepartment());
        task.setPriority(request.getPriority());
        task.setCreatedBy(currentUser(authentication));
        if (isAdmin(authentication)) {
            scheduleService.addPlannedTask(task, request.getAddressedToId());
        } else {
            scheduleService.submitPlannedForApproval(task, request.getAddressedToId());
        }
        return scheduleService.getTasks();
    }

    @PostMapping("/urgent")
    public List<SupportTask> addUrgent(@RequestBody TaskRequest request, Authentication authentication) {
        requireCanCreateTasks(authentication);
        SupportTask task = new SupportTask(request.getTitle(),
                TaskType.URGENT, request.getStartTime(), request.getDurationMinutes());
        task.setDepartment(request.getDepartment());
        task.setPriority(request.getPriority());
        task.setCreatedBy(currentUser(authentication));
        if (isAdmin(authentication)) {
            scheduleService.addUrgentTask(task, request.getAddressedToId());
        } else {
            scheduleService.submitUrgentForApproval(task, request.getAddressedToId());
        }
        return scheduleService.getTasks();
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }

    /**
     * Та же бизнес-правило, что и в MyTasksController для веб-формы (день 27) —
     * создавать заявки может пользователь или админ, не оператор. REST API без
     * этой проверки раньше пускал оператора в обход правила, см. аудит дня 32.
     */
    private void requireCanCreateTasks(Authentication authentication) {
        boolean canCreate = authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_USER") || a.getAuthority().equals("ROLE_ADMIN"));
        if (!canCreate) {
            throw new IllegalArgumentException("Создавать заявки может пользователь или администратор, не оператор");
        }
    }

    /**
     * POST, не DELETE (день 53, её требование — "любые изменения пост") — и
     * это уже не настоящее удаление строки, а soft-delete (см. {@link ScheduleService#deleteTask}).
     */
    @PostMapping("/{id}/delete")
    public List<SupportTask> delete(@PathVariable Long id, Authentication authentication) {
        scheduleService.deleteTask(id, currentUser(authentication).getId());
        return scheduleService.getTasks();
    }

    /** История изменений одной заявки (день 53, API-требование "нужна история") — только чтение, GET. */
    @GetMapping("/{id}/history")
    public List<TaskHistory> history(@PathVariable Long id) {
        return scheduleService.getHistory(id);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleValidationError(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
