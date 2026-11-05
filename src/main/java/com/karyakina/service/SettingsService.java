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

    /**
     * За сколько последних дней считать среднюю выработку при пересчёте
     * индивидуальных лимитов операторов (день 55, кнопка в /admin/users).
     */
    public static final String OPERATOR_LIMIT_LOOKBACK_DAYS_KEY = "operator.limit.lookback.days";
    public static final int DEFAULT_OPERATOR_LIMIT_LOOKBACK_DAYS = 14;

    /**
     * Пороги по стадиям жизненного цикла заявки (день 48, замена старого SLA
     * 15/20 минут) — настраиваемые, а не захардкоженные, чтобы админ сам
     * подбирал реалистичные нормативы под свою команду, не трогая код.
     */
    public static final String STAGE_APPROVAL_TARGET_HOURS_KEY = "stage.approval.target.hours";
    public static final int DEFAULT_STAGE_APPROVAL_TARGET_HOURS = 4;

    public static final String STAGE_CLAIM_TARGET_HOURS_KEY = "stage.claim.target.hours";
    public static final int DEFAULT_STAGE_CLAIM_TARGET_HOURS = 48;

    public static final String STAGE_COMPLETION_DEVIATION_TARGET_HOURS_KEY = "stage.completion.deviation.target.hours";
    public static final int DEFAULT_STAGE_COMPLETION_DEVIATION_TARGET_HOURS = 4;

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

    public int getStageApprovalTargetHours() {
        return getInt(STAGE_APPROVAL_TARGET_HOURS_KEY, DEFAULT_STAGE_APPROVAL_TARGET_HOURS);
    }

    public int getStageClaimTargetHours() {
        return getInt(STAGE_CLAIM_TARGET_HOURS_KEY, DEFAULT_STAGE_CLAIM_TARGET_HOURS);
    }

    public int getStageCompletionDeviationTargetHours() {
        return getInt(STAGE_COMPLETION_DEVIATION_TARGET_HOURS_KEY, DEFAULT_STAGE_COMPLETION_DEVIATION_TARGET_HOURS);
    }

    @Transactional
    public void setStageTargets(int approvalHours, int claimHours, int completionDeviationHours) {
        if (approvalHours < 1 || claimHours < 1 || completionDeviationHours < 1) {
            throw new IllegalArgumentException("Пороги по стадиям должны быть не меньше 1 часа");
        }
        setInt(STAGE_APPROVAL_TARGET_HOURS_KEY, approvalHours);
        setInt(STAGE_CLAIM_TARGET_HOURS_KEY, claimHours);
        setInt(STAGE_COMPLETION_DEVIATION_TARGET_HOURS_KEY, completionDeviationHours);
    }

    private int parseOrDefault(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
