package com.karyakina.service;

import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class WeekendWorkflowTest {
    private static final LocalDateTime SATURDAY = LocalDateTime.of(2026, 11, 28, 10, 0);

    @TestConfiguration
    static class SaturdayClock {
        @Bean
        @Primary
        Clock weekendClock() {
            ZoneId zone = ZoneId.of("Europe/Moscow");
            return Clock.fixed(SATURDAY.atZone(zone).toInstant(), zone);
        }
    }

    @Autowired private TaskCreationService creation;
    @Autowired private ScheduleService schedule;
    @Autowired private UserRepository users;

    @Test
    void unassignedUrgentCanBeCreatedClaimedAndCompletedOnSaturday() {
        User admin = user(User.Role.ADMIN);
        User operator = user(User.Role.OPERATOR);
        TaskRequest request = request();
        var task = creation.create(request, TaskType.URGENT, admin);
        assertEquals(TaskStatus.UNASSIGNED, task.getStatus());
        assertEquals(SATURDAY, task.getStartTime());

        schedule.claimTask(task.getId(), operator.getId());
        schedule.completeTask(task.getId(), operator.getId());

        var saved = schedule.getTask(task.getId());
        assertEquals(TaskStatus.DONE, saved.getStatus());
        assertEquals(SATURDAY, saved.getCompletedAt());
        assertEquals(SATURDAY.toLocalDate(), saved.getStartTime().toLocalDate());
    }

    @Test
    void addressedPlannedWorkKeepsItsOperatorOnSaturdayWithoutHistoricalFacts() {
        TaskRequest request = request();
        request.setAddressedToId(user(User.Role.OPERATOR).getId());
        request.setStartTime(SATURDAY);
        var task = creation.create(request, TaskType.PLANNED, user(User.Role.ADMIN));
        assertEquals(TaskStatus.ASSIGNED, task.getStatus());
        assertEquals(request.getAddressedToId(), task.getOperator().getId());
        assertEquals(SATURDAY, task.getStartTime());
        assertFalse(task.isHistoricalEntry());
    }

    private TaskRequest request() {
        TaskRequest request = new TaskRequest();
        request.setTitle("Работа в выходной");
        request.setDepartment("ИТ");
        request.setDurationMinutes(30);
        return request;
    }

    private User user(User.Role role) {
        User user = new User("weekend_" + UUID.randomUUID(), "unused", role);
        user.setDailyTaskLimit(0);
        return users.save(user);
    }
}
