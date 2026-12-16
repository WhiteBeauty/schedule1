package com.karyakina.service;
import com.karyakina.domain.RecurringTaskDefinition;
import com.karyakina.domain.User;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class RecurringManagementService {
    private final RecurringTaskDefinitionRepository definitions;
    public RecurringManagementService(RecurringTaskDefinitionRepository definitions) {
        this.definitions = definitions;
    }
    @Transactional(readOnly = true)
    public List<RecurringTaskDefinition> list(User actor) {
        requireAdmin(actor);
        return definitions.findAll()
            .stream()
            .sorted(java.util.Comparator.comparing(RecurringTaskDefinition::getId))
            .toList();
    }
    @Transactional
    public void pause(Long id, boolean paused, User actor) {
        requireAdmin(actor);
        definitions.lockById(id)
            .orElseThrow(() -> new IllegalArgumentException("Шаблон не найден"))
            .setPaused(paused);
    }
    private void requireAdmin(User actor) {
        if (actor.getRole() != User.Role.ADMIN)
            throw new org.springframework.security.access.AccessDeniedException("Доступно администратору");
    }
}
