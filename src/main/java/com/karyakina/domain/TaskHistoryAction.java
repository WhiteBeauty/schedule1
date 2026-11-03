package com.karyakina.domain;

/** Что произошло с заявкой — один пункт истории (день 53, API-требование "нужна история"). */
public enum TaskHistoryAction {
    CREATED,
    APPROVED,
    REJECTED,
    CLAIMED,
    AUTO_ASSIGNED,
    COMPLETED,
    CANCELLED,
    DECLINED,
    UPDATED,
    DELETED
}
