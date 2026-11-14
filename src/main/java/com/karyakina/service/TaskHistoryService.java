package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistory;
import com.karyakina.domain.TaskHistoryAction;
import com.karyakina.domain.User;
import com.karyakina.repository.TaskHistoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Журнал истории заявок (день 53, API-требование "нужна история") — отдельный
 * сервис, а не метод внутри {@link ScheduleService}, чтобы запись в историю
 * была одной явной строчкой на каждую точку жизненного цикла, а не терялась
 * среди остальной логики.
 */
@Service
public class TaskHistoryService {

    private final TaskHistoryRepository repository;
    private final Clock clock;

    public TaskHistoryService(TaskHistoryRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional
    public void record(SupportTask task, TaskHistoryAction action, String details, User actor) {
        String actorUsername = actor != null ? actor.getUsername() : null;
        repository.save(new TaskHistory(task.getId(), task.getTitle(), action, details, actorUsername,
                LocalDateTime.now(clock)));
    }

    public List<TaskHistory> findForTask(Long taskId) {
        return repository.findAllByTaskIdOrderByChangedAtDesc(taskId);
    }

    public List<TaskHistory> findDeclines() {
        return repository.findAllByActionOrderByChangedAtDescIdDesc(TaskHistoryAction.DECLINED);
    }

    public boolean hasDeclined(Long taskId) {
        return repository.existsByTaskIdAndAction(taskId, TaskHistoryAction.DECLINED);
    }
}
