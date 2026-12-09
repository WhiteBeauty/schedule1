package com.karyakina.domain;

public enum SlaClock {
    CALENDAR("Календарное время"),
    // Только для старых ссылок и сохранённых настроек. Расчёт нормализуется к CALENDAR.
    @Deprecated
    OPERATOR_SHIFTS("Отмеченные смены оператора");

    private final String label;

    SlaClock(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
