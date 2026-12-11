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
    private final SettingsService settings;
    private final UserRepository userRepository;
    private final org.springframework.transaction.support.TransactionTemplate transactions;
    private final java.time.Clock clock;
    private static final List<com.karyakina.domain.TaskStatus> ACTIVE_STATUSES = List.of(
            com.karyakina.domain.TaskStatus.ASSIGNED, com.karyakina.domain.TaskStatus.UNASSIGNED,
            com.karyakina.domain.TaskStatus.PENDING_APPROVAL, com.karyakina.domain.TaskStatus.PLACEMENT_PENDING);

    @Transactional(readOnly = true)
    public List<RecurringTaskDefinition> pendingDefinitions(Long ownerId, LocalDateTime now) {
        var active = taskRepository.findActiveRecurringDefinitionIds(ACTIVE_STATUSES);
        return definitionRepository.findAll().stream()
                .filter(def -> def.getCreatedBy() != null && ownerId.equals(def.getCreatedBy().getId()))
                .filter(def -> def.getPlacementFailure() == null && def.isDue(now) && !active.contains(def.getId())).toList();
    }

    public RecurringPlacementService(RecurringTaskDefinitionRepository definitionRepository,
                                      SupportTaskRepository taskRepository,
                                      ScheduleService scheduleService,
                                      UserRepository userRepository,
                                      org.springframework.transaction.PlatformTransactionManager transactionManager,
                                      java.time.Clock clock,SettingsService settings) {
        this.definitionRepository = definitionRepository;
        this.taskRepository = taskRepository;
        this.scheduleService = scheduleService;
        this.settings=settings;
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
        return registerRecurringPlanned(title, durationMinutes, department, priority, addressedToId,
                createdById, intervalAmount, recurrenceUnit, durationMonths, start, null);
    }

    @Transactional
    public RecurringTaskDefinition registerRecurringPlanned(String title, int durationMinutes, String department,
            int priority, Long addressedToId, Long createdById, int intervalAmount, RecurrenceUnit recurrenceUnit,
            Integer durationMonths, LocalDateTime start, String description) {
        return registerRecurringPlanned(title,durationMinutes,department,priority,addressedToId,createdById,intervalAmount,recurrenceUnit,durationMonths,start,description,null,null,null);
    }
    @Transactional
    public RecurringTaskDefinition registerRecurringPlanned(String title,int durationMinutes,String department,
            int priority,Long addressedToId,Long createdById,int intervalAmount,RecurrenceUnit recurrenceUnit,
            Integer durationMonths,LocalDateTime start,String description,Integer estimatedMinutes,LocalDateTime firstDue,RecurrenceUnit deadlineUnit){

        if (recurrenceUnit == null) throw new IllegalArgumentException("Укажите периодичность повторения");
        scheduleService.validateTitle(title);
        scheduleService.validateDuration(durationMinutes);
        scheduleService.validatePriority(priority);
        scheduleService.validateDepartment(department);
        validateIntervalAmount(intervalAmount);

        User operator = addressedToId==null?null:scheduleService.requireOperator(addressedToId);
        User createdBy = createdById != null
                ? userRepository.findById(createdById).orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"))
                : null;

        RecurringTaskDefinition definition = new RecurringTaskDefinition(title, durationMinutes, intervalAmount, recurrenceUnit);
        definition.setDescription(description);
        definition.setEstimatedWorkMinutes(estimatedMinutes==null?settings.getDefaultWorkMinutes():estimatedMinutes);
        definition.setFirstCompletionDueAt(firstDue);
        definition.setDeadlineUnit(deadlineUnit);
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
        return distributeDueRecurringTasks(now, ownerId).placed();
    }

    public record PlacementFailure(Long definitionId, String title, String reason) {}
    public record PlacementResult(int placed, List<PlacementFailure> failures) {}

    public PlacementResult retryDefinition(Long id, User actor) {
        var definition = definitionRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Шаблон не найден"));
        boolean owner = definition.getCreatedBy() != null && actor.getId().equals(definition.getCreatedBy().getId());
        boolean operator = definition.getAddressedTo() != null && actor.getId().equals(definition.getAddressedTo().getId());
        if (actor.getRole() != User.Role.ADMIN && !owner && !operator) {
            throw new org.springframework.security.access.AccessDeniedException("Нет доступа к этому шаблону");
        }
        return distributeDueRecurringTasks(now(), null, id);
    }

    private LocalDateTime now() { return LocalDateTime.now(clock); }

    public PlacementResult distributeDueRecurringTasks(LocalDateTime now, Long ownerId) {
        return distributeDueRecurringTasks(now, ownerId, null);
    }

    private PlacementResult distributeDueRecurringTasks(LocalDateTime now, Long ownerId, Long onlyId) {
        int placedCount = 0;
        var failures = new java.util.ArrayList<PlacementFailure>();

        // Каждое определение обрабатывается независимо и ошибки в одном (например,
        // адресованный оператор был удалён, или битые данные из старого импорта)
        // не должны останавливать распределение остальных — раньше необработанное
        // исключение в середине цикла откатывало ВЕСЬ @Transactional-метод целиком,
        // и ни одна из задач в этом запуске не размещалась, даже те, что были в
        // порядке (баг из фидбэка Елизаветы "задачи не распределяются", день 46).
        for (RecurringTaskDefinition definition : definitionRepository.findAll()) {
            if (onlyId != null && !onlyId.equals(definition.getId())) continue;
            if (!definition.isDue(now)) continue;
            try {
                Boolean placed = transactions.execute(status -> definitionRepository.lockById(definition.getId())
                        .filter(current -> ownerId == null || (current.getCreatedBy() != null
                                && ownerId.equals(current.getCreatedBy().getId())))
                        .filter(current -> current.isDue(now))
                        .filter(current -> !taskRepository.findActiveRecurringDefinitionIds(ACTIVE_STATUSES).contains(current.getId()))
                        .map(current -> {
                            try {
                                // До входа в сервис размещения можно безопасно проверить старые данные.
                                validateDefinition(current);
                            } catch (IllegalArgumentException e) {
                                current.placementFailed(e.getMessage(), now);
                                failures.add(new PlacementFailure(current.getId(), current.getTitle(), e.getMessage()));
                                return false;
                            }
                            LocalDateTime scheduled = current.getNextDueAt() != null
                                    ? latestOccurrence(current, now) : (current.isSubdaily() ? now.truncatedTo(ChronoUnit.MINUTES) : null);
                            boolean instancePlaced = placeOneInstance(current, now.toLocalDate(), scheduled);
                            if (instancePlaced) current.placementSucceeded();
                            else current.placementFailed("Не удалось выбрать день размещения", now);
                            return instancePlaced;
                        }).orElse(false));
                if (Boolean.TRUE.equals(placed)) {
                    placedCount++;
                }
            } catch (RuntimeException e) {
                String reason = e instanceof IllegalArgumentException ? e.getMessage()
                        : "Не удалось распределить. Проверьте данные шаблона и доступность исполнителя";
                transactions.executeWithoutResult(status -> definitionRepository.lockById(definition.getId())
                        .ifPresent(current -> current.placementFailed(reason, now)));
                failures.add(new PlacementFailure(definition.getId(), definition.getTitle(), reason));
                log.warn("Не удалось разместить повторяющуюся задачу '{}' (id={}): {}",
                        definition.getTitle(), definition.getId(), e.getMessage());
            }
        }

        return new PlacementResult(placedCount, List.copyOf(failures));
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
        LocalDateTime occurrence = requestedStart != null ? requestedStart : targetDay.atTime(WorkCalendar.WORK_START);
        task.setRecurringOccurrence(definition.getId(), occurrence);
        task.setDescription(definition.getDescription());
        task.setDurationMonths(definition.getDurationMonths());
        task.setRequestedDurationUnit(definition.getDeadlineUnit()==null?(definition.getDurationMonths()!=null?RecurrenceUnit.MONTH:RecurrenceUnit.MINUTE):definition.getDeadlineUnit());
        task.setEstimatedWorkMinutes(definition.getEstimatedWorkMinutes()==null?settings.getDefaultWorkMinutes():definition.getEstimatedWorkMinutes());
        task.setCompletionDueAt(definition.getFirstCompletionDueAt()!=null && definition.getNextDueAt()==null && definition.getNextDueDate()==null
                ?definition.getFirstCompletionDueAt():TaskTiming.relativeDeadline(task.getStartTime(),task.getDurationMinutes(),task.getDurationMonths(),definition.getDeadlineUnit()));
        task.setDepartment(definition.getDepartment());
        task.setPriority(definition.getPriority());
        task.setCreatedBy(definition.getCreatedBy());

        if (definition.getAddressedTo() != null) {
            scheduleService.addRecurringInstance(task, definition.getAddressedTo().getId());
        } else {
            scheduleService.addImportedTaskToPool(task);
        }

        // Период отсчитывается от календарного повтора, а не от сдвинутого начала работы.
        LocalDateTime next = advance(definition, occurrence);
        definition.setNextDueAt(next);
        definition.setNextDueDate(next.toLocalDate());
        return true;
    }

    private LocalDateTime advance(RecurringTaskDefinition definition, LocalDateTime from) {
        int amount = Math.max(1, definition.getIntervalAmount()); // старый импорт с нулевым интервалом
        return from.plus(amount, unit(definition));
    }

    private ChronoUnit unit(RecurringTaskDefinition definition) {
        return switch (definition.getRecurrenceUnit()) {
            case MINUTE -> ChronoUnit.MINUTES;
            case HOUR -> ChronoUnit.HOURS;
            case DAY -> ChronoUnit.DAYS;
            case MONTH -> ChronoUnit.MONTHS;
            case YEAR -> ChronoUnit.YEARS;
        };
    }

    private LocalDateTime latestOccurrence(RecurringTaskDefinition definition, LocalDateTime now) {
        LocalDateTime due = definition.getNextDueAt();
        int amount = Math.max(1, definition.getIntervalAmount());
        long steps = Math.max(0, unit(definition).between(due, now) / amount);
        LocalDateTime latest = due.plus(steps * amount, unit(definition));
        while (!advance(definition, latest).isAfter(now)) latest = advance(definition, latest);
        return latest;
    }

    private void validateDefinition(RecurringTaskDefinition definition) {
        scheduleService.validateTitle(definition.getTitle());
        scheduleService.validateDuration(definition.getDurationMinutes());
        scheduleService.validatePriority(definition.getPriority());
        if (definition.getRecurrenceUnit() == null) {
            throw new IllegalArgumentException("Не указана периодичность");
        }
        if (definition.getAddressedTo() != null) {
            User operator = scheduleService.requireOperator(definition.getAddressedTo().getId());
            if (definition.getPriority() > operator.getMaxPriority()) {
                throw new IllegalArgumentException("Приоритет выше допуска адресованного оператора");
            }
            scheduleService.validateDepartment(definition.getDepartment());
        }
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
