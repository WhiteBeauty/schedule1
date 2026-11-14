package com.karyakina.repository;

import com.karyakina.domain.TaskQualityReview;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface TaskQualityReviewRepository extends JpaRepository<TaskQualityReview, Long> {
    List<TaskQualityReview> findAllByOperatorFaultIsNullOrderByRequestedAtAsc();
}
