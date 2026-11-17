package com.karyakina.repository;

import com.karyakina.domain.RecurringTaskDefinition;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecurringTaskDefinitionRepository extends JpaRepository<RecurringTaskDefinition, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from RecurringTaskDefinition r where r.id = :id")
    java.util.Optional<RecurringTaskDefinition> lockById(@org.springframework.data.repository.query.Param("id") Long id);

    boolean existsByAddressedToIdOrCreatedById(Long addressedToId, Long createdById);
}
