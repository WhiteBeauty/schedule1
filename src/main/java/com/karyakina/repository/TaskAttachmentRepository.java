package com.karyakina.repository;
import com.karyakina.domain.TaskAttachment;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface TaskAttachmentRepository extends JpaRepository<TaskAttachment, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from TaskAttachment a where a.id = :id")
    Optional<TaskAttachment> findLockedById(@Param("id") String id);
    @Query(
        "select a from TaskAttachment a where a.taskId = :taskId or (:definitionId is not null and a.recurringDefinitionId = :definitionId) order by a.filename, a.id")
    List<TaskAttachment>
    forTask(@Param("taskId") Long taskId, @Param("definitionId") Long definitionId);
    @Modifying
    @Query(
        "delete from TaskAttachment a where a.taskId is null and a.recurringDefinitionId is null and a.expiresAt < :now")
    int
    deleteExpiredDrafts(@Param("now") LocalDateTime now);
}
