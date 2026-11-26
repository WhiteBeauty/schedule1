package com.karyakina.service;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.SlaClock;
import com.karyakina.domain.SupportTask;
import com.karyakina.dto.CompletionSla;
import com.karyakina.repository.OperatorShiftRepository;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CompletionSlaService {
    private final OperatorShiftRepository shifts;

    public CompletionSlaService(OperatorShiftRepository shifts) {
        this.shifts = shifts;
    }

    public CompletionSla calculate(Long operatorId, List<SupportTask> completed, SettingsService.SlaSettings options) {
        SlaClock clock = options.clock();
        List<OperatorShift> calendar = clock == SlaClock.OPERATOR_SHIFTS && !completed.isEmpty()
                ? shifts.findAllByOperatorIdOrderByWorkDateDesc(operatorId) : List.of();

        Map<Long, CompletionSla.Result> results = new LinkedHashMap<>();
        for (SupportTask task : completed) {
            Duration deviation = clock == SlaClock.CALENDAR
                    ? calendarDeviation(task.getCompletionDeadline(), task.getCompletedAt())
                    : shiftDeviation(task.getCompletionDeadline(), task.getCompletedAt(), calendar);
            Long minutes = deviation == null ? null : deviation.toMinutes();
            boolean breached = deviation != null && deviation.compareTo(Duration.ZERO) > 0;
            results.put(task.getId(), new CompletionSla.Result(minutes, breached));
        }
        return new CompletionSla(clock, Map.copyOf(results));
    }

    private Duration calendarDeviation(LocalDateTime due, LocalDateTime finished) {
        return due == null || finished == null ? null : Duration.between(due, finished);
    }

    private Duration shiftDeviation(LocalDateTime due, LocalDateTime finished, List<OperatorShift> calendar) {
        if (due == null || finished == null) {
            return null;
        }
        if (due.equals(finished)) {
            return Duration.ZERO;
        }
        boolean late = due.isBefore(finished);
        LocalDateTime start = late ? due : finished;
        LocalDateTime end = late ? finished : due;
        LocalDate firstDay = start.toLocalDate();
        LocalDate lastDay = end.minusNanos(1).toLocalDate();
        var marks = calendar.stream().filter(shift -> !shift.getWorkDate().isBefore(firstDay)
                && !shift.getWorkDate().isAfter(lastDay)).toList();
        if (marks.size() != ChronoUnit.DAYS.between(firstDay, lastDay) + 1) {
            return null;
        }

        Duration overlap = Duration.ZERO;
        for (OperatorShift shift : marks) {
            if (shift.getStatus() == OperatorShift.Status.PRESENT) {
                LocalDateTime shiftStart = shift.getWorkDate().atTime(shift.getStartsAt());
                LocalDateTime shiftEnd = shift.getWorkDate().atTime(shift.getEndsAt());
                LocalDateTime from = shiftStart.isAfter(start) ? shiftStart : start;
                LocalDateTime to = shiftEnd.isBefore(end) ? shiftEnd : end;
                if (from.isBefore(to)) {
                    overlap = overlap.plus(Duration.between(from, to));
                }
            }
        }
        return late ? overlap : overlap.negated();
    }
}
