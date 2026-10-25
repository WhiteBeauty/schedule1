package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * День 39: если оператор завершил задачу раньше/позже теоретического конца
 * (startTime + durationMinutes), последующие задачи того же оператора
 * сдвигаются на ту же разницу (с переносом на следующий рабочий день,
 * если сдвиг выходит за пределы рабочего окна 08:00-16:00).
 */
@SpringBootTest
@Transactional
class ScheduleServiceRescheduleTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /** Подменяется в каждом тесте через {@link #setClock}, чтобы задать точный момент "завершения". */
    private static volatile Clock currentClock = Clock.systemDefaultZone();

    @TestConfiguration
    static class SwitchableClockConfig {
        @Bean
        @Primary
        Clock switchableTestClock() {
            return new DelegatingClock();
        }
    }

    /** Часы, которые на каждый вызов читают текущее значение {@link #currentClock} — подмена "на лету" из теста. */
    static class DelegatingClock extends Clock {
        @Override
        public ZoneId getZone() {
            return currentClock.getZone();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return currentClock.withZone(zone);
        }

        @Override
        public java.time.Instant instant() {
            return currentClock.instant();
        }
    }

    private static void setClock(LocalDateTime now) {
        currentClock = Clock.fixed(now.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
    }

    private User operator;
    private User otherOperator;
    private User creator;
    private LocalDateTime nineAm;

    @BeforeEach
    void setUp() {
        operator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        otherOperator = userRepository.save(new User("op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        creator = userRepository.save(new User("usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        nineAm = LocalDateTime.now()
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .withHour(9).withMinute(0).withSecond(0).withNano(0);
        setClock(nineAm.minusMinutes(1));
    }

    private SupportTask planned(User assignee, LocalDateTime start, int durationMinutes) {
        SupportTask task = new SupportTask("Заявка", TaskType.PLANNED, start, durationMinutes);
        task.setDepartment("IT");
        task.setPriority(2);
        task.setCreatedBy(creator);
        scheduleService.addPlannedTask(task, assignee.getId());
        return task;
    }

    @Test
    void completingEarlyShiftsFollowingTaskEarlier() {
        SupportTask first = planned(operator, nineAm, 15); // план: 09:00-09:15
        SupportTask second = planned(operator, nineAm.plusMinutes(30), 15); // план: 09:30-09:45

        setClock(nineAm.plusMinutes(10)); // завершил за 10 мин, а не за 15 — на 5 мин раньше
        scheduleService.completeTask(first.getId(), operator.getId());

        assertEquals(nineAm.plusMinutes(25), scheduleService.getTask(second.getId()).getStartTime());
    }

    @Test
    void completingLateShiftsFollowingTaskLater() {
        SupportTask first = planned(operator, nineAm, 15); // план: 09:00-09:15
        SupportTask second = planned(operator, nineAm.plusMinutes(30), 15); // план: 09:30-09:45

        setClock(nineAm.plusMinutes(25)); // закончил на 10 мин позже плана
        scheduleService.completeTask(first.getId(), operator.getId());

        assertEquals(nineAm.plusMinutes(40), scheduleService.getTask(second.getId()).getStartTime());
    }

    @Test
    void completingExactlyOnTimeDoesNotShiftFollowingTasks() {
        SupportTask first = planned(operator, nineAm, 15); // план: 09:00-09:15
        SupportTask second = planned(operator, nineAm.plusMinutes(30), 15);

        setClock(nineAm.plusMinutes(15)); // ровно по плану
        scheduleService.completeTask(first.getId(), operator.getId());

        assertEquals(nineAm.plusMinutes(30), scheduleService.getTask(second.getId()).getStartTime());
    }

    @Test
    void lateCompletionPastWorkingWindowRollsToNextWorkingDay() {
        SupportTask first = planned(operator, nineAm, 15); // план: 09:00-09:15
        SupportTask second = planned(operator, nineAm.plusMinutes(30), 15); // план: 09:30-09:45

        setClock(nineAm.withHour(15).withMinute(50)); // закончил почти в конце рабочего дня
        scheduleService.completeTask(first.getId(), operator.getId());

        LocalDateTime nextWorkingDayStart = nineAm.plusDays(1).withHour(8).withMinute(0);
        assertEquals(nextWorkingDayStart, scheduleService.getTask(second.getId()).getStartTime());
    }

    @Test
    void otherOperatorsTasksAreNotAffected() {
        SupportTask first = planned(operator, nineAm, 15);
        SupportTask otherTask = planned(otherOperator, nineAm.plusMinutes(30), 15);

        setClock(nineAm.plusMinutes(10));
        scheduleService.completeTask(first.getId(), operator.getId());

        assertEquals(nineAm.plusMinutes(30), scheduleService.getTask(otherTask.getId()).getStartTime());
    }
}
