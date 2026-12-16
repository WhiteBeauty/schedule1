package com.karyakina.domain;

/** Единица периодичности для циклических плановых работ — все варианты, которые нужно предложить в форме. */
public enum RecurrenceUnit {
    MINUTE("мин."),
    HOUR("ч."),
    DAY("дн."),
    MONTH("мес."),
    YEAR("г.");
    private final String label;
    RecurrenceUnit(String label) {
        this.label = label;
    }
    public String getLabel() {
        return label;
    }
}
