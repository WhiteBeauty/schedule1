package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorPerformance;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;

/**
 * "Кто как работает" (день 46) — коэффициент оператора за всё время, в отличие
 * от еженедельной SLA-статистики в {@link SlaStatsService}. Защита от накрутки:
 * коэффициент = средний приоритет завершённых задач (1.0 — только низший
 * приоритет, 8.0 — только высший) умноженный на (1 − доля нарушений SLA среди
 * его срочных). Набрать много ЛЁГКИХ (низкоприоритетных) задач эту цифру не
 * поднимет — считается средний вес, а не количество.
 */
@Service
public class OperatorPerformanceService {

    private final SupportTaskRepository taskRepository;
    private final UserRepository userRepository;

    public OperatorPerformanceService(SupportTaskRepository taskRepository, UserRepository userRepository) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
    }

    /** Все операторы, отсортированы по коэффициенту — для сводной таблицы админа. */
    public List<OperatorPerformance> computeAll() {
        return userRepository.findByRole(User.Role.OPERATOR).stream()
                .map(this::computeFor)
                .sorted(Comparator.comparingDouble(OperatorPerformance::coefficient).reversed())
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

        List<SupportTask> urgentCompleted = completed.stream().filter(t -> t.getType() == TaskType.URGENT).toList();
        int breached = (int) urgentCompleted.stream().filter(SupportTask::isSlaBreached).count();
        double breachRate = urgentCompleted.isEmpty() ? 0 : breached / (double) urgentCompleted.size();

        double coefficient = avgPriority * (1 - breachRate);

        OptionalDouble avgComplexityOpt = completed.stream()
                .filter(t -> t.getComplexity() != null)
                .mapToInt(SupportTask::getComplexity)
                .average();
        Double avgComplexity = avgComplexityOpt.isPresent() ? avgComplexityOpt.getAsDouble() : null;

        return new OperatorPerformance(operator.getId(), operator.getUsername(), completedCount,
                avgPriority, avgComplexity, urgentCompleted.size(), breached, breachRate, coefficient);
    }

    /** Разбор "сколько и как сделано" по клику на оператора — новые сверху. */
    public List<SupportTask> completedTasksFor(Long operatorId) {
        return taskRepository.findAllByOperatorIdAndStatus(operatorId, TaskStatus.DONE).stream()
                .sorted(Comparator.comparing(SupportTask::getCompletedAt).reversed())
                .toList();
    }
}
