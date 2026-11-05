package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistory;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.ReasonRequest;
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

    /** Общий список — пул неадресованных заявок, доступных для "Взять" (день 54, зеркалит /schedule). */
    @GetMapping("/unassigned")
    public List<SupportTask> unassigned() {
        return scheduleService.getUnassignedTasks();
    }

    /**
     * "Мои задачи" (день 54, зеркалит MyTasksController) — у оператора это то,
     * что он ведёт, у пользователя/админа — то, что он создал. Активные и
     * завершённые вместе, разделить по статусу — дело клиента (поле status
     * уже есть в каждой задаче в JSON).
     */
    @GetMapping("/mine")
    public List<SupportTask> mine(Authentication authentication) {
        User me = currentUser(authentication);
        boolean isOperator = hasRole(authentication, "ROLE_OPERATOR");
        return scheduleService.getTasks().stream()
                .filter(task -> isOperator
                        ? (task.getOperator() != null && task.getOperator().getId().equals(me.getId()))
                        : (task.getCreatedBy() != null && task.getCreatedBy().getId().equals(me.getId())))
                .toList();
    }

    /** Заявка от пользователя (не от админа) уходит на одобрение админу, не становится активной сразу (день 36). */
    @PostMapping("/planned")
    public List<SupportTask> addPlanned(@RequestBody TaskRequest request, Authentication authentication) {
        requireCanCreateTasks(authentication);
        SupportTask task = new SupportTask(request.getTitle(),
                TaskType.PLANNED, request.getStartTime(), request.getDurationMinutes());
        task.setDepartment(request.getDepartment());
        task.setPriority(request.getPriority());
        task.setBackdateComment(request.getBackdateComment());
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
        task.setBackdateComment(request.getBackdateComment());
        task.setCreatedBy(currentUser(authentication));
        if (isAdmin(authentication)) {
            scheduleService.addUrgentTask(task, request.getAddressedToId());
        } else {
            scheduleService.submitUrgentForApproval(task, request.getAddressedToId());
        }
        return scheduleService.getTasks();
    }

    private boolean isAdmin(Authentication authentication) {
        return hasRole(authentication, "ROLE_ADMIN");
    }

    private boolean hasRole(Authentication authentication, String role) {
        return authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(role));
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

    /** Оператор берёт неадресованную заявку из общего списка (день 54, зеркалит кнопку "Взять" на /schedule). */
    @PostMapping("/{id}/claim")
    public SupportTask claim(@PathVariable Long id, Authentication authentication) {
        scheduleService.claimTask(id, currentUser(authentication).getId());
        return scheduleService.getTask(id);
    }

    /** Завершить может оператор, который ведёт заявку, или её создатель (день 54). */
    @PostMapping("/{id}/complete")
    public SupportTask complete(@PathVariable Long id, Authentication authentication) {
        scheduleService.completeTask(id, currentUser(authentication).getId());
        return scheduleService.getTask(id);
    }

    /** Создатель отменяет уже взятую заявку — сразу, без одобрения админа (день 54). */
    @PostMapping("/{id}/cancel")
    public SupportTask cancel(@PathVariable Long id, Authentication authentication) {
        scheduleService.cancelTask(id, currentUser(authentication).getId());
        return scheduleService.getTask(id);
    }

    /** Оператор снимает с себя заявку, причина обязательна (день 54). */
    @PostMapping("/{id}/decline")
    public SupportTask decline(@PathVariable Long id, @RequestBody ReasonRequest request, Authentication authentication) {
        scheduleService.declineTask(id, currentUser(authentication).getId(), request.getReason());
        return scheduleService.getTask(id);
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
