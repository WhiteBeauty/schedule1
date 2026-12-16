package com.karyakina.service;

import com.karyakina.domain.NotificationPreferences;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.User;
import com.karyakina.repository.NotificationPreferencesRepository;
import com.karyakina.repository.TaskReminderRepository;
import com.karyakina.repository.UserRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class NotificationPreferencesService {
    private final NotificationPreferencesRepository preferences;
    private final UserRepository users;
    private final TaskReminderRepository reminders;
    private final Clock clock;

    public NotificationPreferencesService(NotificationPreferencesRepository preferences, UserRepository users,
        TaskReminderRepository reminders, Clock clock) {
        this.preferences = preferences;
        this.users = users;
        this.reminders = reminders;
        this.clock = clock;
    }

    public Set<NotificationType> enabledTypes(Long userId) {
        Set<NotificationType> enabled = EnumSet.allOf(NotificationType.class);
        preferences.findById(userId).ifPresent(settings -> enabled.removeAll(settings.getDisabledTypes()));
        return Set.copyOf(enabled);
    }

    public boolean isEnabled(Long userId, NotificationType type) {
        return enabledTypes(userId).contains(type);
    }

    @Transactional
    public void save(User owner, Set<NotificationType> enabledTypes) {
        if (enabledTypes == null)
            throw new IllegalArgumentException("Не удалось прочитать настройки уведомлений");
        users.findById(owner.getId())
            .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        preferences.ensureExists(owner.getId());
        NotificationPreferences settings = preferences.findLockedByUserId(owner.getId()).orElseThrow();
        boolean remindersWereEnabled = !settings.getDisabledTypes().contains(NotificationType.TASK_REMINDER);
        Set<NotificationType> disabled = EnumSet.allOf(NotificationType.class);
        disabled.removeAll(enabledTypes);
        settings.replaceDisabled(disabled);
        // Даже если планировщик не успел отработать, включение не досылает пропущенное.
        if (!remindersWereEnabled || disabled.contains(NotificationType.TASK_REMINDER)) {
            reminders.skipDueForUser(owner.getId(), LocalDateTime.now(clock));
        }
    }

    public record Option(NotificationType type, String label, boolean enabled) {}

    public List<Option> options(Long userId) {
        Set<NotificationType> enabled = enabledTypes(userId);
        return Arrays.stream(NotificationType.values())
            .map(type -> new Option(type, label(type), enabled.contains(type)))
            .toList();
    }

    private String label(NotificationType type) {
        return switch (type) {
            case TASK_CLAIMED -> "Заявку взяли в работу";
            case TASK_ASSIGNED -> "Вам назначили заявку";
            case ADMIN_MESSAGE -> "Сообщения администратора";
            case TASK_REJECTED -> "Отклонение заявки";
            case TASK_CANCELLED -> "Отмена заявки";
            case TASK_DECLINED -> "Отказ оператора от заявки";
            case QUALITY_REVIEW_REQUESTED -> "Запрос проверки качества";
            case QUALITY_REVIEW_DECIDED -> "Решение по качеству и переделка";
            case TASK_REMINDER -> "Личные напоминания";
            case SHIFT_UNAVAILABLE -> "Неявка оператора";
            case SHIFT_RETURN -> "Досрочный выход из отпуска и больничного";
            case TASK_LINKED -> "Связь дублирующихся заявок";
            case TASK_COMPLETED -> "Завершение заявки";
        };
    }
}
