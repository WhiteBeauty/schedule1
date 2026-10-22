package com.karyakina.component;

import com.karyakina.domain.RecurrenceUnit;
import com.karyakina.domain.RecurringTaskDefinition;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Сам @Scheduled-триггер (реальное время 02:00) в юните не проверить —
 * тут важно убедиться, что метод, который таймер будет вызывать, реально
 * распределяет задачи, если его вызвать напрямую.
 */
@SpringBootTest
@Transactional
class RecurringTaskSchedulerTest {

    @Autowired
    private RecurringTaskScheduler scheduler;

    @Autowired
    private RecurringTaskDefinitionRepository definitionRepository;

    @Test
    void distributeDueRecurringTasksPlacesDueDefinitions() {
        RecurringTaskDefinition definition = definitionRepository.save(
                new RecurringTaskDefinition("Автораспределение", 15, 1, RecurrenceUnit.MONTH));

        scheduler.distributeDueRecurringTasks();

        RecurringTaskDefinition reloaded = definitionRepository.findById(definition.getId()).orElseThrow();
        assertNotNull(reloaded.getNextDueDate());
    }
}
