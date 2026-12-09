package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.dto.OverallSla;
import com.karyakina.repository.SupportTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class OverallSlaService {
    private final SupportTaskRepository tasks;
    private final Clock clock;
    public OverallSlaService(SupportTaskRepository tasks, Clock clock) {
        this.tasks = tasks;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OverallSla forAdministrator() { return classify(tasks.findAll(), LocalDateTime.now(clock)); }

    /** Завершение ровно в срок допустимо. Любое положительное отклонение — нарушение. */
    public OverallSla classify(List<SupportTask> tasks, LocalDateTime now) {
        List<SupportTask> onTime = new ArrayList<>(), late = new ArrayList<>(),
                overdue = new ArrayList<>(), within = new ArrayList<>(), unknown = new ArrayList<>();
        for (SupportTask task : tasks) {
            if (task.getStatus() == TaskStatus.CANCELLED || task.getStatus() == TaskStatus.REJECTED
                    || task.getStatus() == TaskStatus.DUPLICATE || task.getDuplicateOfId() != null) continue;
            var due = task.getCompletionDeadline();
            if (due == null || (task.getStatus() == TaskStatus.DONE && task.getCompletedAt() == null)) {
                unknown.add(task);
            } else if (task.getStatus() == TaskStatus.DONE) {
                (task.getCompletedAt().isAfter(due) ? late : onTime).add(task);
            } else {
                (now.isAfter(due) ? overdue : within).add(task);
            }
        }
        return new OverallSla(List.copyOf(onTime), List.copyOf(late), List.copyOf(overdue),
                List.copyOf(within), List.copyOf(unknown));
    }
}
