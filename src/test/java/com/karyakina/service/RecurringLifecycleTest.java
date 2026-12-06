package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Независимые транзакции: повтор после перечитывания, ожидание, пропуски и гонка запусков. */
@SpringBootTest
class RecurringLifecycleTest {
    @Autowired RecurringPlacementService placement;
    @Autowired RecurringTaskDefinitionRepository definitions;
    @Autowired SupportTaskRepository tasks;
    @Autowired UserRepository users;
    @Autowired ScheduleService schedule;
    @Autowired ScheduleImportService imports;
    @Autowired PlatformTransactionManager manager;
    private final LocalDateTime start = LocalDateTime.of(2035, 6, 4, 9, 0);

    private record Fixture(Long owner, Long operator, Long definition, String title) {}
    private Fixture create(RecurrenceUnit unit, int interval) {
        String title = "cycle71_" + UUID.randomUUID();
        User owner = users.save(new User("owner71_" + UUID.randomUUID(), "test-unused", User.Role.ADMIN));
        User operator = users.save(new User("op71_" + UUID.randomUUID(), "test-unused", User.Role.OPERATOR));
        var definition = placement.registerRecurringPlanned(title, 15, "123", 2, operator.getId(),
                owner.getId(), interval, unit, null, start, "Описание сохраняется в каждом повторе");
        return new Fixture(owner.getId(), operator.getId(), definition.getId(), title);
    }
    private java.util.List<SupportTask> instances(Fixture f) {
        return tasks.findAll().stream().filter(task -> f.title().equals(task.getTitle())).toList();
    }
    private void finishFirst(Fixture f) {
        var first = instances(f).getFirst();
        assertEquals(TaskStatus.ASSIGNED, first.getStatus());
        assertEquals(f.operator(), first.getOperator().getId());
        schedule.completeTask(first.getId(), f.operator());
    }

    @Test void persistsNextOccurrenceAndWaitsForCompletion() {
        var f = create(RecurrenceUnit.DAY, 1);
        assertEquals(start.plusDays(1), definitions.findById(f.definition()).orElseThrow().getNextDueAt());
        assertEquals(0, placement.placeDueRecurringTasks(start.plusDays(2), f.owner()));
        assertTrue(placement.pendingDefinitions(f.owner(), start.plusDays(2)).isEmpty());
        assertEquals(1, instances(f).size());
        finishFirst(f);
        assertEquals(1, placement.pendingDefinitions(f.owner(), start.plusDays(2)).size());
        assertEquals(1, placement.placeDueRecurringTasks(start.plusDays(2), f.owner()));
        var created = instances(f);
        assertEquals(2, created.size());
        assertTrue(created.stream().allMatch(task -> task.getDescription().contains("Описание")));
        assertTrue(created.stream().allMatch(task -> f.definition().equals(task.getRecurringDefinitionId())));
        assertEquals(start.plusDays(3), definitions.findById(f.definition()).orElseThrow().getNextDueAt());
    }

    @Test void downtimeCreatesOneCurrentOccurrenceAndKeepsTimeOfDay() {
        var f = create(RecurrenceUnit.HOUR, 2);
        finishFirst(f);
        assertEquals(1, placement.placeDueRecurringTasks(start.plusDays(3).plusMinutes(30), f.owner()));
        var last = instances(f).stream().max(java.util.Comparator.comparing(SupportTask::getId)).orElseThrow();
        assertEquals(start.plusDays(3), last.getRecurrenceScheduledAt());
        assertEquals(start.plusDays(3).plusHours(2), definitions.findById(f.definition()).orElseThrow().getNextDueAt());
        assertEquals(0, placement.placeDueRecurringTasks(start.plusDays(3).plusMinutes(30), f.owner()));
        assertEquals(2, instances(f).size());
    }

    @Test void scheduleShiftDoesNotMoveNextRepeat() {
        var f = create(RecurrenceUnit.DAY, 1);
        var first = instances(f).getFirst();
        // Изменение размещения экземпляра не должно менять календарь его шаблона.
        new TransactionTemplate(manager).executeWithoutResult(tx ->
                tasks.findById(first.getId()).orElseThrow().setStartTime(start.plusDays(5)));
        assertEquals(start.plusDays(1), definitions.findById(f.definition()).orElseThrow().getNextDueAt());
        finishFirst(f);
        assertEquals(1, placement.placeDueRecurringTasks(start.plusDays(6).plusHours(1), f.owner()));
        assertEquals(start.plusDays(7), definitions.findById(f.definition()).orElseThrow().getNextDueAt());
    }

    @Test void concurrentDistributionCreatesOneInstance() throws Exception {
        var f = create(RecurrenceUnit.DAY, 1);
        finishFirst(f);
        var workers = Executors.newFixedThreadPool(2);
        var go = new CountDownLatch(1);
        try {
            Callable<Integer> run = () -> { go.await(); return placement.placeDueRecurringTasks(start.plusDays(1), f.owner()); };
            var a = workers.submit(run);
            var b = workers.submit(run);
            go.countDown();
            assertEquals(1, a.get(20, TimeUnit.SECONDS) + b.get(20, TimeUnit.SECONDS));
            assertEquals(2, instances(f).size());
        } finally { workers.shutdownNow(); }
    }

    @Test void importedQueueBelongsToOwnerAndClearsAfterPlacement() {
        User owner = users.save(new User("import71_" + UUID.randomUUID(), "test-unused", User.Role.ADMIN));
        User other = users.save(new User("other71_" + UUID.randomUUID(), "test-unused", User.Role.ADMIN));
        String title = "import71_" + UUID.randomUUID();
        String csv = "type,title,duration_minutes,date,interval_months\nRECURRING," + title + ",15,,1\n";
        var file = new org.springframework.mock.web.MockMultipartFile("file", "tasks.csv", "text/csv",
                csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            imports.importFile(file, owner);
            definitions.findAll().stream().filter(def -> title.equals(def.getTitle()))
                    .forEach(def -> def.setNextDueDate(start.toLocalDate()));
        });
        assertEquals(1, placement.pendingDefinitions(owner.getId(), start).size());
        assertTrue(placement.pendingDefinitions(other.getId(), start).isEmpty());
        assertEquals(0, placement.placeDueRecurringTasks(start, other.getId()));
        assertEquals(1, placement.placeDueRecurringTasks(start, owner.getId()));
        assertTrue(placement.pendingDefinitions(owner.getId(), start.plusMonths(2)).isEmpty());
        assertEquals(1, tasks.findAll().stream().filter(task -> title.equals(task.getTitle())).count());
    }

    @Test void concurrentFixedImportDistributionPublishesOneTask() throws Exception {
        User owner = users.save(new User("fixed72_" + UUID.randomUUID(), "test-unused", User.Role.ADMIN));
        String title = "fixed72_" + UUID.randomUUID();
        var file = new org.springframework.mock.web.MockMultipartFile("file","tasks.csv","text/csv",
                ("type,title,duration_minutes,date,interval_months\nFIXED," + title + ",15,2035-06-04T09:00,\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        imports.importFile(file,owner);
        var workers = Executors.newFixedThreadPool(2);
        var go = new CountDownLatch(1);
        try {
            Callable<Integer> run = () -> { go.await(); return imports.distributeFixed(owner); };
            var a = workers.submit(run); var b = workers.submit(run); go.countDown();
            assertEquals(1, a.get(20,TimeUnit.SECONDS) + b.get(20,TimeUnit.SECONDS));
            assertEquals(1,tasks.findAll().stream().filter(task -> title.equals(task.getTitle())).count());
            assertTrue(imports.pending(owner.getId()).isEmpty());
        } finally { workers.shutdownNow(); }
    }

    @Test void failureIsVisibleAndDoesNotBlockAnotherOwnedDefinition() {
        var f = create(RecurrenceUnit.DAY, 1);
        finishFirst(f);
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            var invalid = new RecurringTaskDefinition("invalid71_" + UUID.randomUUID(), 15, 1, null);
            invalid.setCreatedBy(users.findById(f.owner()).orElseThrow());
            invalid.setNextDueDate(start.toLocalDate());
            definitions.save(invalid);
        });
        var result = placement.distributeDueRecurringTasks(start.plusDays(1), f.owner());
        assertEquals(1, result.placed());
        assertEquals(1, result.failures().size());
        assertTrue(result.failures().getFirst().reason().contains("периодичность"));
        assertTrue(placement.distributeDueRecurringTasks(start.plusDays(1), f.owner() + 100000).failures().isEmpty());
    }
}
