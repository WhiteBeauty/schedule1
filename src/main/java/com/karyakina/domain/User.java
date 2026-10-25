package com.karyakina.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Таблица названа app_user, а не user — "user" зарезервированное слово в PostgreSQL. */
@Entity
@Table(name = "app_user")
public class User {

    /**
     * USER — создаёт заявки; OPERATOR — берёт их в работу и ведёт расписание;
     * ADMIN — управляет пользователями и общими настройками (день 23).
     */
    public enum Role {
        USER, OPERATOR, ADMIN
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String username;

    /** Хэш пароля (BCrypt), не сам пароль. */
    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    protected User() {
    }

    /** Старый двухаргументный конструктор по умолчанию заводит оператора — так исторически было
     * у всех зарегистрированных пользователей, пока не появились роли; используется там, где роль
     * не важна (сидеры задач, тесты расписания). Для регистрации с явным выбором роли — см. ниже. */
    public User(String username, String password) {
        this(username, password, Role.OPERATOR);
    }

    public User(String username, String password, Role role) {
        this.username = username;
        this.password = password;
        this.role = role;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }
}
