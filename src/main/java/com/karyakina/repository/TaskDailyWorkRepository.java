package com.karyakina.repository;
import com.karyakina.domain.TaskDailyWork;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface TaskDailyWorkRepository extends JpaRepository<TaskDailyWork, Long> {
    List<TaskDailyWork> findAllByOperatorId(Long operatorId);
    Optional<TaskDailyWork> findByTaskIdAndOperatorIdAndWorkDate(Long taskId,Long operatorId,java.time.LocalDate day);
    boolean existsByTaskIdAndOperatorIdAndWorkDate(Long taskId, Long operatorId, java.time.LocalDate day);
    List<TaskDailyWork> findAllByTaskIdIn(Collection<Long> ids);
}
