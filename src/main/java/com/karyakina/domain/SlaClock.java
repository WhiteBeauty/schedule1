package com.karyakina.domain;

public enum SlaClock {
    CALENDAR("Календарное время"),
    OPERATOR_SHIFTS("Отмеченные смены оператора");

    private final String label;

    SlaClock(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
