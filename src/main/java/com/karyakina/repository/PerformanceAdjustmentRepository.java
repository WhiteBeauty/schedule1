package com.karyakina.repository;

import com.karyakina.domain.PerformanceAdjustment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PerformanceAdjustmentRepository extends JpaRepository<PerformanceAdjustment, Long> {
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update PerformanceAdjustment a set a.cancelledAt = :at, " +
            "a.cancelledBy = :admin, a.cancellationReason = :reason where a.id = :id and a.cancelledAt is null")
    int cancelIfActive(@org.springframework.data.repository.query.Param("id") Long id,
                       @org.springframework.data.repository.query.Param("at") java.time.LocalDateTime at,
                       @org.springframework.data.repository.query.Param("admin") String admin,
                       @org.springframework.data.repository.query.Param("reason") String reason);

    List<PerformanceAdjustment> findAllByOperatorIdOrderByAwardedAtDescIdDesc(Long operatorId);
}
