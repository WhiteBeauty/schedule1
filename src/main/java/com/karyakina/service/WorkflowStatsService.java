package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.dto.OperatorStat;
import com.karyakina.dto.StageStat;
import com.karyakina.dto.UserCreatorStat;
import com.karyakina.dto.WeekStageStats;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;

/**
 * Статистика по реальным стадиям жизненного цикла заявки (день 48) — замена
 * старой еженедельной SLA-статистики (15 минут реакции), которую Елизавета
 * попросила убрать: "реальная жизнь — это часы и дни, а не секунды". Три
 * стадии: создание → одобрение, одобрение → появление исполнителя,
 * факт.завершение vs теоретический план. Пороги по каждой стадии
 * настраиваются в /admin/settings ({@link SettingsService}), не захардкожены.
 * Также считает персональную статистику по операторам/пользователям за неделю
 * (день 30) — "кто сколько сделал/у кого сколько сломалось".
 */
@Service
public class WorkflowStatsService {

    private final SupportTaskRepository repository;
    private final UserRepository userRepository;
    private final SettingsService settingsService;

    public WorkflowStatsService(SupportTaskRepository repository, UserRepository userRepository,
                                 SettingsService settingsService) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.settingsService = settingsService;
    }

    /** Разбор по трём стадиям за неделю — каждая бьётся на недели по своей собственной отметке времени. */
    public WeekStageStats computeWeekStageStats(LocalDate weekStart) {
        LocalDate weekEnd = weekStart.plusDays(7);

        List<SupportTask> approved = repository.findAllBySubmittedAtBetween(weekStart.atStartOfDay(), weekEnd.atStartOfDay())
                .stream().filter(t -> t.getApprovalStageMinutes() != null).toList();
        List<SupportTask> claimed = repository.findAllByApprovedAtBetween(weekStart.atStartOfDay(), weekEnd.atStartOfDay())
                .stream().filter(t -> t.getClaimStageMinutes() != null).toList();
        List<SupportTask> completed = repository.findAllByCompletedAtBetween(weekStart.atStartOfDay(), weekEnd.atStartOfDay());

        int approvalTarget = settingsService.getStageApprovalTargetHours() * 60;
        int claimTarget = settingsService.getStageClaimTargetHours() * 60;
        int completionTarget = settingsService.getStageCompletionDeviationTargetHours() * 60;

        List<StageStat> stages = new ArrayList<>();
        stages.add(stageStat("Создание → одобрение", approved, SupportTask::getApprovalStageMinutes, approvalTarget));
        stages.add(stageStat("Одобрение → взятие", claimed, SupportTask::getClaimStageMinutes, claimTarget));
        stages.add(stageStat("Факт.завершение vs план", completed, SupportTask::getCompletionDeltaMinutes, completionTarget));

        return new WeekStageStats(stages);
    }

    private StageStat stageStat(String label, List<SupportTask> tasks,
                                 java.util.function.Function<SupportTask, Long> minutesFn, int targetMinutes) {
        int measured = tasks.size();
        int onTarget = (int) tasks.stream().map(minutesFn).filter(m -> m != null && m <= targetMinutes).count();
        OptionalDouble avg = tasks.stream().map(minutesFn).filter(m -> m != null).mapToLong(Long::longValue).average();
        Double averageMinutes = avg.isPresent() ? avg.getAsDouble() : null;
        return new StageStat(label, measured, onTarget, averageMinutes, targetMinutes);
    }

    /** Сводная таблица по всем операторам — для админа (своя неделя, та же, что и в разборе по стадиям выше). */
    public List<OperatorStat> computeOperatorStats(LocalDate weekStart) {
        List<SupportTask> weekTasks = tasksInWeek(weekStart);
        return userRepository.findByRole(User.Role.OPERATOR).stream()
                .map(operator -> operatorStatFor(operator, weekTasks))
                .sorted(Comparator.comparingInt(OperatorStat::completedCount).reversed())
                .toList();
    }

    /** Личная статистика одного оператора — для его собственной страницы дашборда. */
    public OperatorStat computeOperatorStat(LocalDate weekStart, Long operatorId) {
        User operator = userRepository.findById(operatorId)
                .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        return operatorStatFor(operator, tasksInWeek(weekStart));
    }

    /** Сводная таблица по всем пользователям — для админа. */
    public List<UserCreatorStat> computeUserStats(LocalDate weekStart) {
        List<SupportTask> weekTasks = tasksSubmittedInWeek(weekStart);
        return userRepository.findByRole(User.Role.USER).stream()
                .map(user -> userStatFor(user, weekTasks))
                .sorted(Comparator.comparingInt(UserCreatorStat::createdCount).reversed())
                .toList();
    }

    /** Личная статистика одного пользователя — для его собственной страницы дашборда. */
    public UserCreatorStat computeUserStat(LocalDate weekStart, Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        return userStatFor(user, tasksSubmittedInWeek(weekStart));
    }

    private List<SupportTask> tasksInWeek(LocalDate weekStart) {
        return repository.findAllByStartTimeBetween(weekStart.atStartOfDay(), weekStart.plusDays(7).atStartOfDay());
    }

    /**
     * "Сколько заявок завёл пользователь на этой неделе" должно считаться по
     * моменту подачи ({@code submittedAt}), а не по плановой дате начала
     * задачи ({@code startTime}, как делает {@link #tasksInWeek}) — иначе
     * заявка, поданная сегодня на следующую неделю, не попадала бы в счётчик
     * этой недели, а старая заявка, сдвинутая пересчётом (день 39) на эту
     * неделю, засчиталась бы ошибочно. Для системных/админских заявок
     * {@code submittedAt} ставится в момент создания (совпадает с
     * {@code approvedAt}), так что фильтр работает одинаково для всех путей.
     */
    private List<SupportTask> tasksSubmittedInWeek(LocalDate weekStart) {
        return repository.findAllBySubmittedAtBetween(weekStart.atStartOfDay(), weekStart.plusDays(7).atStartOfDay());
    }

    private OperatorStat operatorStatFor(User operator, List<SupportTask> weekTasks) {
        List<SupportTask> own = weekTasks.stream()
                .filter(t -> t.getOperator() != null && t.getOperator().getId().equals(operator.getId()))
                .filter(t -> t.getStatus() == TaskStatus.DONE)
                .toList();
        int completed = own.size();
        int overdue = countOverdue(own);
        return new OperatorStat(operator.getUsername(), completed, overdue);
    }

    private UserCreatorStat userStatFor(User user, List<SupportTask> weekTasks) {
        List<SupportTask> own = weekTasks.stream()
                .filter(t -> t.getCreatedBy() != null && t.getCreatedBy().getId().equals(user.getId()))
                .toList();
        int created = own.size();
        int overdue = countOverdue(own.stream().filter(t -> t.getStatus() == TaskStatus.DONE).toList());
        return new UserCreatorStat(user.getUsername(), created, overdue);
    }

    /** Сколько из завершённых задач закончены позже допустимого отклонения от плана (та же логика, что в OperatorPerformanceService). */
    private int countOverdue(List<SupportTask> completedTasks) {
        int targetMinutes = settingsService.getStageCompletionDeviationTargetHours() * 60;
        return (int) completedTasks.stream()
                .map(SupportTask::getCompletionDeltaMinutes)
                .filter(delta -> delta != null && delta > targetMinutes)
                .count();
    }
}
