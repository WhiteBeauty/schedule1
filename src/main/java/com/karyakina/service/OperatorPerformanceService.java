package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorPerformance;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Коэффициент по рабочим сменам и справочная статистика закрытых заявок. */
@Service
@Transactional(readOnly = true)
public class OperatorPerformanceService {
    private final SupportTaskRepository taskRepository;
    private final UserRepository userRepository;
    private final CompletionSlaService completionSla;
    private final SettingsService settings;
    private final PerformanceScoreService scoreService;
    private final PerformanceAdjustmentService adjustments;

    public OperatorPerformanceService(SupportTaskRepository taskRepository, UserRepository userRepository,
        CompletionSlaService completionSla, PerformanceScoreService scoreService, SettingsService settings,
        PerformanceAdjustmentService adjustments) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.completionSla = completionSla;
        this.scoreService = scoreService;
        this.settings = settings;
        this.adjustments = adjustments;
    }

    /** Все операторы, отсортированы по коэффициенту — для сводной таблицы админа. */
    public List<OperatorPerformance> computeAll() {
        return computeAll(settings.slaSettings(null));
    }

    public List<OperatorPerformance> computeAll(SettingsService.SlaSettings options) {
        return userRepository.findByRole(User.Role.OPERATOR)
            .stream()
            .map(operator -> computeFor(operator, options, completedTasksFor(operator.getId())))
            .sorted(Comparator.comparingDouble(OperatorPerformance::coefficient)
                        .reversed()
                        .thenComparing(OperatorPerformance::operatorId))
            .toList();
    }

    public OperatorPerformance computeFor(Long operatorId) {
        return computeFor(operatorId, settings.slaSettings(null));
    }

    public OperatorPerformance computeFor(Long operatorId, SettingsService.SlaSettings options) {
        return computeDetail(operatorId, options).performance();
    }

    public Detail computeDetail(Long operatorId, SettingsService.SlaSettings options) {
        User operator = userRepository.findById(operatorId)
                            .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        List<SupportTask> completed = completedTasksFor(operatorId);
        return new Detail(computeFor(operator, options, completed), completed);
    }

    private OperatorPerformance computeFor(
        User operator, SettingsService.SlaSettings options, List<SupportTask> completed) {
        int completedCount = completed.size();
        int weightedScore = completed.stream().mapToInt(SupportTask::getPriority).sum();
        double avgPriority = completedCount == 0 ? 0 : weightedScore / (double) completedCount;

        OptionalDouble avgComplexityOpt = completed.stream()
                                              .filter(t -> t.getComplexity() != null)
                                              .mapToInt(SupportTask::getComplexity)
                                              .average();
        Double avgComplexity = avgComplexityOpt.isPresent() ? avgComplexityOpt.getAsDouble() : null;

        var score = scoreService.compute(operator.getId(), completed);
        return new OperatorPerformance(operator.getId(), operator.getUsername(), completedCount, avgPriority,
            avgComplexity, completionSla.calculate(operator.getId(), completed, options), score,
            adjustments.summarize(operator.getId(), score));
    }

    /** Разбор "сколько и как сделано" по клику на оператора — новые сверху. */
    public List<SupportTask> completedTasksFor(Long operatorId) {
        var reset=userRepository.findById(operatorId).map(User::getPerformanceResetAt).orElse(null);
        return taskRepository.findAllByOperatorIdAndStatus(operatorId, TaskStatus.DONE)
            .stream()
            .filter(task->reset==null || task.getClaimedAt()!=null && !task.getClaimedAt().isBefore(reset))
            .sorted(Comparator.comparing(
                SupportTask::getCompletedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();
    }

    public record Detail(OperatorPerformance performance, List<SupportTask> tasks) {}
}
