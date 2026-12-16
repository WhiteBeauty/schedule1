package com.karyakina.repository;
import com.karyakina.domain.ProblemTemplate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ProblemTemplateRepository extends JpaRepository<ProblemTemplate, Long> {
    List<ProblemTemplate> findAllByActiveTrueOrderByTitleAscIdAsc();
}
