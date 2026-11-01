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

/**
 * "Кто как работает" (день 46) — коэффициент оператора за всё время, в отличие
 * от еженедельной статистики в {@link WorkflowStatsService}. Защита от накрутки:
 * коэффициент = средний приоритет завершённых задач (1.0 — только низший
 * приоритет, 8.0 — только высший) умноженный на (1 − доля просроченных).
 * Набрать много ЛЁГКИХ (низкоприоритетных) задач эту цифру не поднимет —
 * считается средний вес, а не количество.
 *
 * <p>День 48: раньше "просроченность" считалась только по старому 15-минутному
 * SLA-нормативу реакции срочных заявок — Елизавета попросила убрать его вообще
 * ("реальная жизнь — это часы и дни"). Теперь просроченной считается ЛЮБАЯ
 * завершённая задача (плановая или срочная), у которой факт.завершение
 * разошлось с теоретическим планом (startTime + durationMinutes) больше, чем
 * на настраиваемый порог ({@link SettingsService#getStageCompletionDeviationTargetHours()}) —
 * честнее и полнее, чем раньше: учитываются ВСЕ типы задач, не только срочные.
 */
@Service
public class OperatorPerformanceService {

    private final SupportTaskRepository taskRepository;
    private final UserRepository userRepository;
    private final SettingsService settingsService;

    public OperatorPerformanceService(SupportTaskRepository taskRepository, UserRepository userRepository,
                                       SettingsService settingsService) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.settingsService = settingsService;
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

        int completionTargetMinutes = settingsService.getStageCompletionDeviationTargetHours() * 60;
        int overdue = (int) completed.stream()
                .map(SupportTask::getCompletionDeltaMinutes)
                .filter(delta -> delta != null && delta > completionTargetMinutes)
                .count();
        double overdueRate = completedCount == 0 ? 0 : overdue / (double) completedCount;

        double coefficient = avgPriority * (1 - overdueRate);

        OptionalDouble avgComplexityOpt = completed.stream()
                .filter(t -> t.getComplexity() != null)
                .mapToInt(SupportTask::getComplexity)
                .average();
        Double avgComplexity = avgComplexityOpt.isPresent() ? avgComplexityOpt.getAsDouble() : null;

        return new OperatorPerformance(operator.getId(), operator.getUsername(), completedCount,
                avgPriority, avgComplexity, overdue, overdueRate, coefficient);
    }

    /** Разбор "сколько и как сделано" по клику на оператора — новые сверху. */
    public List<SupportTask> completedTasksFor(Long operatorId) {
        return taskRepository.findAllByOperatorIdAndStatus(operatorId, TaskStatus.DONE).stream()
                .sorted(Comparator.comparing(SupportTask::getCompletedAt).reversed())
                .toList();
    }
}
