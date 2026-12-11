package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class PlacementQueueService {
    private final SupportTaskRepository tasks;
    private final RecurringTaskDefinitionRepository definitions;
    private final ImportedTaskDraftRepository drafts;
    private final ScheduleService schedule;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public PlacementQueueService(SupportTaskRepository tasks, RecurringTaskDefinitionRepository definitions,
                                  ImportedTaskDraftRepository drafts, ScheduleService schedule,
                                  PlatformTransactionManager manager, Clock clock) {
        this.tasks=tasks; this.definitions=definitions; this.drafts=drafts; this.schedule=schedule;
        this.transactions=new TransactionTemplate(manager); this.clock=clock;
    }

    @Transactional(readOnly = true)
    public List<SupportTask> tasksFor(User viewer) {
        return tasks.findAllByStatusOrderByPriorityDescStartTimeAsc(TaskStatus.PLACEMENT_PENDING).stream()
                .filter(task -> canSee(task, viewer)).toList();
    }

    @Transactional(readOnly = true)
    public List<RecurringTaskDefinition> definitionsFor(User viewer) {
        return definitions.findAll().stream().filter(def -> def.getPlacementFailure()!=null)
                .filter(def -> viewer.getRole()==User.Role.ADMIN
                        || def.getCreatedBy()!=null && viewer.getId().equals(def.getCreatedBy().getId())
                        || def.getAddressedTo()!=null && viewer.getId().equals(def.getAddressedTo().getId())).toList();
    }

    @Transactional(readOnly = true)
    public List<ImportedTaskDraft> draftsFor(User viewer) {
        return drafts.findAll().stream().filter(draft -> draft.getPublishedTaskId()==null && draft.getPlacementFailure()!=null)
                .filter(draft -> viewer.getRole()==User.Role.ADMIN || viewer.getId().equals(draft.getOwnerId())).toList();
    }

    @Transactional(readOnly=true)
    public List<SupportTask> conflictsFor(User viewer){
        return tasks.findAllByStatusOrderByPriorityDescStartTimeAsc(TaskStatus.ASSIGNED).stream()
                .filter(task->task.getPlanningConflict()!=null)
                .filter(task->viewer.getRole()==User.Role.ADMIN || task.getOperator()!=null&&viewer.getId().equals(task.getOperator().getId())
                    || task.getCreatedBy()!=null&&viewer.getId().equals(task.getCreatedBy().getId())).toList();
    }
    public void recoverOrphan(Long id,User viewer){schedule.recoverOrphanToPool(id,viewer);}
    public void retryTask(Long id, User viewer) {
        SupportTask task=tasks.findById(id).orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));
        if (!canSee(task,viewer)) throw new AccessDeniedException("Нет доступа к этой заявке");
        try {
            transactions.executeWithoutResult(status -> schedule.retryPlacement(id));
        } catch (RuntimeException exception) {
            String reason=exception instanceof IllegalArgumentException ? exception.getMessage() : "Не удалось разместить заявку. Повторите попытку позже";
            transactions.executeWithoutResult(status -> tasks.findLockedById(id).ifPresent(current -> {
                if (current.getStatus()==TaskStatus.PLACEMENT_PENDING) current.placementFailed(reason,LocalDateTime.now(clock));
            }));
            throw new IllegalArgumentException(reason);
        }
    }

    private boolean canSee(SupportTask task,User viewer) {
        return viewer.getRole()==User.Role.ADMIN
                || task.getCreatedBy()!=null && viewer.getId().equals(task.getCreatedBy().getId())
                || task.getAddressedTo()!=null && viewer.getId().equals(task.getAddressedTo().getId());
    }
}
