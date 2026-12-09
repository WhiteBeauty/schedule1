package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Программа только предлагает: допуск повышается на один уровень после подтверждения администратора. */
@Service
public class PriorityPromotionService {
    public record Offer(Long operatorId, String username, int currentPriority, int nextPriority,
        double coefficient, long qualifyingTasks) {}
    private final UserRepository users;
    private final SupportTaskRepository tasks;
    private final OperatorShiftRepository shifts;
    private final TaskQualityReviewRepository reviews;
    private final PriorityPromotionRepository history;
    private final PerformanceScoreService scores;
    private final PerformanceAdjustmentService adjustments;
    private final Clock clock;
    public PriorityPromotionService(UserRepository users, SupportTaskRepository tasks,
        OperatorShiftRepository shifts, TaskQualityReviewRepository reviews,
        PriorityPromotionRepository history, PerformanceScoreService scores,
        PerformanceAdjustmentService adjustments, Clock clock) {
        this.users = users;
        this.tasks = tasks;
        this.shifts = shifts;
        this.reviews = reviews;
        this.history = history;
        this.scores = scores;
        this.adjustments = adjustments;
        this.clock = clock;
    }
    @Transactional(readOnly = true)
    public List<Offer> offers() {
        return users.findByRole(User.Role.OPERATOR)
            .stream()
            .map(this::evaluate)
            .flatMap(Optional::stream)
            .sorted(Comparator.comparing(Offer::username).thenComparing(Offer::operatorId))
            .toList();
    }
    public Optional<Offer> evaluate(User operator) {
        if (operator.getRole() != User.Role.OPERATOR || operator.isPriorityPromotionDisabled()
            || operator.getMaxPriority() >= 7)
            return Optional.empty();
        var now = LocalDateTime.now(clock);
        var calendar = shifts.findAllByOperatorIdOrderByWorkDateDesc(operator.getId())
                           .stream()
                           .filter(day
                               -> day.getStatus() == OperatorShift.Status.PRESENT
                                   && !day.getWorkDate().atTime(day.getStartsAt()).isAfter(now))
                           .limit(20)
                           .toList();
        if (calendar.isEmpty())
            return Optional.empty();
        var cutoff = calendar.getLast().getWorkDate().atStartOfDay();
        var completed = tasks.findAllByOperatorIdAndStatus(operator.getId(), TaskStatus.DONE)
                            .stream()
                            .filter(task
                                -> task.getCompletedAt() != null && !task.getCompletedAt().isBefore(cutoff)
                                    && !task.getCompletedAt().isAfter(now))
                            .toList();
        var score = scores.computeWithin(operator.getId(), completed, cutoff);
        double coefficient = adjustments.summarize(operator.getId(), score).finalCoefficient();
        var completedIds = completed.stream().map(SupportTask::getId).collect(Collectors.toSet());
        long count =
            score.details()
                .stream()
                .filter(detail
                    -> completedIds.contains(detail.taskId()) && detail.capturedPriority()
                        && detail.priority() != null && detail.priority() == operator.getMaxPriority()
                        && detail.maximumPriority() == operator.getMaxPriority())
                .count();
        var workedIds = score.details()
                            .stream()
                            .map(com.karyakina.dto.PerformanceTaskScore::taskId)
                            .collect(Collectors.toSet());
        boolean rework = reviews.findAll().stream().anyMatch(review
            -> Boolean.TRUE.equals(review.getOperatorFault()) && review.getReviewedAt() != null
                && !review.getReviewedAt().isBefore(cutoff) && !review.getReviewedAt().isAfter(now)
                && (operator.getId().equals(review.getEvaluatedOperatorId())
                    || review.getEvaluatedOperatorId() == null && workedIds.contains(review.getTaskId())));
        return coefficient >= 6 && count >= 10 && !rework
            ? Optional.of(new Offer(operator.getId(), operator.getUsername(), operator.getMaxPriority(),
                operator.getMaxPriority() + 1, coefficient, count))
            : Optional.empty();
    }
    private User administrator(Long id) {
        return users.findById(id)
            .filter(user -> user.getRole() == User.Role.ADMIN)
            .orElseThrow(() -> new AccessDeniedException("Требуется роль администратора"));
    }
    @Transactional
    public void setDisabled(Long id, boolean disabled, Long actorId) {
        administrator(actorId);
        var operator = users.findLockedById(id)
                           .filter(user -> user.getRole() == User.Role.OPERATOR)
                           .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        operator.setPriorityPromotionDisabled(disabled);
    }
    @Transactional
    public void approve(Long id, int expectedPriority, Long actorId) {
        var admin = administrator(actorId);
        var operator =
            users.findLockedById(id).orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        if (operator.getMaxPriority() != expectedPriority)
            throw new IllegalArgumentException("Допуск уже изменился. Обновите список");
        var offer = evaluate(operator).orElseThrow(
            () -> new IllegalArgumentException("Условия повышения больше не выполнены"));
        history.save(new PriorityPromotion(id, admin.getUsername(), expectedPriority, offer.coefficient(),
            offer.qualifyingTasks(), LocalDateTime.now(clock)));
        operator.setMaxPriority(offer.nextPriority());
    }
}
