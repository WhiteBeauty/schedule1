package com.karyakina.service;
import com.karyakina.domain.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
@Service
public class TaskAccessService {
    public void requireRead(SupportTask task, User viewer) {
        if (task.isDeleted())
            throw new AccessDeniedException("Заявка удалена");
        if (viewer.getRole() == User.Role.ADMIN)
            return;
        if (task.getStatus() == TaskStatus.UNASSIGNED && viewer.getRole() == User.Role.OPERATOR
            && task.getPriority() > viewer.getMaxPriority())
            throw new AccessDeniedException("Приоритет выше допуска");
        if (task.getStatus() == TaskStatus.UNASSIGNED
            || task.getCreatedBy() != null && viewer.getId().equals(task.getCreatedBy().getId())
            || task.getOperator() != null && viewer.getId().equals(task.getOperator().getId())
            || task.getAddressedTo() != null && viewer.getId().equals(task.getAddressedTo().getId()))
            return;
        throw new AccessDeniedException("Нет доступа к этой заявке");
    }
}
