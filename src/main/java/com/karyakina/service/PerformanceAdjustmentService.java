package com.karyakina.service;

import com.karyakina.domain.PerformanceAdjustment;
import com.karyakina.domain.User;
import com.karyakina.dto.AdjustmentSummary;
import com.karyakina.dto.PerformanceScore;
import com.karyakina.dto.PerformanceTaskScore;
import com.karyakina.repository.PerformanceAdjustmentRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class PerformanceAdjustmentService {
    private static final BigDecimal BONUS = new BigDecimal("0.10");
    private static final BigDecimal PENALTY = new BigDecimal("-0.25");
    private final PerformanceAdjustmentRepository adjustments;
    private final UserRepository users;
    private final SupportTaskRepository tasks;
    private final PerformanceScoreService scores;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public PerformanceAdjustmentService(PerformanceAdjustmentRepository adjustments, UserRepository users,
                                        SupportTaskRepository tasks, PerformanceScoreService scores,
                                        Clock clock, PlatformTransactionManager transactionManager) {
        this.adjustments = adjustments;
        this.users = users;
        this.tasks = tasks;
        this.scores = scores;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public void refreshAll() {
        for (User operator : users.findByRole(User.Role.OPERATOR)) {
            refresh(operator.getId());
        }
    }

    public void refresh(Long operatorId) {
        transactions.executeWithoutResult(transaction -> {
            if (users.findLockedById(operatorId).isEmpty()) return;
            var completed = tasks.findAllByOperatorIdAndStatus(operatorId, com.karyakina.domain.TaskStatus.DONE);
            var score = scores.compute(operatorId, completed);
            var existing = adjustments.findAllByOperatorIdOrderByAwardedAtDescIdDesc(operatorId);
            for (var detail : score.details()) {
                var kind = eligibleKind(detail);
                if (kind == null || existing.stream().anyMatch(record ->
                        record.getTaskId().equals(detail.taskId()) && record.getKind() == kind)) {
                    continue;
                }
                boolean bonus = kind == PerformanceAdjustment.Kind.BONUS;
                adjustments.save(new PerformanceAdjustment(operatorId, detail.taskId(), detail.number(), detail.title(),
                        kind, bonus ? BONUS : PENALTY,
                        bonus ? "Максимальный доступный приоритет, выполнено в срок, качество зачтено"
                                : "Переделка по вине исполнителя подтверждена администратором",
                        LocalDateTime.now(clock)));
            }
        });
    }

    public AdjustmentSummary summarize(Long operatorId, PerformanceScore base) {
        var details = base.details().stream().collect(Collectors.toMap(PerformanceTaskScore::taskId, detail -> detail));
        List<AdjustmentSummary.Entry> entries = adjustments.findAllByOperatorIdOrderByAwardedAtDescIdDesc(operatorId)
                .stream().map(record -> new AdjustmentSummary.Entry(record, record.getCancelledAt() == null
                        && record.getKind() == eligibleKind(details.get(record.getTaskId())))).toList();
        BigDecimal raw = entries.stream().filter(AdjustmentSummary.Entry::counted)
                .map(entry -> entry.adjustment().getAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal applied = raw.max(new BigDecimal("-2")).min(BigDecimal.ONE);
        BigDecimal result = BigDecimal.valueOf(base.coefficient()).add(applied).max(BigDecimal.ZERO)
                .min(new BigDecimal("8")).setScale(2, RoundingMode.HALF_UP);
        return new AdjustmentSummary(raw.doubleValue(), applied.doubleValue(), result.doubleValue(), entries);
    }

    public Long cancel(Long adjustmentId, User admin, String reason) {
        if (admin.getRole() != User.Role.ADMIN) {
            throw new IllegalArgumentException("Отменить начисление может только администратор");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Укажите причину отмены");
        }
        return transactions.execute(transaction -> {
            var record = adjustments.findById(adjustmentId)
                    .orElseThrow(() -> new IllegalArgumentException("Начисление не найдено"));
            users.findLockedById(record.getOperatorId())
                    .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
            Long operatorId = record.getOperatorId();
            adjustments.cancelIfActive(adjustmentId, LocalDateTime.now(clock), admin.getUsername(), reason.trim());
            return operatorId;
        });
    }

    public String bonusExplanation(PerformanceTaskScore detail, AdjustmentSummary summary) {
        if(detail.qualityScore()==null)return "";
        var bonus = summary.entries().stream().filter(entry -> entry.adjustment().getTaskId().equals(detail.taskId())
                && entry.adjustment().getKind() == PerformanceAdjustment.Kind.BONUS).findFirst().orElse(null);
        if (bonus != null && bonus.adjustment().getCancelledAt() != null) return "Поощрение отменено администратором";
        if (detail.priority() == null || !detail.priority().equals(detail.maximumPriority())) {
            return "Приоритет ниже максимального допуска исполнителя";
        }
        if (detail.qualityScore() == null) return "";
        if (detail.qualityScore() == 0) return "Подтверждена переделка; применяется штраф";
        if (detail.deadlineScore() == null) return "Недостаточно отметок смен для оценки срока";
        if (detail.deadlineScore() < 1) return "Работа завершена с рабочей просрочкой";
        return bonus != null && bonus.counted() ? "Начислено +0,10 (общая поправка ограничена от −2 до +1)"
                : "Условия выполнены; ожидает пересчёта в течение минуты";
    }

    private PerformanceAdjustment.Kind eligibleKind(PerformanceTaskScore detail) {
        if (detail == null || detail.qualityScore() == null) return null;
        if (detail.qualityScore() == 0) return PerformanceAdjustment.Kind.PENALTY;
        if (detail.deadlineScore() != null && detail.deadlineScore() == 1
                && detail.priority() != null && detail.priority() == detail.maximumPriority()) {
            return PerformanceAdjustment.Kind.BONUS;
        }
        return null;
    }
}
