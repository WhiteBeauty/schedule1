package com.karyakina.service;

import com.karyakina.domain.RecurringTaskDefinition;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import com.karyakina.repository.SupportTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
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

    private final RecurringTaskDefinitionRepository definitionRepository;
    private final SupportTaskRepository taskRepository;
    private final ScheduleService scheduleService;

    public RecurringPlacementService(RecurringTaskDefinitionRepository definitionRepository,
                                      SupportTaskRepository taskRepository,
                                      ScheduleService scheduleService) {
        this.definitionRepository = definitionRepository;
        this.taskRepository = taskRepository;
        this.scheduleService = scheduleService;
    }

    @Transactional
    public int placeDueRecurringTasks() {
        return placeDueRecurringTasks(LocalDate.now());
    }

    /**
     * @param referenceDate "сегодня" с точки зрения алгоритма — вынесено
     *                       параметром, чтобы логика не зависела от системных
     *                       часов и её можно было детерминированно тестировать.
     */
    @Transactional
    public int placeDueRecurringTasks(LocalDate referenceDate) {
        int placedCount = 0;

        for (RecurringTaskDefinition definition : definitionRepository.findAll()) {
            if (definition.getNextDueDate() != null && definition.getNextDueDate().isAfter(referenceDate)) {
                continue;
            }

            LocalDate windowStart = definition.getNextDueDate() != null ? definition.getNextDueDate() : referenceDate;
            LocalDate windowEnd = windowStart.plusMonths(definition.getIntervalMonths());

            LocalDate targetDay = pickLeastBusyWorkingDay(windowStart, windowEnd);
            if (targetDay == null) {
                continue;
            }

            SupportTask task = new SupportTask(definition.getTitle(), TaskType.PLANNED,
                    targetDay.atTime(WorkCalendar.WORK_START), definition.getDurationMinutes());
            scheduleService.addPlannedTask(task);

            definition.setNextDueDate(task.getStartTime().toLocalDate().plusMonths(definition.getIntervalMonths()));
            placedCount++;
        }

        return placedCount;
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
            if (!WorkCalendar.isWorkingDay(day.atStartOfDay())) {
                continue;
            }
            int load = loadByDay.getOrDefault(day, 0);
            if (load < bestLoad) {
                bestLoad = load;
                best = day;
            }
        }

        return best;
    }
}
