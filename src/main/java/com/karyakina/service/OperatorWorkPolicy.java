package com.karyakina.service;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.User;
import com.karyakina.repository.OperatorShiftRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;

@Service
public class OperatorWorkPolicy {
    private final OperatorShiftRepository shifts;
    private final Clock clock;

    public OperatorWorkPolicy(OperatorShiftRepository shifts, Clock clock) {
        this.shifts = shifts;
        this.clock = clock;
    }

    public String unavailableReason(User operator) {
        if (operator.isWorkWithoutConfirmedShift()) {
            return null;
        }
        boolean confirmed = shifts.findByOperatorIdAndWorkDate(operator.getId(), LocalDate.now(clock))
                .filter(shift -> shift.getStatus() == OperatorShift.Status.PRESENT)
                .filter(shift -> shift.getStartsAt() != null && shift.getEndsAt() != null
                        && shift.getStartsAt().isBefore(shift.getEndsAt()))
                .isPresent();
        return confirmed ? null : "На сегодня не подтверждена смена оператора. Новые заявки пока недоступны.";
    }

    public void requireCanTakeWork(User operator) {
        String reason = unavailableReason(operator);
        if (reason != null) {
            throw new IllegalArgumentException(reason);
        }
    }
}
