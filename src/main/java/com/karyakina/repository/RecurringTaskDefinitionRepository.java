package com.karyakina.repository;

import com.karyakina.domain.RecurringTaskDefinition;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecurringTaskDefinitionRepository extends JpaRepository<RecurringTaskDefinition, Long> {

    boolean existsByAddressedToIdOrCreatedById(Long addressedToId, Long createdById);
}
