package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.OperatorShiftRepository;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;

/** Снимок смены в момент завершения. Не меняет сроки, допуск к закрытию или коэффициент. */
@Service
public class CompletionShiftService {
    private final OperatorShiftRepository shifts;
    public CompletionShiftService(OperatorShiftRepository shifts) { this.shifts = shifts; }

    public void record(SupportTask task, LocalDateTime completedAt) {
        if (task.getType() != TaskType.PLANNED || task.getOperator() == null) return;
        var day = completedAt.toLocalDate();
        var shift = shifts.findByOperatorIdAndWorkDate(task.getOperator().getId(), day).orElse(null);
        if (shift != null && shift.getStatus() != null && shift.getStatus() != OperatorShift.Status.PRESENT) {
            task.recordCompletionShift(true, null, null, shift.getStatus().name());
            return;
        }
        boolean confirmed = shift != null && shift.getStatus() == OperatorShift.Status.PRESENT && shift.getStartsAt() != null && shift.getEndsAt() != null
                && shift.getStartsAt().isBefore(shift.getEndsAt());
        LocalDateTime start = day.atTime(confirmed ? shift.getStartsAt() : java.util.Objects.requireNonNullElse(task.getOperator().getWorkStartsAt(),WorkCalendar.WORK_START));
        LocalDateTime end = day.atTime(confirmed ? shift.getEndsAt() : java.util.Objects.requireNonNullElse(task.getOperator().getWorkEndsAt(),WorkCalendar.WORK_END));
        task.recordCompletionShift(completedAt.isBefore(start) || completedAt.isAfter(end),
                start, end, confirmed ? "CONFIRMED" : "DEFAULT");
    }
}
