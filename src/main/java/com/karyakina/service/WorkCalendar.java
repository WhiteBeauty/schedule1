package com.karyakina.service;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;

public final class WorkCalendar {

    public static final LocalTime WORK_START = LocalTime.of(8, 0);
    public static final LocalTime WORK_END = LocalTime.of(16, 0);
    private static final long WORK_DAY_MINUTES = Duration.between(WORK_START, WORK_END).toMinutes();

    private WorkCalendar() {
    }

    public static boolean isWorkingDay(LocalDateTime time) {
        DayOfWeek day = time.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY;
    }

    /**
     * Сдвигает момент вперёд до ближайшего рабочего времени: пропускает
     * выходные и часы вне 08:00-16:00, ничего не меняет, если время и так рабочее.
     */
    public static LocalDateTime nextWorkingMoment(LocalDateTime time) {
        LocalDateTime result = time;

        while (true) {
            if (!isWorkingDay(result)) {
                result = result.toLocalDate().plusDays(1).atTime(WORK_START);
                continue;
            }
            if (result.toLocalTime().isBefore(WORK_START)) {
                return result.toLocalDate().atTime(WORK_START);
            }
            if (!result.toLocalTime().isBefore(WORK_END)) {
                result = result.toLocalDate().plusDays(1).atTime(WORK_START);
                continue;
            }
            return result;
        }
    }

    /**
     * Находит рабочий момент, начиная с которого задача заданной длительности
     * целиком уместится в один рабочий день (без переноса части задачи на завтра).
     */
    public static LocalDateTime fitIntoWorkingWindow(LocalDateTime start, int durationMinutes) {
        if (durationMinutes > WORK_DAY_MINUTES) {
            throw new IllegalArgumentException(
                    "Задача длиннее рабочего дня (" + WORK_DAY_MINUTES + " мин) и не может быть запланирована: "
                            + durationMinutes + " мин");
        }

        LocalDateTime candidate = nextWorkingMoment(start);

        if (candidate.toLocalTime().plusMinutes(durationMinutes).isAfter(WORK_END)) {
            candidate = nextWorkingMoment(candidate.toLocalDate().plusDays(1).atTime(WORK_START));
        }

        return candidate;
    }

    /**
     * Та же логика, что {@link #fitIntoWorkingWindow}, но не пропускает выходные —
     * час 08:00-16:00 считается рабочим окном независимо от дня недели. Нужно для
     * "Взять" по выходным (день 35, по просьбе Елизаветы) — создание новых заявок
     * на выходные по-прежнему запрещено (день 24), это только про уже существующую
     * неадресованную заявку, которую оператор решил взять не в будний день.
     */
    public static LocalDateTime fitIntoWorkingWindowAnyDay(LocalDateTime start, int durationMinutes) {
        if (durationMinutes > WORK_DAY_MINUTES) {
            throw new IllegalArgumentException(
                    "Задача длиннее рабочего дня (" + WORK_DAY_MINUTES + " мин) и не может быть запланирована: "
                            + durationMinutes + " мин");
        }

        LocalDateTime candidate = nextWorkingHourAnyDay(start);

        if (candidate.toLocalTime().plusMinutes(durationMinutes).isAfter(WORK_END)) {
            candidate = nextWorkingHourAnyDay(candidate.toLocalDate().plusDays(1).atTime(WORK_START));
        }

        return candidate;
    }

    private static LocalDateTime nextWorkingHourAnyDay(LocalDateTime time) {
        if (time.toLocalTime().isBefore(WORK_START)) {
            return time.toLocalDate().atTime(WORK_START);
        }
        if (!time.toLocalTime().isBefore(WORK_END)) {
            return time.toLocalDate().plusDays(1).atTime(WORK_START);
        }
        return time;
    }
}
