package com.karyakina.service;

import com.karyakina.domain.AppSetting;
import com.karyakina.repository.AppSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

    /** Сколько заявок максимум может взять один оператор за рабочий день (см. день 25 — кнопка "Взять"). */
    public static final String OPERATOR_DAILY_TASK_LIMIT_KEY = "operator.daily.task.limit";
    public static final int DEFAULT_OPERATOR_DAILY_TASK_LIMIT = 10;

    private final AppSettingRepository repository;

    public SettingsService(AppSettingRepository repository) {
        this.repository = repository;
    }

    public int getInt(String key, int defaultValue) {
        return repository.findById(key)
                .map(setting -> parseOrDefault(setting.getValue(), defaultValue))
                .orElse(defaultValue);
    }

    @Transactional
    public void setInt(String key, int value) {
        AppSetting setting = repository.findById(key).orElse(new AppSetting(key, null));
        setting.setValue(String.valueOf(value));
        repository.save(setting);
    }

    public int getOperatorDailyTaskLimit() {
        return getInt(OPERATOR_DAILY_TASK_LIMIT_KEY, DEFAULT_OPERATOR_DAILY_TASK_LIMIT);
    }

    @Transactional
    public void setOperatorDailyTaskLimit(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("Лимит заявок в день должен быть не меньше 1");
        }
        setInt(OPERATOR_DAILY_TASK_LIMIT_KEY, limit);
    }

    private int parseOrDefault(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
