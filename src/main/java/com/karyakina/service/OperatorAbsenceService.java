package com.karyakina.service;

import com.karyakina.domain.OperatorShift;
import com.karyakina.domain.User;
import com.karyakina.repository.OperatorShiftRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;

@Service
public class OperatorAbsenceService {
    private final OperatorShiftRepository shifts;
    private final UserRepository users;
    private final ScheduleService schedule;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public OperatorAbsenceService(OperatorShiftRepository shifts, UserRepository users, ScheduleService schedule,
                                  Clock clock, PlatformTransactionManager transactionManager) {
        this.shifts = shifts;
        this.users = users;
        this.schedule = schedule;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public void setPeriod(Long operatorId, LocalDate from, LocalDate to, OperatorShift.Status status) {
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("Дата окончания должна быть не раньше даты начала");
        }
        if (status != OperatorShift.Status.VACATION && status != OperatorShift.Status.SICK) {
            throw new IllegalArgumentException("Выберите отпуск или больничный");
        }
        users.findLockedById(operatorId).filter(user -> user.getRole() == User.Role.OPERATOR)
                .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        var existing = new HashMap<LocalDate, OperatorShift>();
        shifts.findAllByOperatorIdOrderByWorkDateDesc(operatorId)
                .forEach(shift -> existing.put(shift.getWorkDate(), shift));
        boolean changed = false;
        for (LocalDate day = from; ; day = day.plusDays(1)) {
            OperatorShift shift = existing.getOrDefault(day, new OperatorShift(operatorId, day));
            changed |= shift.getStatus() != status;
            shift.update(status, null, null);
            shifts.save(shift);
            if (day.equals(to)) break;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (changed && !now.toLocalDate().isBefore(from) && !now.toLocalDate().isAfter(to)) {
            schedule.releaseForAbsence(operatorId, now, status.getLabel() + " оператора");
        }
    }

    public void releaseAtAbsenceStart() {
        LocalDate today = LocalDate.now(clock);
        for (User user : users.findByRole(User.Role.OPERATOR)) {
            transactions.executeWithoutResult(transaction -> {
                if (users.findLockedById(user.getId()).isEmpty()) return;
                var byDay = new HashMap<LocalDate, OperatorShift>();
                shifts.findAllByOperatorIdOrderByWorkDateDesc(user.getId())
                        .forEach(shift -> byDay.put(shift.getWorkDate(), shift));
                OperatorShift current = byDay.get(today);
                if (!isAbsence(current)) return;
                LocalDate firstDay = today;
                while (isAbsence(byDay.get(firstDay.minusDays(1)))) {
                    firstDay = firstDay.minusDays(1);
                }
                schedule.releaseForAbsence(user.getId(), firstDay.atStartOfDay(),
                        current.getStatus().getLabel() + " оператора");
            });
        }
    }

    private boolean isAbsence(OperatorShift shift) {
        return shift != null && (shift.getStatus() == OperatorShift.Status.VACATION
                || shift.getStatus() == OperatorShift.Status.SICK);
    }
}
