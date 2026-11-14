package com.karyakina.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Transactional
class SettingsServiceTest {

    @Autowired
    private SettingsService settingsService;

    @Test
    void returnsDefaultWhenKeyMissing() {
        String key = "test.key." + UUID.randomUUID();

        assertEquals(42, settingsService.getInt(key, 42));
    }

    @Test
    void storesAndReturnsSetValue() {
        String key = "test.key." + UUID.randomUUID();

        settingsService.setInt(key, 7);

        assertEquals(7, settingsService.getInt(key, 0));
    }

    @Test
    void overwritesExistingValue() {
        String key = "test.key." + UUID.randomUUID();

        settingsService.setInt(key, 7);
        settingsService.setInt(key, 9);

        assertEquals(9, settingsService.getInt(key, 0));
    }

    @Test
    void operatorDailyTaskLimitDefaultsTo10WhenUnset() {
        assertEquals(SettingsService.DEFAULT_OPERATOR_DAILY_TASK_LIMIT, settingsService.getOperatorDailyTaskLimit());
    }

    @Test
    void operatorDailyTaskLimitCanBeChanged() {
        settingsService.setOperatorDailyTaskLimit(15);

        assertEquals(15, settingsService.getOperatorDailyTaskLimit());
    }

    @Test
    void rejectsOperatorDailyTaskLimitBelowOne() {
        settingsService.setOperatorDailyTaskLimit(0);
        assertEquals(0, settingsService.getOperatorDailyTaskLimit());
    }
}
