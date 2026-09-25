package com.karyakina.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity
public class RecurringTaskDefinition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;

    private int durationMinutes;

    private int intervalMonths;

    protected RecurringTaskDefinition() {
    }

    public RecurringTaskDefinition(String title, int durationMinutes, int intervalMonths) {
        this.title = title;
        this.durationMinutes = durationMinutes;
        this.intervalMonths = intervalMonths;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public int getIntervalMonths() {
        return intervalMonths;
    }
}
