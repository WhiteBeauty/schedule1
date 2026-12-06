package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class RecurringLinkService {
    private final RecurringTaskDefinitionRepository definitions;
    private final SupportTaskRepository tasks;
    private final TaskHistoryService history;
    public RecurringLinkService(RecurringTaskDefinitionRepository definitions, SupportTaskRepository tasks, TaskHistoryService history) {
        this.definitions = definitions; this.tasks = tasks; this.history = history;
    }
    public record Candidate(Long id, String title, List<SupportTask> tasks) {}
    @Transactional(readOnly = true)
    public List<Candidate> candidates() {
        var existing = tasks.findAll();
        var active = tasks.findActiveRecurringDefinitionIds(List.of(TaskStatus.ASSIGNED, TaskStatus.UNASSIGNED, TaskStatus.PENDING_APPROVAL,
                TaskStatus.PLACEMENT_PENDING));
        return definitions.findAll().stream().filter(def -> !active.contains(def.getId())).map(def -> new Candidate(def.getId(), def.getTitle(),
                existing.stream().filter(task -> matches(def, task)).toList()))
                .filter(row -> !row.tasks().isEmpty()).toList();
    }
    private boolean matches(RecurringTaskDefinition def, SupportTask task) {
        Long owner = def.getCreatedBy() == null ? null : def.getCreatedBy().getId();
        Long author = task.getCreatedBy() == null ? null : task.getCreatedBy().getId();
        return task.getRecurringDefinitionId() == null && task.getType() == TaskType.PLANNED
                && (task.getStatus() == TaskStatus.ASSIGNED || task.getStatus() == TaskStatus.UNASSIGNED)
                && java.util.Objects.equals(def.getTitle(), task.getTitle())
                && java.util.Objects.equals(owner, author);
    }
    @Transactional
    public void link(Long definitionId, Long taskId, User admin) {
        if (admin.getRole() != User.Role.ADMIN) throw new IllegalArgumentException("Связь подтверждает администратор");
        var def = definitions.lockById(definitionId).orElseThrow(() -> new IllegalArgumentException("Шаблон не найден"));
        var task = tasks.findLockedById(taskId).orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
        if (!matches(def, task) || task.getStartTime() == null) {
            throw new IllegalArgumentException("Заявка не является доступным кандидатом для этого шаблона");
        }
        if (tasks.findActiveRecurringDefinitionIds(List.of(TaskStatus.ASSIGNED, TaskStatus.UNASSIGNED, TaskStatus.PENDING_APPROVAL, TaskStatus.PLACEMENT_PENDING))
                .contains(definitionId)) throw new IllegalArgumentException("У шаблона уже есть незавершённый экземпляр");
        task.setRecurringOccurrence(definitionId, task.getStartTime());
        history.record(task, TaskHistoryAction.UPDATED, "Администратор подтвердил связь с шаблоном повтора №" + definitionId, admin);
    }
}
