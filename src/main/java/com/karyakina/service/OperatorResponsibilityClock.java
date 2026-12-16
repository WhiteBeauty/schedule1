package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.repository.OperatorShiftRepository;
import java.time.*;
import org.springframework.stereotype.Service;
@Service
public class OperatorResponsibilityClock {
    private final OperatorShiftRepository shifts;
    private final SettingsService settings;
    public OperatorResponsibilityClock(OperatorShiftRepository shifts, SettingsService settings) {
        this.shifts = shifts;
        this.settings = settings;
    }
    public LocalDateTime deadline(SupportTask task, LocalDateTime accepted) {
        var operator = task.getOperator();
        long remaining = task.getEstimatedWorkMinutes() == null ? settings.getDefaultWorkMinutes()
                                                                : task.getEstimatedWorkMinutes();
        var day = accepted.toLocalDate();
        for (int i = 0; i < 3660; i++, day = day.plusDays(1)) {
            var shift = shifts.findByOperatorIdAndWorkDate(operator.getId(), day).orElse(null);
            boolean first = day.equals(accepted.toLocalDate());
            if (!first
                && (shift != null && shift.getStatus() != OperatorShift.Status.PRESENT
                    || shift == null && day.getDayOfWeek().getValue() >= 6))
                continue;
            var start = day.atTime(shift != null && shift.getStatus() == OperatorShift.Status.PRESENT
                    ? shift.getStartsAt()
                    : operator.getWorkStartsAt());
            var end = day.atTime(shift != null && shift.getStatus() == OperatorShift.Status.PRESENT
                    ? shift.getEndsAt()
                    : operator.getWorkEndsAt());
            var cursor = first && accepted.isAfter(start) ? accepted : start;
            long available = Math.max(0, Duration.between(cursor, end).toMinutes());
            if (remaining <= available)
                return cursor.plusMinutes(remaining);
            remaining -= available;
        }
        throw new IllegalArgumentException(
            "Не удалось рассчитать личный срок: проверьте рабочие часы оператора");
    }
}
