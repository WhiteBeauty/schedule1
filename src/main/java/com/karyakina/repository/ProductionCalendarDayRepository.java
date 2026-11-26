package com.karyakina.repository;
import com.karyakina.domain.ProductionCalendarDay;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
public interface ProductionCalendarDayRepository extends JpaRepository<ProductionCalendarDay,LocalDate> {
    List<ProductionCalendarDay> findAllByWorkDateBetweenOrderByWorkDateAsc(LocalDate from,LocalDate to);
}
