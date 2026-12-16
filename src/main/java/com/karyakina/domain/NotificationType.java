package com.karyakina.domain;

/** Повод уведомления — набор расширяемый по мере появления новых триггеров. */
public enum NotificationType {
    TASK_CLAIMED,
    TASK_ASSIGNED,
    /** Произвольное сообщение от админа конкретному пользователю/оператору (день 34). */
    ADMIN_MESSAGE,
    /** Админ отклонил создание заявки — создателю приходит комментарий (день 36). */
    TASK_REJECTED,
    /**
     * Создатель отменил уже взятую заявку — оператору, который её вёл (день 46:
     * раньше решение требовало одобрения админа, теперь действует сразу).
     */
    TASK_CANCELLED,
    /** Оператор отказался от заявки — создателю, заявка вернулась в общий список (день 46). */
    TASK_DECLINED,
    /** Заявку завершили — создателю, если завершил не он сам (день 46). */
    QUALITY_REVIEW_REQUESTED,
    QUALITY_REVIEW_DECIDED,
    TASK_REMINDER,
    TASK_LINKED,
    SHIFT_RETURN,
    SHIFT_UNAVAILABLE,
    TASK_COMPLETED
}
