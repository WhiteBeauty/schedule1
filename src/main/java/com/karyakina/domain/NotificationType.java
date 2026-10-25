package com.karyakina.domain;

/** Повод уведомления — набор расширяемый по мере появления новых триггеров. */
public enum NotificationType {
    TASK_CLAIMED,
    TASK_ASSIGNED,
    /** Произвольное сообщение от админа конкретному пользователю/оператору (день 34). */
    ADMIN_MESSAGE,
    /** Админ отклонил создание заявки — создателю приходит комментарий (день 36). */
    TASK_REJECTED
}
