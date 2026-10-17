package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ScheduleService {

    private final SupportTaskRepository repository;
    private final UserRepository userRepository;
    private final Clock clock;

    public ScheduleService(SupportTaskRepository repository, UserRepository userRepository, Clock clock) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    public List<SupportTask> getTasks() {
        return repository.findAllByOrderByStartTimeAsc();
    }

    public SupportTask getTask(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Задача не найдена"));
    }

    /**
     * Автоматическое размещение без адресации — для системных источников задач
     * (повторяющиеся по расписанию, импорт из файла, сидер): там нет человека,
     * который выбирает конкретного оператора, поэтому система сама берёт
     * наименее загруженного. Человеческая форма создания заявки использует
     * {@link #addPlannedTask(SupportTask, Long)} с явной адресацией.
     */
    @Transactional
    public void addPlannedTask(SupportTask task) {
        addTaskAutoAssigned(task);
    }

    @Transactional
    public void addUrgentTask(SupportTask task) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null) {
            task.setStartTime(now);
        }
        task.setRequestedAt(now);

        addTaskAutoAssigned(task);
    }

    /** Плановая задача обязательно адресуется конкретному оператору при создании. */
    @Transactional
    public void addPlannedTask(SupportTask task, Long addressedToId) {
        addTaskAddressed(task, addressedToId, true);
    }

    /**
     * Срочная задача может быть адресована конкретному оператору (сразу попадает
     * в его личное расписание) или оставлена без адресата — тогда она висит в
     * общем списке со статусом UNASSIGNED, пока кто-то из операторов её не возьмёт
     * (см. день 25).
     */
    @Transactional
    public void addUrgentTask(SupportTask task, Long addressedToId) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null) {
            task.setStartTime(now);
        }
        task.setRequestedAt(now);

        addTaskAddressed(task, addressedToId, false);
    }

    @Transactional
    public void updateTask(Long id, String title, int durationMinutes, LocalDateTime newStartTime,
                            String department, int priority) {
        SupportTask task = getTask(id);

        validateTitle(title);
        validateDuration(durationMinutes);
        validatePriority(priority);
        validateDepartment(department);

        task.setTitle(title);
        task.setDurationMinutes(durationMinutes);
        task.setDepartment(department);
        task.setPriority(priority);

        LocalDateTime targetStart = (task.getType() == TaskType.PLANNED && newStartTime != null)
                ? newStartTime
                : task.getStartTime();
        task.setStartTime(WorkCalendar.fitIntoWorkingWindow(targetStart, durationMinutes));

        resolveOverlaps();
    }

    @Transactional
    public void deleteTask(Long id) {
        if (!repository.existsById(id)) {
            throw new IllegalArgumentException("Задача не найдена");
        }
        repository.deleteById(id);
    }

    private void addTaskAutoAssigned(SupportTask task) {
        validateTitle(task.getTitle());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());

        task.setOperator(pickLeastLoadedOperator());
        task.setStatus(TaskStatus.ASSIGNED);
        task.setStartTime(WorkCalendar.fitIntoWorkingWindow(task.getStartTime(), task.getDurationMinutes()));
        repository.save(task);
        resolveOverlaps();
    }

    private void addTaskAddressed(SupportTask task, Long addressedToId, boolean addressingRequired) {
        validateTitle(task.getTitle());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());
        validateDepartment(task.getDepartment());

        if (addressedToId != null) {
            User operator = requireOperator(addressedToId);
            task.setAddressedTo(operator);
            task.setOperator(operator);
            task.setStatus(TaskStatus.ASSIGNED);
            task.setStartTime(WorkCalendar.fitIntoWorkingWindow(task.getStartTime(), task.getDurationMinutes()));
        } else if (addressingRequired) {
            throw new IllegalArgumentException("Плановую задачу нужно адресовать конкретному оператору");
        } else {
            task.setStatus(TaskStatus.UNASSIGNED);
        }

        repository.save(task);
        resolveOverlaps();
    }

    private User requireOperator(Long operatorId) {
        User user = userRepository.findById(operatorId)
                .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        if (user.getRole() != User.Role.OPERATOR) {
            throw new IllegalArgumentException("Адресовать заявку можно только оператору");
        }
        return user;
    }

    /**
     * Пока нет смен — операторы считаются одинаково доступными все рабочие часы.
     * Новая заявка уходит тому из пользователей с ролью OPERATOR, у кого сейчас
     * меньше всего задач в расписании (администраторы и обычные пользователи
     * заявки не ведут — см. User.Role).
     */
    private User pickLeastLoadedOperator() {
        List<User> operators = userRepository.findByRole(User.Role.OPERATOR);
        if (operators.isEmpty()) {
            throw new IllegalStateException("Нет зарегистрированных операторов — некому назначить задачу");
        }

        Map<Long, Long> loadByOperatorId = repository.findAllByOrderByStartTimeAsc().stream()
                .filter(task -> task.getOperator() != null)
                .collect(Collectors.groupingBy(task -> task.getOperator().getId(), Collectors.counting()));

        return operators.stream()
                .min(Comparator.comparingLong((User user) -> loadByOperatorId.getOrDefault(user.getId(), 0L))
                        .thenComparing(User::getId))
                .orElseThrow();
    }

    private void validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Название задачи не может быть пустым");
        }
    }

    private void validateDepartment(String department) {
        if (department == null || department.isBlank()) {
            throw new IllegalArgumentException("Нужно указать отдел");
        }
    }

    private void validatePriority(int priority) {
        if (priority < SupportTask.MIN_PRIORITY || priority > SupportTask.MAX_PRIORITY) {
            throw new IllegalArgumentException(
                    "Приоритет должен быть от " + SupportTask.MIN_PRIORITY + " до " + SupportTask.MAX_PRIORITY);
        }
    }

    private void validateDuration(int durationMinutes) {
        if (durationMinutes <= 0) {
            throw new IllegalArgumentException("Длительность должна быть больше нуля");
        }
        if (durationMinutes > SupportTask.MAX_TASK_DURATION_MINUTES) {
            throw new IllegalArgumentException(
                    "Задача не может занимать больше " + SupportTask.MAX_TASK_DURATION_MINUTES
                            + " минут — один человек на линии не тратит на одно обращение больше времени");
        }
    }

    /**
     * Конфликты разрешаются отдельно для каждого оператора — у каждого своя
     * независимая шкала времени. Задачи разных операторов друг другу не мешают,
     * даже если по времени пересекаются: их обрабатывают разные люди параллельно.
     * Неадресованные задачи (operator == null, висят в общем списке) в разрешении
     * конфликтов не участвуют — у них ещё нет места в чьём-либо расписании.
     */
    private void resolveOverlaps() {
        Map<Long, List<SupportTask>> byOperator = repository.findAllByOrderByStartTimeAsc().stream()
                .filter(task -> task.getOperator() != null)
                .collect(Collectors.groupingBy(task -> task.getOperator().getId()));

        for (List<SupportTask> operatorTasks : byOperator.values()) {
            resolveOverlapsForOneOperator(operatorTasks);
        }
    }

    private void resolveOverlapsForOneOperator(List<SupportTask> tasks) {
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
