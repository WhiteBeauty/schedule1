package com.karyakina.service;

import com.karyakina.domain.RecurrenceUnit;
import com.karyakina.domain.RecurringTaskDefinition;
import com.karyakina.domain.SupportTask;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class RecurringPlacementServiceTest {

    @Autowired
    private RecurringPlacementService recurringPlacementService;

    @Autowired
    private RecurringTaskDefinitionRepository definitionRepository;

    @Autowired
    private ScheduleService scheduleService;

    private LocalDate referenceMonday;

    @BeforeEach
    void setUp() {
        referenceMonday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
    }

    @Test
    void distributesTwoDefinitionsOntoDifferentDaysInsteadOfClustering() {
        definitionRepository.save(new RecurringTaskDefinition("Проверка A", 15, 1, RecurrenceUnit.MONTH));
        definitionRepository.save(new RecurringTaskDefinition("Проверка B", 15, 1, RecurrenceUnit.MONTH));

        int placed = recurringPlacementService.placeDueRecurringTasks(referenceMonday);
        assertEquals(2, placed);

        List<SupportTask> tasks = scheduleService.getTasks();
        LocalDate dayA = findByTitle(tasks, "Проверка A").getStartTime().toLocalDate();
        LocalDate dayB = findByTitle(tasks, "Проверка B").getStartTime().toLocalDate();

        assertNotEquals(dayA, dayB);
    }

    @Test
    void setsNextDueDateAfterPlacementForMonthUnit() {
        RecurringTaskDefinition definition = definitionRepository.save(
                new RecurringTaskDefinition("Аудит", 20, 2, RecurrenceUnit.MONTH));

        recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        RecurringTaskDefinition reloaded = definitionRepository.findById(definition.getId()).orElseThrow();
        assertNotNull(reloaded.getNextDueDate());
        assertTrue(reloaded.getNextDueDate().isAfter(referenceMonday.plusMonths(1)));
    }

    @Test
    void setsNextDueDateAfterPlacementForDayUnit() {
        RecurringTaskDefinition definition = definitionRepository.save(
                new RecurringTaskDefinition("Полив", 10, 3, RecurrenceUnit.DAY));

        recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        RecurringTaskDefinition reloaded = definitionRepository.findById(definition.getId()).orElseThrow();
        assertNotNull(reloaded.getNextDueDate());
        // окно поиска дня — [referenceMonday, referenceMonday+3), значит nextDueDate не дальше +3+3 дней
        assertTrue(reloaded.getNextDueDate().isBefore(referenceMonday.plusDays(7)));
    }

    @Test
    void setsNextDueDateAfterPlacementForYearUnit() {
        RecurringTaskDefinition definition = definitionRepository.save(
                new RecurringTaskDefinition("Годовой техосмотр", 20, 1, RecurrenceUnit.YEAR));

        recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        RecurringTaskDefinition reloaded = definitionRepository.findById(definition.getId()).orElseThrow();
        assertNotNull(reloaded.getNextDueDate());
        assertTrue(reloaded.getNextDueDate().isAfter(referenceMonday.plusMonths(11)));
    }

    @Test
    void minuteAndHourUnitsRoundUpToNextDayBecauseDistributionRunsOnceADay() {
        RecurringTaskDefinition definition = definitionRepository.save(
                new RecurringTaskDefinition("Проверка датчика", 5, 30, RecurrenceUnit.MINUTE));

        recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        RecurringTaskDefinition reloaded = definitionRepository.findById(definition.getId()).orElseThrow();
        assertNotNull(reloaded.getNextDueDate());
        // окно для поиска дня размещения — всего один день (from..from+1), раньше следующего дня не продвинется
        assertTrue(reloaded.getNextDueDate().isAfter(referenceMonday));
    }

    @Test
    void definitionNotYetDueIsSkipped() {
        RecurringTaskDefinition definition = new RecurringTaskDefinition("Позже", 15, 1, RecurrenceUnit.MONTH);
        definition.setNextDueDate(referenceMonday.plusYears(1));
        definitionRepository.save(definition);

        int placed = recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        assertEquals(0, placed);
    }

    private SupportTask findByTitle(List<SupportTask> tasks, String title) {
        return tasks.stream()
                .filter(task -> task.getTitle().equals(title))
                .findFirst()
                .orElseThrow();
    }
}
