package com.karyakina.service;

import com.karyakina.domain.RecurrenceUnit;
import com.karyakina.domain.RecurringTaskDefinition;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Расставляет повторяющиеся задачи (RecurringTaskDefinition) по расписанию.
 * Для каждой ищет наименее загруженный рабочий день в пределах допустимого
 * окна (интервал в месяцах от даты, когда задача "созрела"), чтобы плановые
 * работы не скапливались на одних и тех же датах. Это отличается от срочных
 * заявок: те просто встают по мере поступления и заполняют текущий день
 * до упора — там очередь важнее, чем равномерность.
 */
@Service
public class RecurringPlacementService {

    private static final Logger log = LoggerFactory.getLogger(RecurringPlacementService.class);

    private final RecurringTaskDefinitionRepository definitionRepository;
    private final SupportTaskRepository taskRepository;
    private final ScheduleService scheduleService;
    private final UserRepository userRepository;
    private final org.springframework.transaction.support.TransactionTemplate transactions;
    private final java.time.Clock clock;

    public RecurringPlacementService(RecurringTaskDefinitionRepository definitionRepository,
                                      SupportTaskRepository taskRepository,
                                      ScheduleService scheduleService,
                                      UserRepository userRepository,
                                      org.springframework.transaction.PlatformTransactionManager transactionManager,
                                      java.time.Clock clock) {
        this.definitionRepository = definitionRepository;
        this.taskRepository = taskRepository;
        this.scheduleService = scheduleService;
        this.userRepository = userRepository;
        this.transactions = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Регистрирует новую циклическую плановую работу по чекбоксу «Цикличная» в
     * форме — сразу создаёт первый экземпляр (адресованный конкретному оператору,
     * как и любая плановая задача) и заводит определение цикла для последующих.
     * Валидация — те же правила, что у обычной плановой заявки.
     */
    @Transactional
    public RecurringTaskDefinition registerRecurringPlanned(String title, int durationMinutes, String department,
                                                              int priority, Long addressedToId, Long createdById,
                                                              int intervalAmount, RecurrenceUnit recurrenceUnit) {
        return registerRecurringPlanned(title, durationMinutes, department, priority, addressedToId,
                createdById, intervalAmount, recurrenceUnit, null, null);
    }

    @Transactional
    public RecurringTaskDefinition registerRecurringPlanned(String title, int durationMinutes, String department,
                                                              int priority, Long addressedToId, Long createdById,
                                                              int intervalAmount, RecurrenceUnit recurrenceUnit, Integer durationMonths, LocalDateTime start) {
        scheduleService.validateTitle(title);
        scheduleService.validateDuration(durationMinutes);
        scheduleService.validatePriority(priority);
        scheduleService.validateDepartment(department);
        validateIntervalAmount(intervalAmount);

        User operator = scheduleService.requireOperator(addressedToId);
        User createdBy = createdById != null
                ? userRepository.findById(createdById).orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"))
                : null;

        RecurringTaskDefinition definition = new RecurringTaskDefinition(title, durationMinutes, intervalAmount, recurrenceUnit);
        definition.setDurationMonths(durationMonths);
        definition.setDepartment(department);
        definition.setPriority(priority);
        definition.setAddressedTo(operator);
        definition.setCreatedBy(createdBy);
        definitionRepository.save(definition);

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime firstStart = start == null ? now : start;
        placeOneInstance(definition, firstStart.toLocalDate(), firstStart);
        return definition;
    }

    public int placeDueRecurringTasks() {
        return placeDueRecurringTasks(LocalDateTime.now(clock), null);
    }

    /**
     * @param referenceDate "сегодня" с точки зрения алгоритма — вынесено
     *                       параметром, чтобы логика не зависела от системных
     *                       часов и её можно было детерминированно тестировать.
     */
    public int placeDueRecurringTasks(LocalDate referenceDate) {
        return placeDueRecurringTasks(referenceDate.atTime(WorkCalendar.WORK_START), null);
    }

    public int placeDueRecurringTasks(LocalDateTime now, Long ownerId) {
        int placedCount = 0;

        // Каждое определение обрабатывается независимо и ошибки в одном (например,
        // адресованный оператор был удалён, или битые данные из старого импорта)
        // не должны останавливать распределение остальных — раньше необработанное
        // исключение в середине цикла откатывало ВЕСЬ @Transactional-метод целиком,
        // и ни одна из задач в этом запуске не размещалась, даже те, что были в
        // порядке (баг из фидбэка Елизаветы "задачи не распределяются", день 46).
        for (RecurringTaskDefinition definition : definitionRepository.findAll()) {
            if (!definition.isDue(now)) continue;
            try {
                Boolean placed = transactions.execute(status -> definitionRepository.lockById(definition.getId())
                        .filter(current -> ownerId == null || (current.getCreatedBy() != null
                                && ownerId.equals(current.getCreatedBy().getId())))
                        .filter(current -> current.isDue(now))
                        .map(current -> placeOneInstance(current, now.toLocalDate(),
                                current.isSubdaily() ? now.truncatedTo(ChronoUnit.MINUTES) : null)).orElse(false));
                if (Boolean.TRUE.equals(placed)) {
                    placedCount++;
                }
            } catch (RuntimeException e) {
                log.warn("Не удалось разместить повторяющуюся задачу '{}' (id={}): {}",
                        definition.getTitle(), definition.getId(), e.getMessage());
            }
        }

        return placedCount;
    }

    /**
     * Размещает один экземпляр цикла в наименее загруженный рабочий день окна
     * [windowStart, windowEnd), где windowEnd — следующая дата по periodicности
     * ({@link RecurringTaskDefinition#advanceDate}). Если адресат определён
     * (createdBy/addressedTo из формы) — задача адресуется ему напрямую, иначе
     * (импорт из файла, без человека-инициатора) — автоподбор наименее
     * загруженного оператора, как раньше.
     */
    private boolean placeOneInstance(RecurringTaskDefinition definition, LocalDate referenceDate,
                                     LocalDateTime requestedStart) {
        LocalDate windowStart = referenceDate;
        LocalDate windowEnd = definition.advanceDate(windowStart);
        // Защита от "застрявших" определений со старых данных, где интервал мог
        // быть 0 (до валидации, добавленной в день 46) — тогда windowEnd совпадал
        // бы с windowStart, окно было бы пустым, и место никогда бы не находилось,
        // а nextDueDate оставался бы null навсегда (т.е. "всегда пора", но
        // разместить некуда). Гарантируем окно минимум в один день.
        if (!windowEnd.isAfter(windowStart)) {
            windowEnd = windowStart.plusDays(1);
        }

        LocalDate targetDay = requestedStart == null ? pickLeastBusyWorkingDay(windowStart, windowEnd) : requestedStart.toLocalDate();
        if (targetDay == null) {
            return false;
        }

        SupportTask task = new SupportTask(definition.getTitle(), TaskType.PLANNED,
                requestedStart != null ? requestedStart : targetDay.atTime(WorkCalendar.WORK_START), definition.getDurationMinutes());
        task.setDurationMonths(definition.getDurationMonths());
        task.setDepartment(definition.getDepartment());
        task.setPriority(definition.getPriority());
        task.setCreatedBy(definition.getCreatedBy());

        if (definition.getAddressedTo() != null) {
            scheduleService.addRecurringInstance(task, definition.getAddressedTo().getId());
        } else {
            scheduleService.addPlannedTask(task);
        }

        LocalDate scheduledDay = task.getStartTime().toLocalDate();
        if (definition.isSubdaily()) {
            var unit = definition.getRecurrenceUnit() == RecurrenceUnit.MINUTE ? ChronoUnit.MINUTES : ChronoUnit.HOURS;
            LocalDateTime next = task.getStartTime().plus(Math.max(1, definition.getIntervalAmount()), unit);
            definition.setNextDueAt(next);
            definition.setNextDueDate(next.toLocalDate());
        } else {
            LocalDate next = definition.advanceDate(scheduledDay);
            definition.setNextDueDate(next.isAfter(scheduledDay) ? next : scheduledDay.plusDays(1));
        }
        return true;
    }

    private void validateIntervalAmount(int intervalAmount) {
        if (intervalAmount < 1) {
            throw new IllegalArgumentException("Периодичность должна быть не меньше 1");
        }
    }

    private LocalDate pickLeastBusyWorkingDay(LocalDate from, LocalDate to) {
        List<SupportTask> existing = taskRepository.findAllByStartTimeBetween(from.atStartOfDay(), to.atStartOfDay());

        Map<LocalDate, Integer> loadByDay = new HashMap<>();
        for (SupportTask task : existing) {
            LocalDate day = task.getStartTime().toLocalDate();
            loadByDay.merge(day, task.getDurationMinutes(), Integer::sum);
        }

        LocalDate best = null;
        int bestLoad = Integer.MAX_VALUE;

        for (LocalDate day = from; day.isBefore(to); day = day.plusDays(1)) {
            int load = loadByDay.getOrDefault(day, 0);
            if (load < bestLoad) {
                bestLoad = load;
                best = day;
            }
        }

        return best;
    }
}
