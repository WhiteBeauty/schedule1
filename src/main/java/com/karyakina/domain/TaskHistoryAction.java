package com.karyakina.domain;

/** Что произошло с заявкой — один пункт истории (день 53, API-требование "нужна история"). */
public enum TaskHistoryAction {
    CREATED("Создание"),
    APPROVED("Одобрение"),
    REJECTED("Отклонение"),
    CLAIMED("Взятие в работу"),
    AUTO_ASSIGNED("Автоназначение"),
    COMPLETED("Завершение"),
    CANCELLED("Отмена"),
    DECLINED("Отказ оператора"),
    UPDATED("Изменение"),
    DELETED("Удаление"),
    DUPLICATE_LINKED("Связь дубля");

    private final String label;

    TaskHistoryAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
