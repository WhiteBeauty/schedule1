package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.DaySlaStat;
import com.karyakina.dto.OperatorStat;
import com.karyakina.dto.UserCreatorStat;
import com.karyakina.dto.WeekSlaStats;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Считает статистику по SLA срочных заявок за неделю: сколько их было,
 * сколько превысили целевое время реакции, средняя реакция — по дням и
 * в целом за неделю. Берёт только то, что уже есть на SupportTask
 * (reactionMinutes/isSlaBreached), никаких новых хранимых данных не заводит.
 * Также считает персональную статистику по операторам/пользователям за ту же
 * неделю (день 30, по просьбе Елизаветы — не только проценты по SLA, но и
 * "кто сколько сделал/у кого сколько сломалось").
 */
@Service
public class SlaStatsService {

    private final SupportTaskRepository repository;
    private final UserRepository userRepository;

    public SlaStatsService(SupportTaskRepository repository, UserRepository userRepository) {
        this.repository = repository;
        this.userRepository = userRepository;
    }

    public WeekSlaStats computeWeekStats(LocalDate weekStart) {
        LocalDate weekEnd = weekStart.plusDays(7);
        // PENDING_APPROVAL/REJECTED (день 36) исключаем — у них ещё/уже нет requestedAt
        // (SLA-таймер стартует только с одобрения админом), считать их в статистике
        // реакции нечего, да и незрелые/отклонённые заявки туда не место.
        List<SupportTask> urgentTasks = repository.findAllByTypeAndStartTimeBetween(
                        TaskType.URGENT, weekStart.atStartOfDay(), weekEnd.atStartOfDay())
                .stream()
                .filter(t -> t.getStatus() != TaskStatus.PENDING_APPROVAL && t.getStatus() != TaskStatus.REJECTED)
                .toList();

        List<DaySlaStat> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate day = weekStart.plusDays(i);
            List<SupportTask> dayTasks = urgentTasks.stream()
                    .filter(task -> task.getStartTime().toLocalDate().equals(day))
                    .toList();
            days.add(new DaySlaStat(day, dayTasks.size(), countBreached(dayTasks), averageReaction(dayTasks)));
        }

        int totalUrgent = urgentTasks.size();
        int breachedCount = countBreached(urgentTasks);
        double breachPercentage = totalUrgent == 0 ? 0 : (breachedCount * 100.0 / totalUrgent);
        Double averageReaction = urgentTasks.isEmpty() ? null : averageReaction(urgentTasks);

        return new WeekSlaStats(days, totalUrgent, breachedCount, breachPercentage, averageReaction);
    }

    /** Сводная таблица по всем операторам — для админа (своя неделя, та же, что и в SLA-разбивке выше). */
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
        List<SupportTask> weekTasks = tasksInWeek(weekStart);
        return userRepository.findByRole(User.Role.USER).stream()
                .map(user -> userStatFor(user, weekTasks))
                .sorted(Comparator.comparingInt(UserCreatorStat::createdCount).reversed())
                .toList();
    }

    /** Личная статистика одного пользователя — для его собственной страницы дашборда. */
    public UserCreatorStat computeUserStat(LocalDate weekStart, Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        return userStatFor(user, tasksInWeek(weekStart));
    }

    private List<SupportTask> tasksInWeek(LocalDate weekStart) {
        return repository.findAllByStartTimeBetween(weekStart.atStartOfDay(), weekStart.plusDays(7).atStartOfDay());
    }

    private OperatorStat operatorStatFor(User operator, List<SupportTask> weekTasks) {
        List<SupportTask> own = weekTasks.stream()
                .filter(t -> t.getOperator() != null && t.getOperator().getId().equals(operator.getId()))
                .toList();
        int completed = (int) own.stream().filter(t -> t.getStatus() == TaskStatus.DONE).count();
        int breached = (int) own.stream().filter(t -> t.getType() == TaskType.URGENT && t.isSlaBreached()).count();
        return new OperatorStat(operator.getUsername(), completed, breached);
    }

    private UserCreatorStat userStatFor(User user, List<SupportTask> weekTasks) {
        List<SupportTask> own = weekTasks.stream()
                .filter(t -> t.getCreatedBy() != null && t.getCreatedBy().getId().equals(user.getId()))
                .toList();
        int created = own.size();
        int breached = (int) own.stream().filter(t -> t.getType() == TaskType.URGENT && t.isSlaBreached()).count();
        return new UserCreatorStat(user.getUsername(), created, breached);
    }

    private int countBreached(List<SupportTask> tasks) {
        return (int) tasks.stream().filter(SupportTask::isSlaBreached).count();
    }

    private double averageReaction(List<SupportTask> tasks) {
        return tasks.stream()
                .mapToLong(SupportTask::getReactionMinutes)
                .average()
                .orElse(0);
    }
}
