package com.karyakina.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.karyakina.domain.RecurrenceUnit;
import com.karyakina.domain.RecurringTaskDefinition;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.User;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import com.karyakina.repository.UserRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class RecurringPlacementServiceTest {
    @Autowired private RecurringPlacementService recurringPlacementService;

    @Autowired private RecurringTaskDefinitionRepository definitionRepository;

    @Autowired private ScheduleService scheduleService;

    @Autowired private UserRepository userRepository;

    @Autowired private PasswordEncoder passwordEncoder;

    private LocalDate referenceMonday;

    @BeforeEach
    void setUp() {
        definitionRepository.findAll().forEach(definition -> definition.setPaused(true));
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
        RecurringTaskDefinition definition =
            definitionRepository.save(new RecurringTaskDefinition("Аудит", 20, 2, RecurrenceUnit.MONTH));

        recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        RecurringTaskDefinition reloaded = definitionRepository.findById(definition.getId()).orElseThrow();
        assertNotNull(reloaded.getNextDueDate());
        assertTrue(reloaded.getNextDueDate().isAfter(referenceMonday.plusMonths(1)));
    }

    @Test
    void setsNextDueDateAfterPlacementForDayUnit() {
        RecurringTaskDefinition definition =
            definitionRepository.save(new RecurringTaskDefinition("Полив", 10, 3, RecurrenceUnit.DAY));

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
    void minuteIntervalCreatesAnotherInstanceWhenDue() {
        RecurringTaskDefinition definition = definitionRepository.save(
            new RecurringTaskDefinition("Проверка датчика", 5, 30, RecurrenceUnit.MINUTE));

        recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        RecurringTaskDefinition reloaded = definitionRepository.findById(definition.getId()).orElseThrow();
        assertNotNull(reloaded.getNextDueDate());
        var first = findByTitle(scheduleService.getTasks(), "Проверка датчика");
        var next = reloaded.getNextDueAt();
        assertEquals(first.getStartTime().plusMinutes(30), next);
        assertEquals(0, recurringPlacementService.placeDueRecurringTasks(next.minusMinutes(1), null));
        assertEquals(0, recurringPlacementService.placeDueRecurringTasks(next, null));
        User claimant = userRepository.findByRole(User.Role.OPERATOR).getFirst();
        scheduleService.claimTask(first.getId(), claimant.getId());
        scheduleService.completeTask(first.getId(), claimant.getId());
        assertEquals(1, recurringPlacementService.placeDueRecurringTasks(next, null));
        assertEquals(0, recurringPlacementService.placeDueRecurringTasks(next, null));
    }

    @Test
    void definitionNotYetDueIsSkipped() {
        RecurringTaskDefinition definition =
            new RecurringTaskDefinition("Позже", 15, 1, RecurrenceUnit.MONTH);
        definition.setNextDueDate(referenceMonday.plusYears(1));
        definitionRepository.save(definition);

        int placed = recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        assertEquals(0, placed);
    }

    /**
     * День 46: раньше интервал 0 (баг старых импортированных данных до
     * валидации) давал пустое окно [from, from) — ни одного дня внутри —
     * и задача не размещалась НИКОГДА, nextDueDate оставался null навсегда.
     * Теперь окно гарантированно не короче одного дня.
     */
    @Test
    void zeroIntervalDefinitionFromOldDataStillGetsPlacedInsteadOfStallingForever() {
        definitionRepository.save(new RecurringTaskDefinition("Битый интервал", 15, 0, RecurrenceUnit.MONTH));

        int placed = recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        assertEquals(1, placed);
    }

    /**
     * День 46: раньше весь @Transactional-метод был одной транзакцией без
     * try/catch в цикле — если ОДНО определение падало с исключением (здесь:
     * адресат перестал быть оператором), откатывались успешные размещения
     * ВСЕХ остальных определений в этом же запуске. Теперь каждое определение
     * изолировано — плохое пропускается, остальные размещаются как обычно.
     */
    @Test
    void oneBrokenDefinitionDoesNotBlockOthersInTheSameBatch() {
        User demotedOperator = userRepository.save(
            new User("op_" + UUID.randomUUID(), passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        RecurringTaskDefinition broken =
            new RecurringTaskDefinition("Сломанная", 15, 1, RecurrenceUnit.MONTH);
        broken.setAddressedTo(demotedOperator);
        definitionRepository.save(broken);
        definitionRepository.save(new RecurringTaskDefinition("Рабочая", 15, 1, RecurrenceUnit.MONTH));

        // Админ сменил роль оператора уже после того, как цикл был заведён на него.
        demotedOperator.setRole(User.Role.USER);
        userRepository.save(demotedOperator);

        int placed = recurringPlacementService.placeDueRecurringTasks(referenceMonday);

        assertEquals(1, placed);
        List<SupportTask> tasks = scheduleService.getTasks();
        assertNotNull(findByTitle(tasks, "Рабочая"));
        assertThrows(java.util.NoSuchElementException.class, () -> findByTitle(tasks, "Сломанная"));
    }

    private SupportTask findByTitle(List<SupportTask> tasks, String title) {
        return tasks.stream().filter(task -> task.getTitle().equals(title)).findFirst().orElseThrow();
    }
}
