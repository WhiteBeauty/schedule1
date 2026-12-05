package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class UserAdminServiceTest {

    @Autowired
    private UserAdminService userAdminService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private SupportTaskRepository taskRepository;

    @Autowired
    private SettingsService settingsService;

    @Autowired
    private ScheduleService scheduleService;

    private Long testAdminId() {
        return userRepository.findByRole(User.Role.ADMIN).stream().findFirst()
                .orElseGet(() -> userRepository.save(new User("actor_" + UUID.randomUUID(), "unused", User.Role.ADMIN))).getId();
    }

    @Test
    void changesRoleOfAnOrdinaryUser() {
        User user = userRepository.save(new User("user_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));

        userAdminService.changeRole(user.getId(), User.Role.OPERATOR, testAdminId());

        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertEquals(User.Role.OPERATOR, reloaded.getRole());
    }

    @Test
    void allowsDemotingAnAdminWhenAnotherAdminRemains() {
        User firstAdmin = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        User secondAdmin = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));

        userAdminService.changeRole(secondAdmin.getId(), User.Role.OPERATOR, testAdminId());

        assertEquals(User.Role.OPERATOR, userRepository.findById(secondAdmin.getId()).orElseThrow().getRole());
        assertEquals(User.Role.ADMIN, userRepository.findById(firstAdmin.getId()).orElseThrow().getRole());
    }

    @Test
    void rejectsDemotingTheLastRemainingAdmin() {
        userRepository.findByRole(User.Role.ADMIN).forEach(admin -> {
            admin.setRole(User.Role.OPERATOR);
            userRepository.save(admin);
        });
        User onlyAdmin = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));

        assertThrows(IllegalArgumentException.class,
                () -> userAdminService.changeRole(onlyAdmin.getId(), User.Role.USER, onlyAdmin.getId()));
    }

    @Test
    void updateUserChangesUsernameRoleAndLeavesPasswordUnchangedWhenBlank() {
        User user = userRepository.save(new User("before_" + UUID.randomUUID(),
                passwordEncoder.encode("original"), User.Role.USER));
        String originalHash = user.getPassword();

        userAdminService.updateUser(user.getId(), "after_" + UUID.randomUUID(), "", User.Role.OPERATOR, testAdminId());

        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertTrue(reloaded.getUsername().startsWith("after_"));
        assertEquals(User.Role.OPERATOR, reloaded.getRole());
        assertEquals(originalHash, reloaded.getPassword());
    }

    @Test
    void updateUserEncodesNewPasswordWhenProvided() {
        User user = userRepository.save(new User("pwtest_" + UUID.randomUUID(),
                passwordEncoder.encode("original"), User.Role.USER));
        String originalHash = user.getPassword();

        userAdminService.updateUser(user.getId(), user.getUsername(), "brandnewpass", User.Role.USER, testAdminId());

        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertNotEquals(originalHash, reloaded.getPassword());
        assertTrue(passwordEncoder.matches("brandnewpass", reloaded.getPassword()));
    }

    @Test
    void updateUserRejectsUsernameAlreadyTaken() {
        User existing = userRepository.save(new User("taken_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        User other = userRepository.save(new User("other_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));

        assertThrows(IllegalArgumentException.class,
                () -> userAdminService.updateUser(other.getId(), existing.getUsername(), "", User.Role.USER, testAdminId()));
    }

    @Test
    void updateUserRejectsDemotingLastAdmin() {
        userRepository.findByRole(User.Role.ADMIN).forEach(admin -> {
            admin.setRole(User.Role.OPERATOR);
            userRepository.save(admin);
        });
        User onlyAdmin = userRepository.save(new User("onlyadmin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));

        assertThrows(IllegalArgumentException.class,
                () -> userAdminService.updateUser(onlyAdmin.getId(), onlyAdmin.getUsername(), "", User.Role.USER, onlyAdmin.getId()));
    }

    @Test
    void deleteUserRemovesUntouchedUser() {
        User user = userRepository.save(new User("deleteme_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        User admin = userRepository.save(new User("deleter_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));

        userAdminService.deleteUser(user.getId(), admin.getId());

        assertTrue(userRepository.findById(user.getId()).isEmpty());
    }

    @Test
    void deleteUserRejectsSelfDelete() {
        User admin = userRepository.save(new User("self_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));

        assertThrows(IllegalArgumentException.class,
                () -> userAdminService.deleteUser(admin.getId(), admin.getId()));
    }

    @Test
    void deleteUserRejectsLastAdmin() {
        userRepository.findByRole(User.Role.ADMIN).forEach(admin -> {
            admin.setRole(User.Role.OPERATOR);
            userRepository.save(admin);
        });
        User onlyAdmin = userRepository.save(new User("lastadmin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        User actingOperator = userRepository.save(new User("acting_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        assertThrows(IllegalArgumentException.class,
                () -> userAdminService.deleteUser(onlyAdmin.getId(), actingOperator.getId()));
    }

    @Test
    void deleteUserRejectsUserWithTaskHistory() {
        User user = userRepository.save(new User("hashistory_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        User admin = userRepository.save(new User("deleter2_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        SupportTask task = new SupportTask("Заявка", TaskType.PLANNED, LocalDateTime.now().plusDays(1), 15);
        task.setCreatedBy(user);
        taskRepository.save(task);

        assertThrows(IllegalArgumentException.class,
                () -> userAdminService.deleteUser(user.getId(), admin.getId()));
        assertTrue(userRepository.findById(user.getId()).isPresent());
    }

    /**
     * День 55: индивидуальный лимит заявок на оператора — авторассчёт по
     * выработке (её прямая просьба), но ручная правка админа держится, пока
     * он сам её не снимет.
     */
    @Test
    void setDailyTaskLimitMarksOperatorAsManuallySet() {
        User operator = userRepository.save(new User("limit_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        userAdminService.setDailyTaskLimit(operator.getId(), 7);

        User reloaded = userRepository.findById(operator.getId()).orElseThrow();
        assertEquals(7, reloaded.getDailyTaskLimit());
        assertTrue(reloaded.isLimitManuallySet());
    }

    @Test
    void setDailyTaskLimitRejectsNonOperator() {
        User user = userRepository.save(new User("notop_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));

        assertThrows(IllegalArgumentException.class, () -> userAdminService.setDailyTaskLimit(user.getId(), 5));
    }

    @Test
    void resetLimitToAutomaticClearsManualFlag() {
        User operator = userRepository.save(new User("reset_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        userAdminService.setDailyTaskLimit(operator.getId(), 3);

        userAdminService.resetLimitToAutomatic(operator.getId());

        User reloaded = userRepository.findById(operator.getId()).orElseThrow();
        assertNull(reloaded.getDailyTaskLimit());
        assertFalse(reloaded.isLimitManuallySet());
    }

    @Test
    void recalculateSetsLimitFromAverageCompletedPerDayInWindow() {
        settingsService.setOperatorLimitLookbackDays(4);
        User operator = userRepository.save(new User("avg_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        // 8 завершённых за последние 4 дня (окно) => среднее 2/день.
        for (int i = 0; i < 8; i++) {
            saveCompletedTask(operator, LocalDateTime.now().minusHours(i * 10L));
        }

        // Не проверяю точное количество обновлённых — в БД уже есть сидовый
        // "operator" (UserSeeder, день 22), пересчёт заденет и его.
        int updated = userAdminService.recalculateOperatorLimits();

        assertTrue(updated >= 1);
        User reloaded = userRepository.findById(operator.getId()).orElseThrow();
        assertEquals(2, reloaded.getDailyTaskLimit());
        assertFalse(reloaded.isLimitManuallySet());
    }

    @Test
    void recalculateSkipsOperatorsWithManualOverride() {
        settingsService.setOperatorLimitLookbackDays(4);
        User operator = userRepository.save(new User("manual_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        userAdminService.setDailyTaskLimit(operator.getId(), 9);
        for (int i = 0; i < 8; i++) {
            saveCompletedTask(operator, LocalDateTime.now().minusHours(i * 10L));
        }

        userAdminService.recalculateOperatorLimits();

        User reloaded = userRepository.findById(operator.getId()).orElseThrow();
        assertEquals(9, reloaded.getDailyTaskLimit());
        assertTrue(reloaded.isLimitManuallySet());
    }

    @Test
    void recalculateFallsBackToGlobalDefaultWhenNoCompletedTasksInWindow() {
        settingsService.setOperatorLimitLookbackDays(4);
        User operator = userRepository.save(new User("nohistory_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        userAdminService.recalculateOperatorLimits();

        User reloaded = userRepository.findById(operator.getId()).orElseThrow();
        assertNull(reloaded.getDailyTaskLimit());
        assertEquals(settingsService.getOperatorDailyTaskLimit(), scheduleService.effectiveDailyLimit(reloaded));
    }

    private void saveCompletedTask(User operator, LocalDateTime completedAt) {
        SupportTask task = new SupportTask("Выполненная", TaskType.PLANNED, completedAt.minusMinutes(30), 15);
        task.setOperator(operator);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(completedAt);
        taskRepository.save(task);
    }
}
