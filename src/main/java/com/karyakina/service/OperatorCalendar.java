package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.repository.OperatorShiftRepository;
import java.time.*;
import org.springframework.stereotype.Service;
@Service
public class OperatorCalendar {
    public record Window(LocalDateTime start, LocalDateTime end) {
        public long minutes() {
            return Duration.between(start, end).toMinutes();
        }
    }
    private final OperatorShiftRepository shifts;
    public OperatorCalendar(OperatorShiftRepository shifts) {
        this.shifts = shifts;
    }
    public Window window(User operator, LocalDate day) {
        var mark = shifts.findByOperatorIdAndWorkDate(operator.getId(), day).orElse(null);
        // В выходной, отпуске и больничном ручная работа разрешена с предупреждением.
        // Подтверждённая смена задаёт свои часы, иначе берутся часы профиля.
        return mark != null && mark.getStatus() == OperatorShift.Status.PRESENT
            ? new Window(day.atTime(mark.getStartsAt()), day.atTime(mark.getEndsAt()))
            : new Window(day.atTime(operator.getWorkStartsAt()), day.atTime(operator.getWorkEndsAt()));
    }
    public LocalDateTime fit(User operator, LocalDateTime time) {
        var window = window(operator, time.toLocalDate());
        if (time.isBefore(window.start()))
            return window.start();
        if (!time.isBefore(window.end()))
            return window(operator, time.toLocalDate().plusDays(1)).start();
        return time;
    }
}
