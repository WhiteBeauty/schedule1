package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

@Service
@Transactional
public class PerformanceEvidenceService {
    private final OperatorShiftRepository shifts;
    private final TaskOfferRepository offers;
    private final TaskWorkPeriodRepository periods;
    private final TaskQualityReviewRepository reviews;
    private final UserRepository users;
    private final SupportTaskRepository tasks;
    private final NotificationService notifications;
    private final Clock clock;

    public PerformanceEvidenceService(OperatorShiftRepository shifts, TaskOfferRepository offers,
                                      TaskWorkPeriodRepository periods, TaskQualityReviewRepository reviews,
                                      UserRepository users, SupportTaskRepository tasks,
                                      NotificationService notifications, Clock clock) {
        this.shifts = shifts;
        this.offers = offers;
        this.periods = periods;
        this.reviews = reviews;
        this.users = users;
        this.tasks = tasks;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<OperatorShift> shiftsFor(Long operatorId) {
        return shifts.findAllByOperatorIdOrderByWorkDateDesc(operatorId);
    }

    @Transactional(readOnly = true)
    public List<TaskOffer> operatorOffers(Long operatorId) {
        return offers.findAllByOperatorIdOrderByOfferedAtDesc(operatorId);
    }

    @Transactional(readOnly = true)
    public List<TaskOffer> pendingOffersFor(Long operatorId) {
        LocalDateTime now = LocalDateTime.now(clock);
        return offers.findAllByOperatorIdOrderByOfferedAtDesc(operatorId).stream()
                .filter(offer -> isActionable(offer, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskQualityReview> pendingReviews() {
        return reviews.findAllByOperatorFaultIsNullOrderByRequestedAtAsc();
    }

    @Transactional(readOnly = true)
    public TaskQualityReview reviewFor(Long taskId) {
        return reviews.findById(taskId).orElse(null);
    }

    public void setShift(Long operatorId, LocalDate date, OperatorShift.Status status,
                         LocalTime start, LocalTime end) {
        lockOperator(operatorId);
        if (start != null) {
            start = start.withNano(0);
        }
        if (end != null) {
            end = end.withNano(0);
        }
        if (status == OperatorShift.Status.PRESENT && (start == null || end == null || !start.isBefore(end))) {
            throw new IllegalArgumentException("Укажите начало и конец смены в пределах одного дня");
        }
        OperatorShift shift = shifts.findByOperatorIdAndWorkDate(operatorId, date)
                .orElseGet(() -> new OperatorShift(operatorId, date));
        shift.update(status, status == OperatorShift.Status.PRESENT ? start : null,
                status == OperatorShift.Status.PRESENT ? end : null);
        shifts.save(shift);
    }

    public void offer(Long taskId, Long operatorId, LocalDateTime answerBy, int dailyLimit) {
        SupportTask task = lockTask(taskId);
        User operator = lockOperator(operatorId);
        dailyLimit = operator.getDailyTaskLimit() != null ? operator.getDailyTaskLimit() : dailyLimit;
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStatus() != TaskStatus.UNASSIGNED) {
            throw new IllegalArgumentException("Предложить можно только свободную заявку");
        }
        OperatorShift shift = shifts.findByOperatorIdAndWorkDate(operatorId, now.toLocalDate())
                .filter(record -> record.getStatus() == OperatorShift.Status.PRESENT)
                .orElseThrow(() -> new IllegalArgumentException("На сегодня нужна подтверждённая смена оператора"));
        if (now.toLocalTime().isBefore(shift.getStartsAt()) || !now.toLocalTime().isBefore(shift.getEndsAt())
                || !answerBy.isAfter(now) || answerBy.isAfter(shift.getWorkDate().atTime(shift.getEndsAt()))) {
            throw new IllegalArgumentException("Предложение и срок ответа должны быть в текущей смене");
        }

        var existing = offers.findAllByTaskId(taskId);
        if (existing.stream().anyMatch(offer -> offer.getOperatorId().equals(operatorId))) {
            throw new IllegalArgumentException("Этот оператор уже получал предложение по данной заявке");
        }
        if (existing.stream().anyMatch(offer -> isActionable(offer, now))) {
            throw new IllegalArgumentException("По заявке уже ожидается ответ");
        }
        long inWork = tasks.findAllByOperatorIdAndStatus(operatorId, TaskStatus.ASSIGNED).stream()
                .filter(assigned -> assigned.getStartTime() == null
                        || !assigned.getStartTime().toLocalDate().isAfter(now.toLocalDate()))
                .count();
        long pending = offers.findAllByOperatorIdOrderByOfferedAtDesc(operatorId).stream()
                .filter(offer -> isActionable(offer, now))
                .count();
        if (dailyLimit > 0 && inWork + pending >= dailyLimit) {
            throw new IllegalArgumentException("У оператора нет свободных мест в дневном лимите");
        }
        offers.save(new TaskOffer(taskId, operatorId, now, answerBy));
        notifications.notify(operator, NotificationType.TASK_ASSIGNED,
                "Вам предложена заявка «" + task.getTitle() + "». Ответьте до " + answerBy.toLocalTime(),
                "/schedule/" + taskId + "/edit");
    }

    public void declineOffer(Long taskId, Long operatorId) {
        lockTask(taskId);
        LocalDateTime now = LocalDateTime.now(clock);
        TaskOffer offer = offers.findByTaskIdAndOperatorId(taskId, operatorId)
                .filter(record -> isActionable(record, now))
                .orElseThrow(() -> new IllegalArgumentException("Нет предложения, ожидающего ответа"));
        offer.decline(now);
    }

    public void excuseOffer(Long taskId, Long offerId, String reason, String admin) {
        tasks.findLockedById(taskId);
        TaskOffer offer = offers.findById(offerId).filter(record -> taskId.equals(record.getTaskId()))
                .orElseThrow(() -> new IllegalArgumentException("Предложение не найдено"));
        offer.excuse(LocalDateTime.now(clock), requiredReason(reason), admin);
    }

    public long reservedOffersFor(Long operatorId, Long taskId, LocalDateTime now) {
        return offers.findAllByOperatorIdOrderByOfferedAtDesc(operatorId).stream()
                .filter(offer -> !offer.getTaskId().equals(taskId) && isActionable(offer, now))
                .count();
    }

    public TaskOffer activeOffer(Long taskId, LocalDateTime now) {
        return offers.findAllByTaskId(taskId).stream().filter(offer -> isActionable(offer, now))
                .findFirst().orElse(null);
    }

    private boolean isActionable(TaskOffer offer, LocalDateTime now) {
        return offer.isPendingAt(now) && shifts.findByOperatorIdAndWorkDate(offer.getOperatorId(),
                        offer.getOfferedAt().toLocalDate())
                .filter(shift -> shift.getStatus() == OperatorShift.Status.PRESENT)
                .filter(shift -> !offer.getOfferedAt().toLocalTime().isBefore(shift.getStartsAt())
                        && !offer.getAnswerBy().toLocalTime().isAfter(shift.getEndsAt()))
                .isPresent();
    }

    public void onTaken(Long taskId, Long operatorId, LocalDateTime now) {
        for (TaskOffer offer : offers.findAllByTaskId(taskId)) {
            if (!isActionable(offer, now)) {
                continue;
            }
            if (offer.getOperatorId().equals(operatorId)) {
                offer.accept(now);
            } else {
                offer.excuse(now, "Заявку взял другой оператор до истечения срока ответа", "Система");
            }
        }
    }

    public void onAssigned(SupportTask task, LocalDateTime now) {
        if (task.getOperator() != null && task.getEndTime() != null
                && periods.findByTaskIdAndEndedAtIsNull(task.getId()).isEmpty()) {
            periods.save(new TaskWorkPeriod(task.getId(), task.getOperator().getId(),
                    now, task.getEndTime(), null, false));
        }
    }

    public void onReleased(SupportTask task, LocalDateTime now, boolean completed) {
        if (task.getOperator() == null || task.getEndTime() == null) {
            return;
        }
        TaskWorkPeriod period = periods.findByTaskIdAndEndedAtIsNull(task.getId())
                .orElseGet(() -> new TaskWorkPeriod(task.getId(), task.getOperator().getId(),
                        task.getClaimedAt() != null ? task.getClaimedAt() : task.getStartTime(),
                        task.getEndTime(), null, false));
        period.finish(now, completed);
        periods.save(period);
    }

    public void onDeclined(SupportTask task, LocalDateTime now) {
        onReleased(task, now, false);
        offers.findByTaskIdAndOperatorId(task.getId(), task.getOperator().getId()).ifPresent(offer -> offer.decline(now));
    }

    public void onDeleted(SupportTask task, LocalDateTime now) {
        if (task.getStatus() == TaskStatus.ASSIGNED) {
            onReleased(task, now, false);
        } else if (task.getStatus() == TaskStatus.DONE && task.getCompletedAt() != null
                && task.getOperator() != null && task.getEndTime() != null) {
            boolean tracked = periods.findAllByOperatorId(task.getOperator().getId()).stream()
                    .anyMatch(period -> task.getId().equals(period.getTaskId()) && period.isCompleted());
            if (!tracked) {
                onReleased(task, task.getCompletedAt(), true);
            }
        }
        offers.findAllByTaskId(task.getId()).stream().filter(offer -> offer.isPendingAt(now))
                .forEach(offer -> offer.excuse(now, "Заявка удалена до истечения срока ответа", "Система"));
    }

    public void requestReview(Long taskId, User requester, String reason) {
        SupportTask task = lockTask(taskId);
        boolean creator = task.getCreatedBy() != null && task.getCreatedBy().getId().equals(requester.getId());
        if (!creator && requester.getRole() != User.Role.ADMIN) {
            throw new IllegalArgumentException("Запросить проверку может автор заявки или администратор");
        }
        if (task.getStatus() != TaskStatus.DONE || task.getOperator() == null || task.getCompletedAt() == null) {
            throw new IllegalArgumentException("Проверка доступна для закрытой заявки с исполнителем");
        }
        if (reviews.existsById(taskId)) {
            throw new IllegalArgumentException("Проверка этой заявки уже зарегистрирована");
        }
        if (LocalDateTime.now(clock).isAfter(PerformanceScoreService.qualityMaturity(task.getCompletedAt()))) {
            throw new IllegalArgumentException("Пять рабочих дней на запрос о переделке уже прошли");
        }
        reviews.save(new TaskQualityReview(taskId, requester.getUsername(), LocalDateTime.now(clock),
                requiredReason(reason)));
    }

    public void decideReview(Long taskId, User admin, boolean fault, String reason) {
        tasks.findLockedById(taskId);
        if (admin.getRole() != User.Role.ADMIN) {
            throw new IllegalArgumentException("Решение по переделке принимает администратор");
        }
        TaskQualityReview review = reviews.findById(taskId)
                .filter(record -> record.getOperatorFault() == null)
                .orElseThrow(() -> new IllegalArgumentException("Нет проверки, ожидающей решения"));
        review.decide(admin.getUsername(), LocalDateTime.now(clock), fault, requiredReason(reason));
    }

    private SupportTask lockTask(Long taskId) {
        return tasks.findLockedById(taskId).filter(task -> !task.isDeleted())
                .orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
    }

    private User lockOperator(Long operatorId) {
        return users.findLockedById(operatorId).filter(user -> user.getRole() == User.Role.OPERATOR)
                .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
    }

    private String requiredReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Укажите причину");
        }
        return reason.trim();
    }
}
