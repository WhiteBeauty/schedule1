package com.karyakina.repository;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;

public interface SupportTaskRepository extends JpaRepository<SupportTask, Long> {
    @Query("select distinct t.recurringDefinitionId from SupportTask t where t.recurringDefinitionId is not null"
            + " and (t.status in :statuses or (t.status = com.karyakina.domain.TaskStatus.DUPLICATE"
            + " and exists (select main.id from SupportTask main where main.id = t.duplicateOfId and main.status in :statuses)))")
    java.util.Set<Long> findActiveRecurringDefinitionIds(@Param("statuses") java.util.Collection<TaskStatus> statuses);


    @Query(value = "select nextval('task_public_number_seq')", nativeQuery = true)
    Long nextPublicNumber();

    @Query("select t.operator.id from SupportTask t where t.id=:id")
    Optional<Long> findOperatorId(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from SupportTask t where t.id = :id")
    Optional<SupportTask> findLockedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from SupportTask t where t.operator.id = :operatorId and t.status = com.karyakina.domain.TaskStatus.ASSIGNED order by t.id")
    List<SupportTask> findAssignedForUpdate(@Param("operatorId") Long operatorId);

    List<SupportTask> findAllByDuplicateOfIdOrderByIdAsc(Long mainId);
    boolean existsByDuplicateOfId(Long mainId);

    @Query("select t from SupportTask t where t.duplicateOfId is null and t.id <> :id"
            + " and t.department is not null and t.status in :statuses order by t.submittedAt desc, t.id desc")
    List<SupportTask> findDuplicateCandidates(Long id, java.util.Collection<TaskStatus> statuses);

    List<SupportTask> findAllByOrderByStartTimeAsc();

    List<SupportTask> findAllByStartTimeBetween(LocalDateTime from, LocalDateTime to);

    List<SupportTask> findAllByTypeAndStartTimeBetween(TaskType type, LocalDateTime from, LocalDateTime to);

    /** Для разбора по стадиям за неделю (день 48) — каждая стадия бьётся на недели по своей отметке времени. */
    List<SupportTask> findAllBySubmittedAtBetween(LocalDateTime from, LocalDateTime to);

    List<SupportTask> findAllByApprovedAtBetween(LocalDateTime from, LocalDateTime to);

    List<SupportTask> findAllByCompletedAtBetween(LocalDateTime from, LocalDateTime to);

    List<SupportTask> findAllByStatusOrderByPriorityDescStartTimeAsc(TaskStatus status);

    /**
     * Атомарно "берёт" неадресованную заявку: назначает оператора и ставит
     * реальное место в расписании, но только если заявка ещё правда UNASSIGNED.
     * Если строк затронуто 0 — значит кто-то другой успел взять её первым
     * (классическая гонка "два оператора нажали 'Взять' одновременно") —
     * этим и достигается защита от двойного взятия, а не только UI-поллингом.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update SupportTask t set t.operator = :operator, t.status = com.karyakina.domain.TaskStatus.ASSIGNED, "
            + "t.startTime = :startTime, t.claimedAt = :claimedAt "
            + "where t.id = :id and t.status = com.karyakina.domain.TaskStatus.UNASSIGNED and t.deleted = false")
    int claim(@Param("id") Long id, @Param("operator") User operator, @Param("startTime") LocalDateTime startTime,
              @Param("claimedAt") LocalDateTime claimedAt);

    /** Есть ли у пользователя хоть одна заявка в любой из его возможных ролей — чтобы не дать админу удалить его и потерять историю. */
    @Query("select count(t) > 0 from SupportTask t where t.createdBy.id = :userId or t.operator.id = :userId "
            + "or t.addressedTo.id = :userId or t.completedBy.id = :userId")
    boolean existsByAnyUserRole(@Param("userId") Long userId);

    /** Все завершённые задачи конкретного оператора — для коэффициента и разбора "кто как работает" (день 46). */
    List<SupportTask> findAllByOperatorIdAndStatus(Long operatorId, TaskStatus status);
}
