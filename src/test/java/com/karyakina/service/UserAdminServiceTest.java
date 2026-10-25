package com.karyakina.service;

import com.karyakina.domain.SupportTask;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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

    @Test
    void changesRoleOfAnOrdinaryUser() {
        User user = userRepository.save(new User("user_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));

        userAdminService.changeRole(user.getId(), User.Role.OPERATOR);

        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertEquals(User.Role.OPERATOR, reloaded.getRole());
    }

    @Test
    void allowsDemotingAnAdminWhenAnotherAdminRemains() {
        User firstAdmin = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        User secondAdmin = userRepository.save(new User("admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));

        userAdminService.changeRole(secondAdmin.getId(), User.Role.OPERATOR);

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
                () -> userAdminService.changeRole(onlyAdmin.getId(), User.Role.USER));
    }

    @Test
    void updateUserChangesUsernameRoleAndLeavesPasswordUnchangedWhenBlank() {
        User user = userRepository.save(new User("before_" + UUID.randomUUID(),
                passwordEncoder.encode("original"), User.Role.USER));
        String originalHash = user.getPassword();

        userAdminService.updateUser(user.getId(), "after_" + UUID.randomUUID(), "", User.Role.OPERATOR);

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

        userAdminService.updateUser(user.getId(), user.getUsername(), "brandnewpass", User.Role.USER);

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
                () -> userAdminService.updateUser(other.getId(), existing.getUsername(), "", User.Role.USER));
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
                () -> userAdminService.updateUser(onlyAdmin.getId(), onlyAdmin.getUsername(), "", User.Role.USER));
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
}
