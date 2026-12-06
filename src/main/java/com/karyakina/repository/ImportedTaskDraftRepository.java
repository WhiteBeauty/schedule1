package com.karyakina.repository;

import com.karyakina.domain.ImportedTaskDraft;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.List;

public interface ImportedTaskDraftRepository extends JpaRepository<ImportedTaskDraft, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from ImportedTaskDraft d where d.id = :id")
    java.util.Optional<ImportedTaskDraft> lockById(Long id);

    boolean existsByOwnerId(Long ownerId);
    List<ImportedTaskDraft> findAllByOwnerIdAndPublishedTaskIdIsNullOrderByIdAsc(Long ownerId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from ImportedTaskDraft d where d.ownerId = :owner and d.publishedTaskId is null order by d.id")
    List<ImportedTaskDraft> pendingForUpdate(@Param("owner") Long owner);
}
