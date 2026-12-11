package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.repository.*;
import java.time.*;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class AbsenceReturnService {
    private final AbsenceReturnRequestRepository requests;
    private final UserRepository users;
    private final OperatorShiftRepository shifts;
    private final NotificationService notifications;
    private final Clock clock;
    public AbsenceReturnService(AbsenceReturnRequestRepository requests, UserRepository users,
        OperatorShiftRepository shifts, NotificationService notifications, Clock clock) {
        this.requests = requests;
        this.users = users;
        this.shifts = shifts;
        this.notifications = notifications;
        this.clock = clock;
    }
    private User operator(Long id) {
        return users.findLockedById(id)
            .filter(user -> user.getRole() == User.Role.OPERATOR)
            .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
    }
    private void validate(Long operatorId, LocalDate date, LocalTime start, LocalTime end) {
        if (date == null || start == null || end == null || !start.isBefore(end))
            throw new IllegalArgumentException("Укажите дату и часы смены");
        var mark =
            shifts.findByOperatorIdAndWorkDate(operatorId, date)
                .orElseThrow(
                    () -> new IllegalArgumentException("На выбранную дату нет отпуска или больничного"));
        if (mark.getStatus() != OperatorShift.Status.VACATION
            && mark.getStatus() != OperatorShift.Status.SICK)
            throw new IllegalArgumentException("На выбранную дату нет отпуска или больничного");
    }
    @Transactional
    public AbsenceReturnRequest request(
        Long id, User actor, LocalDate date, LocalTime start, LocalTime end, boolean approveNow) {
        if (actor.getRole() != User.Role.ADMIN
            && !(actor.getRole() == User.Role.OPERATOR && actor.getId().equals(id)))
            throw new AccessDeniedException("Можно запросить только свой выход");
        var operator = operator(id);
        validate(id, date, start, end);
        if (requests.existsByOperatorIdAndState(id, AbsenceReturnRequest.State.PENDING))
            throw new IllegalArgumentException("Запрос уже ожидает решения администратора");
        var request = requests.saveAndFlush(
            new AbsenceReturnRequest(operator, actor, date, start, end, LocalDateTime.now(clock)));
        if (approveNow) {
            if (actor.getRole() != User.Role.ADMIN)
                throw new AccessDeniedException("Требуется подтверждение администратора");
            decide(request.getId(), actor, true, date, start, end, "Оформлено администратором");
        } else
            users.findByRole(User.Role.ADMIN)
                .forEach(admin
                    -> notifications.notify(admin, NotificationType.SHIFT_RETURN,
                        operator.getUsername() + " запросил досрочный выход на " + date,
                        "/admin/shifts?operatorId=" + id));
        return request;
    }
    @Transactional
    public void decide(
        Long id, User admin, boolean approve, LocalDate date, LocalTime start, LocalTime end, String reason) {
        if (admin.getRole() != User.Role.ADMIN)
            throw new AccessDeniedException("Решение принимает администратор");
        var preliminary =
            requests.findById(id).orElseThrow(() -> new IllegalArgumentException("Запрос не найден"));
        var operator = operator(preliminary.getOperatorId());
        var request = requests.findLockedById(id).orElseThrow();
        if (request.getState() != AbsenceReturnRequest.State.PENDING)
            throw new IllegalArgumentException("По запросу уже есть решение");
        if (reason == null || reason.isBlank() || reason.length() > 2000)
            throw new IllegalArgumentException("Укажите основание решения, до 2000 символов");
        if (approve) {
            validate(operator.getId(), date, start, end);
            var day = shifts.findByOperatorIdAndWorkDate(operator.getId(), date).orElseThrow();
            var kind = day.getStatus();
            day.update(OperatorShift.Status.PRESENT, start, end);
            // Снимаем только будущее продолжение того же непрерывного отсутствия. Прошлое не меняется.
            for (var next = date.plusDays(1);; next = next.plusDays(1)) {
                var mark = shifts.findByOperatorIdAndWorkDate(operator.getId(), next).orElse(null);
                if (mark == null || mark.getStatus() != kind)
                    break;
                shifts.delete(mark);
            }
        }
        request.decide(admin, approve, reason.trim(), date, start, end, LocalDateTime.now(clock));
        notifications.notify(operator, NotificationType.SHIFT_RETURN,
            approve ? "Досрочный выход подтверждён: " + date : "Досрочный выход отклонён: " + reason,
            "/my-shifts");
    }
    public List<AbsenceReturnRequest> pending() {
        return requests.findAllByStateOrderByIdAsc(AbsenceReturnRequest.State.PENDING);
    }
    public List<AbsenceReturnRequest> own(Long id) {
        return requests.findAllByOperatorIdOrderByIdDesc(id);
    }
}
