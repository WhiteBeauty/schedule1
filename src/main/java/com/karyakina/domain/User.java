package com.karyakina.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnDefault;

/**
 * Таблица названа app_user, а не user — "user" зарезервированное слово в PostgreSQL.
 */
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

    /**
     * Хэш пароля (BCrypt), не сам пароль.
     */
    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    /**
     * Индивидуальный дневной лимит заявок для оператора (день 55) — null
     * означает "использовать общий лимит из настроек" (новый оператор без
     * истории выполнения начинает именно с него). Пересчитывается кнопкой
     * админа по выработке (среднее в день за N дней), но только если
     * {@link #limitManuallySet} не true — ручная правка держится, пока
     * админ сам её не поменяет (её прямая просьба).
     */
    private Integer dailyTaskLimit;
    private Integer maxPriority;
    private java.time.LocalDateTime performanceResetAt;
    private String performanceResetBy;
    public java.time.LocalDateTime getPerformanceResetAt(){return performanceResetAt;}
    public String getPerformanceResetBy(){return performanceResetBy;}
    public void resetPerformance(java.time.LocalDateTime at,String actor){performanceResetAt=at;performanceResetBy=actor;}

    private java.time.LocalTime workStartsAt;
    private java.time.LocalTime workEndsAt;
    @ColumnDefault("false")
    @Column(nullable = false)
    private boolean partTime;

    public java.time.LocalTime getWorkStartsAt() {
        return workStartsAt == null ? java.time.LocalTime.of(8, 0) : workStartsAt;
    }

    public java.time.LocalTime getWorkEndsAt() {
        return workEndsAt == null ? (partTime ? java.time.LocalTime.of(12, 0) : java.time.LocalTime.of(16, 0)) : workEndsAt;
    }

    public boolean isPartTime() {
        return partTime;
    }

    public void setWorkSchedule(boolean partTime, java.time.LocalTime start, java.time.LocalTime end) {
        if (start == null || end == null || !start.isBefore(end))
            throw new IllegalArgumentException("Укажите начало и конец рабочего дня");
        this.partTime = partTime;
        this.workStartsAt = start;
        this.workEndsAt = end;
    }

    @ColumnDefault("false")
    @Column(nullable = false)
    private boolean priorityPromotionDisabled;

    public boolean isPriorityPromotionDisabled() {
        return priorityPromotionDisabled;
    }

    public void setPriorityPromotionDisabled(boolean disabled) {
        priorityPromotionDisabled = disabled;
    }


    @ColumnDefault("true")
    @Column(nullable = false)
    private boolean workWithoutConfirmedShift = true;

    public boolean isWorkWithoutConfirmedShift() {
        return workWithoutConfirmedShift;
    }

    public void setWorkWithoutConfirmedShift(boolean allowed) {
        this.workWithoutConfirmedShift = allowed;
    }

    @ColumnDefault("false")
    private boolean limitManuallySet;

    protected User() {
    }

    /**
     * Старый двухаргументный конструктор по умолчанию заводит оператора — так исторически было
     * у всех зарегистрированных пользователей, пока не появились роли; используется там, где роль
     * не важна (сидеры задач, тесты расписания). Для регистрации с явным выбором роли — см. ниже.
     */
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

    public int getMaxPriority() {
        return maxPriority != null ? maxPriority : 7;
    }

    public void setMaxPriority(int maxPriority) {
        if (maxPriority < 0 || maxPriority > 7) {
            throw new IllegalArgumentException("Допуск по приоритету должен быть от 0 до 7");
        }
        this.maxPriority = maxPriority;
    }

    public Integer getDailyTaskLimit() {
        return dailyTaskLimit;
    }

    public void setDailyTaskLimit(Integer dailyTaskLimit) {
        this.dailyTaskLimit = dailyTaskLimit;
    }

    public boolean isLimitManuallySet() {
        return limitManuallySet;
    }

    public void setLimitManuallySet(boolean limitManuallySet) {
        this.limitManuallySet = limitManuallySet;
    }
}
