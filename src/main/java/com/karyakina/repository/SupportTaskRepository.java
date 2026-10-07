package com.karyakina.repository;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface SupportTaskRepository extends JpaRepository<SupportTask, Long> {

    List<SupportTask> findAllByOrderByStartTimeAsc();

    List<SupportTask> findAllByStartTimeBetween(LocalDateTime from, LocalDateTime to);

    List<SupportTask> findAllByTypeAndStartTimeBetween(TaskType type, LocalDateTime from, LocalDateTime to);
}
