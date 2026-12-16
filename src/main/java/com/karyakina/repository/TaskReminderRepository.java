package com.karyakina.repository;

import com.karyakina.domain.TaskReminder;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;

public interface TaskReminderRepository extends JpaRepository<TaskReminder, Long> {
    List<TaskReminder> findAllByOwnerIdAndStateOrderByDueAtAsc(Long ownerId, TaskReminder.State state);
    @Modifying
    @Query("update TaskReminder r set r.state = com.karyakina.domain.TaskReminder.State.SKIPPED,"
        + " r.processedAt = :now, r.cancellationReason = 'Доставка личных напоминаний отключена в настройках'"
        + " where r.ownerId = :userId and r.state = com.karyakina.domain.TaskReminder.State.PENDING and r.dueAt <= :now")
    int
    skipDueForUser(Long userId, LocalDateTime now);
    @Query("select r.taskId from TaskReminder r where r.id = :id") Optional<Long> findTaskId(Long id);
    List<TaskReminder> findAllByTaskIdAndOwnerIdOrderByDueAtAscIdAsc(Long taskId, Long ownerId);
    List<TaskReminder> findAllByTaskId(Long taskId);
    @Query("select r.id from TaskReminder r where r.repeatEveryDays is not null and r.repeatsStopped = false"
        + " and r.nextReminderId is null and r.state in (com.karyakina.domain.TaskReminder.State.SENT, com.karyakina.domain.TaskReminder.State.SKIPPED) order by r.id")
    List<Long>
    findRepeatsWithoutNext(Pageable page);
    List<TaskReminder> findAllByTaskIdAndState(Long taskId, TaskReminder.State state);

    @Query("select r.id from TaskReminder r where r.state = com.karyakina.domain.TaskReminder.State.PENDING"
        + " and r.dueAt <= :now order by r.dueAt, r.id")
    List<Long>
    findDueIds(LocalDateTime now, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from TaskReminder r where r.id = :id")
    Optional<TaskReminder> findLockedById(Long id);

    @Modifying
    @Query(value = "update task_reminder r set state='CANCELLED', processed_at=:now,"
            + " cancellation_reason='Заявка больше не находится в работе'"
            + " where r.state='PENDING' and not exists (select 1 from support_task t where t.id=r.task_id"
            + " and t.deleted=false and t.status = 'ASSIGNED')",
        nativeQuery = true)
    int
    cancelInactive(LocalDateTime now);
}
