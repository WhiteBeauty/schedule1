package com.karyakina.repository;

import com.karyakina.domain.TaskWorkPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TaskWorkPeriodRepository extends JpaRepository<TaskWorkPeriod, Long> {
    Optional<TaskWorkPeriod> findByTaskIdAndEndedAtIsNull(Long taskId);
    List<TaskWorkPeriod> findAllByOperatorId(Long operatorId);

}
