package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
@Service
public class PerformanceResetService {
    private final UserRepository users;private final PerformanceResetRepository audit;private final Clock clock;
    public PerformanceResetService(UserRepository users,PerformanceResetRepository audit,Clock clock){this.users=users;this.audit=audit;this.clock=clock;}
    @Transactional public void reset(Long operatorId,User administrator){
        if(administrator.getRole()!=User.Role.ADMIN)throw new org.springframework.security.access.AccessDeniedException("Статистику сбрасывает только администратор");
        var operator=users.findLockedById(operatorId).filter(user->user.getRole()==User.Role.OPERATOR).orElseThrow(()->new IllegalArgumentException("Оператор не найден"));
        var now=LocalDateTime.now(clock);
        audit.save(new PerformanceReset(operatorId,now,operator.getPerformanceResetAt(),administrator.getUsername()));
        operator.resetPerformance(now,administrator.getUsername());
    }
}
