package com.karyakina.repository;

import com.karyakina.domain.SupportTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SupportTaskRepository extends JpaRepository<SupportTask, Long> {

    List<SupportTask> findAllByOrderByStartTimeAsc();
}
