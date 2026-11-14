package com.karyakina.repository;

import com.karyakina.domain.TaskOffer;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TaskOfferRepository extends JpaRepository<TaskOffer, Long> {
    List<TaskOffer> findAllByTaskId(Long taskId);
    List<TaskOffer> findAllByOperatorIdOrderByOfferedAtDesc(Long operatorId);
    Optional<TaskOffer> findByTaskIdAndOperatorId(Long taskId, Long operatorId);
}
