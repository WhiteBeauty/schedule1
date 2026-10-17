package com.karyakina.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/**
 * Глобальные настройки системы в виде пар ключ-значение (например,
 * дневной лимит заявок на оператора) — чтобы их мог менять администратор
 * через /admin/settings, а не только через application.properties.
 */
@Entity
public class AppSetting {

    @Id
    private String key;

    @Column(nullable = false)
    private String value;

    protected AppSetting() {
    }

    public AppSetting(String key, String value) {
        this.key = key;
        this.value = value;
    }

    public String getKey() {
        return key;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}
