package com.karyakina.service;

import com.karyakina.domain.AppSetting;
import com.karyakina.domain.SlaClock;
import com.karyakina.repository.AppSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingsService {

    /** Сколько заявок максимум может взять один оператор за рабочий день (см. день 25 — кнопка "Взять"). */
    public static final String OPERATOR_DAILY_TASK_LIMIT_KEY = "operator.daily.task.limit";
    public static final int DEFAULT_OPERATOR_DAILY_TASK_LIMIT = 10;

    /**
     * За сколько последних дней считать среднюю выработку при пересчёте
     * индивидуальных лимитов операторов (день 55, кнопка в /admin/users).
     */
    public static final String OPERATOR_LIMIT_LOOKBACK_DAYS_KEY = "operator.limit.lookback.days";
    public static final int DEFAULT_OPERATOR_LIMIT_LOOKBACK_DAYS = 14;

    public static final String STAGE_COMPLETION_DEVIATION_TARGET_HOURS_KEY = "stage.completion.deviation.target.hours";
    public static final int DEFAULT_STAGE_COMPLETION_DEVIATION_TARGET_HOURS = 4;

    private static final String SLA_CLOCK_KEY = "sla.clock";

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
        setValue(key, String.valueOf(value));
    }

    private void setValue(String key, String value) {
        AppSetting setting = repository.findById(key).orElse(new AppSetting(key, value));
        setting.setValue(value);
        repository.save(setting);
    }

    public int getOperatorDailyTaskLimit() {
        return getInt(OPERATOR_DAILY_TASK_LIMIT_KEY, DEFAULT_OPERATOR_DAILY_TASK_LIMIT);
    }

    @Transactional
    public void setOperatorDailyTaskLimit(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("Дневной лимит не может быть отрицательным");
        }
        setInt(OPERATOR_DAILY_TASK_LIMIT_KEY, limit);
    }

    public int getOperatorLimitLookbackDays() {
        return getInt(OPERATOR_LIMIT_LOOKBACK_DAYS_KEY, DEFAULT_OPERATOR_LIMIT_LOOKBACK_DAYS);
    }

    @Transactional
    public void setOperatorLimitLookbackDays(int days) {
        if (days < 1) {
            throw new IllegalArgumentException("Окно для пересчёта лимита должно быть не меньше 1 дня");
        }
        setInt(OPERATOR_LIMIT_LOOKBACK_DAYS_KEY, days);
    }

    public int getStageCompletionDeviationTargetHours() {
        return Math.max(0, getInt(STAGE_COMPLETION_DEVIATION_TARGET_HOURS_KEY, DEFAULT_STAGE_COMPLETION_DEVIATION_TARGET_HOURS));
    }

    public SlaClock getSlaClock() {
        return repository.findById(SLA_CLOCK_KEY).map(AppSetting::getValue)
                .filter(SlaClock.OPERATOR_SHIFTS.name()::equals).map(value -> SlaClock.OPERATOR_SHIFTS)
                .orElse(SlaClock.CALENDAR);
    }

    public SlaSettings slaSettings(SlaClock requestedClock) {
        return new SlaSettings(requestedClock != null ? requestedClock : getSlaClock(),
                getStageCompletionDeviationTargetHours());
    }

    public record SlaSettings(SlaClock clock, int toleranceHours) {}

    @Transactional
    public void setCompletionSla(SlaClock clock, int toleranceHours) {
        if (toleranceHours < 0) {
            throw new IllegalArgumentException("Допустимая просрочка не может быть отрицательной");
        }
        setValue(SLA_CLOCK_KEY, clock.name());
        setInt(STAGE_COMPLETION_DEVIATION_TARGET_HOURS_KEY, toleranceHours);
    }

    private int parseOrDefault(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
