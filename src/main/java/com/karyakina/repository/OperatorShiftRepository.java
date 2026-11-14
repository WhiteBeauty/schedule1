package com.karyakina.repository;

import com.karyakina.domain.OperatorShift;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface OperatorShiftRepository extends JpaRepository<OperatorShift, Long> {
    Optional<OperatorShift> findByOperatorIdAndWorkDate(Long operatorId, LocalDate date);
    List<OperatorShift> findAllByOperatorIdOrderByWorkDateDesc(Long operatorId);
}
