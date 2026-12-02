package com.karyakina.domain;

import jakarta.persistence.*;
import java.util.EnumSet;
import java.util.Set;

/** Отсутствие записи означает, что все виды уведомлений включены. */
@Entity
public class NotificationPreferences {
    @Id
    private Long userId;

    @ElementCollection
    @CollectionTable(name = "notification_preferences_disabled", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "notification_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private Set<NotificationType> disabledTypes = EnumSet.noneOf(NotificationType.class);

    protected NotificationPreferences() {}

    public NotificationPreferences(Long userId) { this.userId = userId; }

    public Set<NotificationType> getDisabledTypes() { return Set.copyOf(disabledTypes); }

    public void replaceDisabled(Set<NotificationType> types) {
        disabledTypes.clear();
        disabledTypes.addAll(types);
    }
}
