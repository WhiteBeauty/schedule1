package com.karyakina.repository;
import com.karyakina.domain.AbsenceReturnRequest;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface AbsenceReturnRequestRepository extends JpaRepository<AbsenceReturnRequest, Long> {
    List<AbsenceReturnRequest> findAllByOperatorIdOrderByIdDesc(Long id);
    List<AbsenceReturnRequest> findAllByStateOrderByIdAsc(AbsenceReturnRequest.State state);
    boolean existsByOperatorIdAndState(Long id, AbsenceReturnRequest.State state);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AbsenceReturnRequest r where r.id=:id")
    Optional<AbsenceReturnRequest> findLockedById(@Param("id") Long id);
}
