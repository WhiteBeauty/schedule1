package com.karyakina.repository;

import com.karyakina.domain.TaskHistory;
import com.karyakina.domain.TaskHistoryAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskHistoryRepository extends JpaRepository<TaskHistory, Long> {

    List<TaskHistory> findAllByTaskIdOrderByChangedAtDesc(Long taskId);
    List<TaskHistory> findAllByTaskIdOrderByChangedAtDescIdDesc(Long taskId);
    List<TaskHistory> findAllByActionOrderByChangedAtDescIdDesc(TaskHistoryAction action);
}
