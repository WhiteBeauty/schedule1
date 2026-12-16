package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import java.time.*;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Отдельные дневные слоты не меняют исходное начало, срок и число заявок. */
@Service
public class DailyPlanningService {
    private final SupportTaskRepository tasks;
    private final OperatorCalendar calendar;
    private final TaskDailyWorkRepository work;
    private final SettingsService settings;
    private final Clock clock;
    private final UserRepository users;
    public DailyPlanningService(SupportTaskRepository tasks, OperatorCalendar calendar,
        TaskDailyWorkRepository work, SettingsService settings, Clock clock, UserRepository users) {
        this.tasks = tasks;
        this.calendar = calendar;
        this.work = work;
        this.settings = settings;
        this.clock = clock;
        this.users = users;
    }
    private record Slot(LocalDateTime start, LocalDateTime end) {}
    public void plan(List<SupportTask> assigned, LocalDate today) {
        if (assigned.isEmpty())
            return;
        User operator = assigned.getFirst().getOperator();
        if (operator == null)
            return;
        var busy = new HashMap<LocalDate, List<Slot>>();
        var ordered =
            assigned.stream()
                .filter(task -> task.getStatus() == TaskStatus.ASSIGNED && task.getStartTime() != null)
                .sorted(Comparator.comparingInt(SupportTask::getPriority)
                            .reversed()
                            .thenComparing(task -> !task.getStartTime().toLocalDate().isBefore(today))
                            .thenComparing(SupportTask::getCompletionDeadline,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(SupportTask::getStartTime)
                            .thenComparing(SupportTask::getId))
                .toList();
        for (var task : ordered) {
            var now = LocalDateTime.now(clock);
            if (task.getClaimedAt() != null && !task.getStartTime().isAfter(now)
                && !work.existsByTaskIdAndOperatorIdAndWorkDate(task.getId(), operator.getId(), today)) {
                var began = task.getClaimedAt().toLocalDate().equals(today)
                    ? task.getClaimedAt()
                    : calendar.window(operator, today).start();
                work.save(new TaskDailyWork(task, began));
            }
            // Существующие сроки сохраняются: новая семантика дней применяется при создании/изменении.
            if (task.getEstimatedWorkMinutes() == null) {
                task.setCompletionDueAt(task.getCompletionDeadline());
                task.setEstimatedWorkMinutes(
                    task.getDurationMonths() != null || task.getDurationMinutes() >= 1440
                        ? settings.getDefaultWorkMinutes()
                        : task.getDurationMinutes());
            }
            int remaining = task.getRemainingWorkMinutes() == null ? task.getEstimatedWorkMinutes()
                                                                   : task.getRemainingWorkMinutes();
            if (task.getScheduledDay() != null && task.getScheduledDay().isBefore(today)
                && task.getScheduledStart() != null && task.getScheduledEnd() != null) {
                long planned = Duration.between(task.getScheduledStart(), task.getScheduledEnd()).toMinutes();
                remaining = (int) Math.max(0, remaining - planned);
            } else if (task.getScheduledDay() == null && task.getStartTime().toLocalDate().isBefore(today)) {
                var previous = calendar.window(operator, task.getStartTime().toLocalDate());
                var from =
                    task.getStartTime().isAfter(previous.start()) ? task.getStartTime() : previous.start();
                long available = Math.max(0, Duration.between(from, previous.end()).toMinutes());
                remaining = (int) Math.max(0, remaining - available);
            }
            if (remaining == 0)
                remaining = settings.getDefaultWorkMinutes();
            task.setPlanningConflict(null);
            LocalDate day =
                task.getStartTime().toLocalDate().isBefore(today) ? today : task.getStartTime().toLocalDate();
            if (work.existsByTaskIdAndOperatorIdAndWorkDate(task.getId(), operator.getId(), today))
                day = today;
            var todayMark =
                work.findByTaskIdAndOperatorIdAndWorkDate(task.getId(), operator.getId(), today).orElse(null);
            if (todayMark != null
                && !todayMark.getStartedAt().isBefore(calendar.window(operator, today).end())) {
                // Явное начало после смены допустимо. Оно не должно исчезать в завтрашнем дне.
                var occupied = busy.computeIfAbsent(today, key -> new ArrayList<>());
                var latest = occupied.stream()
                                 .map(Slot::end)
                                 .max(Comparator.naturalOrder())
                                 .orElse(todayMark.getStartedAt());
                var start = task.getPriority() < 6 && latest.isAfter(todayMark.getStartedAt())
                    ? latest
                    : todayMark.getStartedAt();
                var end = start.plusMinutes(Math.min(remaining, settings.getDefaultWorkMinutes()));
                if (occupied.stream().anyMatch(
                        slot -> start.isBefore(slot.end()) && end.isAfter(slot.start())))
                    task.setPlanningConflict("Пересечение работы, начатой вне смены");
                occupied.add(new Slot(start, end));
                task.plan(start, end, remaining);
                continue;
            }
            if (task.getPriority() >= 6) {
                var start = day.atTime(task.getStartTime().toLocalTime());
                var window = calendar.window(operator, day);
                long capacity = !start.isBefore(window.start()) && start.isBefore(window.end())
                    ? Duration.between(start, window.end()).toMinutes()
                    : window.minutes();
                var end = start.plusMinutes(Math.min(remaining, capacity));
                var slots = busy.computeIfAbsent(day, key -> new ArrayList<>());
                if (slots.stream().anyMatch(slot -> start.isBefore(slot.end()) && end.isAfter(slot.start())))
                    task.setPlanningConflict(
                        "Пересечение фиксированных заявок приоритета 6–7. Начало автоматически не сдвигается");
                slots.add(new Slot(start, end));
                task.plan(start, end, remaining);
            } else {
                boolean placed = false;
                for (int attempt = 0; attempt < 1 && !placed; attempt++, day = day.plusDays(1)) {
                    var window = calendar.window(operator, day);
                    var cursor = window.start();
                    if (!task.getStartTime().toLocalDate().isBefore(today)
                        && day.equals(task.getStartTime().toLocalDate())
                        && task.getStartTime().isAfter(cursor))
                        cursor = task.getStartTime();
                    var occupied = busy.computeIfAbsent(day, key -> new ArrayList<>());
                    var sorted = occupied.stream().sorted(Comparator.comparing(Slot::start)).toList();
                    LocalDateTime endOfGap = window.end();
                    for (var slot : sorted) {
                        if (!slot.end().isAfter(cursor))
                            continue;
                        if (slot.start().isAfter(cursor)) {
                            endOfGap = slot.start().isBefore(window.end()) ? slot.start() : window.end();
                            break;
                        }
                        cursor = slot.end();
                    }
                    if (cursor.isBefore(endOfGap)) {
                        long capacity = Duration.between(cursor, endOfGap).toMinutes();
                        if (capacity > 0) {
                            var end = cursor.plusMinutes(Math.min(remaining, capacity));
                            occupied.add(new Slot(cursor, end));
                            task.plan(cursor, end, remaining);
                            placed = true;
                        }
                    }
                }
                if (!placed)
                    task.setPlanningConflict(
                        "В выбранном дне нет свободного времени. Проверьте часы оператора и фиксированные заявки");
            }
        }
    }
    @Transactional
    public void startedToday(Long id, User actor) {
        Long operatorId = tasks.findOperatorId(id).orElseThrow(
            () -> new IllegalArgumentException("Начать можно только взятую заявку"));
        users.findLockedById(operatorId)
            .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        tasks.findAssignedForUpdate(operatorId);
        var task =
            tasks.findLockedById(id).orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
        if (task.getStatus() != TaskStatus.ASSIGNED || task.getOperator() == null)
            throw new IllegalArgumentException("Начать можно только взятую заявку");
        if (actor.getRole() != User.Role.ADMIN && !actor.getId().equals(task.getOperator().getId()))
            throw new AccessDeniedException("Начало отмечает исполнитель");
        var now = LocalDateTime.now(clock);
        if (!work.existsByTaskIdAndOperatorIdAndWorkDate(id, task.getOperator().getId(), now.toLocalDate()))
            work.save(new TaskDailyWork(task, now));
        plan(tasks.findAssignedForUpdate(task.getOperator().getId()), now.toLocalDate());
    }
    public List<TaskDailyWork> history(Long id) {
        return work.findAllByTaskIdIn(List.of(id))
            .stream()
            .sorted(Comparator.comparing(TaskDailyWork::getStartedAt).reversed())
            .toList();
    }
    public boolean isStartedToday(SupportTask task) {
        return task.getOperator() != null
            && work.existsByTaskIdAndOperatorIdAndWorkDate(
                task.getId(), task.getOperator().getId(), LocalDate.now(clock));
    }
}
