package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorPerformance;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;
import org.springframework.transaction.annotation.Transactional;

/** Коэффициент по рабочим сменам и справочная статистика закрытых заявок. */
@Service
@Transactional(readOnly = true)
public class OperatorPerformanceService {

    private final SupportTaskRepository taskRepository;
    private final UserRepository userRepository;
    private final SettingsService settingsService;
    private final PerformanceScoreService scoreService;

    public OperatorPerformanceService(SupportTaskRepository taskRepository, UserRepository userRepository,
                                       SettingsService settingsService, PerformanceScoreService scoreService) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.settingsService = settingsService;
        this.scoreService = scoreService;
    }

    /** Все операторы, отсортированы по коэффициенту — для сводной таблицы админа. */
    public List<OperatorPerformance> computeAll() {
        return userRepository.findByRole(User.Role.OPERATOR).stream()
                .map(this::computeFor)
                .sorted(Comparator.comparingDouble(OperatorPerformance::coefficient).reversed()
                        .thenComparing(OperatorPerformance::operatorId))
                .toList();
    }

    public OperatorPerformance computeFor(Long operatorId) {
        User operator = userRepository.findById(operatorId)
                .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        return computeFor(operator);
    }

    public OperatorPerformance computeFor(User operator) {
        List<SupportTask> completed = taskRepository.findAllByOperatorIdAndStatus(operator.getId(), TaskStatus.DONE);

        int completedCount = completed.size();
        int weightedScore = completed.stream().mapToInt(t -> t.getPriority() + 1).sum();
        double avgPriority = completedCount == 0 ? 0 : weightedScore / (double) completedCount;

        int completionTargetMinutes = settingsService.getStageCompletionDeviationTargetHours() * 60;
        int overdue = (int) completed.stream()
                .map(SupportTask::getCompletionDeltaMinutes)
                .filter(delta -> delta != null && delta > completionTargetMinutes)
                .count();
        double overdueRate = completedCount == 0 ? 0 : overdue / (double) completedCount;

        OptionalDouble avgComplexityOpt = completed.stream()
                .filter(t -> t.getComplexity() != null)
                .mapToInt(SupportTask::getComplexity)
                .average();
        Double avgComplexity = avgComplexityOpt.isPresent() ? avgComplexityOpt.getAsDouble() : null;

        return new OperatorPerformance(operator.getId(), operator.getUsername(), completedCount,
                avgPriority, avgComplexity, overdue, overdueRate, scoreService.compute(operator.getId(), completed));
    }

    /** Разбор "сколько и как сделано" по клику на оператора — новые сверху. */
    public List<SupportTask> completedTasksFor(Long operatorId) {
        return taskRepository.findAllByOperatorIdAndStatus(operatorId, TaskStatus.DONE).stream()
                .sorted(Comparator.comparing(SupportTask::getCompletedAt).reversed())
                .toList();
    }
}
