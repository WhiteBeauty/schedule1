package com.karyakina.repository;
import com.karyakina.domain.ProductionCalendarYear;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
public interface ProductionCalendarYearRepository extends JpaRepository<ProductionCalendarYear,Integer> {
    @Modifying @Query(value="insert into production_calendar_year(calendar_year) values (:year) on conflict do nothing",nativeQuery=true)
    void ensureYear(@Param("year") int year);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select y from ProductionCalendarYear y where y.calendarYear=:year")
    ProductionCalendarYear lockYear(@Param("year") int year);
}
