package com.karyakina.service;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Transactional
class UserAdminServiceTest {

    @Autowired
    private UserAdminService userAdminService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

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
}
