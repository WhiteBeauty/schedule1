package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Автосохранение из браузерной сессии: использует штатную CSRF-защиту веб-цепочки. */
@RestController
public class TaskFieldController {
    private final ScheduleService schedules;
    private final UserRepository users;

    public TaskFieldController(ScheduleService schedules, UserRepository users) {
        this.schedules = schedules;
        this.users = users;
    }

    @PostMapping("/schedule/{id}/complexity/autosave")
    public ResponseEntity<?> saveComplexity(@PathVariable Long id,
                                            @RequestParam(required = false) Integer complexity,
                                            Authentication authentication) {
        User actor = users.findByUsername(authentication.getName()).orElseThrow();
        if (actor.getRole() != User.Role.OPERATOR) {
            return ResponseEntity.status(403).body(Map.of("message", "Изменять сложность может только исполнитель"));
        }
        try {
            if (complexity == null) {
                throw new IllegalArgumentException("Выберите сложность от 1 до 7");
            }
            schedules.setComplexity(id, actor.getId(), complexity);
            return ResponseEntity.ok(Map.of("value", complexity, "message", "Сохранено"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
