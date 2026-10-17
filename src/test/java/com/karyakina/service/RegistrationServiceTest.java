package com.karyakina.service;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class RegistrationServiceTest {

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private UserRepository userRepository;

    @Test
    void registersNewUserWithHashedPassword() {
        String username = "user_" + UUID.randomUUID();

        registrationService.register(username, "secret1", "secret1", User.Role.USER);

        User saved = userRepository.findByUsername(username).orElseThrow();
        assertTrue(saved.getPassword().startsWith("$2")); // BCrypt-хеш, не сам пароль
    }

    @Test
    void rejectsDuplicateUsername() {
        String username = "user_" + UUID.randomUUID();
        registrationService.register(username, "secret1", "secret1", User.Role.USER);

        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register(username, "secret2", "secret2", User.Role.USER));
    }

    @Test
    void rejectsTooShortPassword() {
        String username = "user_" + UUID.randomUUID();

        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register(username, "abc", "abc", User.Role.USER));
    }

    @Test
    void rejectsMismatchedPasswords() {
        String username = "user_" + UUID.randomUUID();

        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register(username, "secret1", "secret2", User.Role.USER));
    }

    @Test
    void rejectsBlankUsername() {
        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register("   ", "secret1", "secret1", User.Role.USER));
    }

    @Test
    void storesChosenRole() {
        String username = "user_" + UUID.randomUUID();

        registrationService.register(username, "secret1", "secret1", User.Role.OPERATOR);

        User saved = userRepository.findByUsername(username).orElseThrow();
        assertEquals(User.Role.OPERATOR, saved.getRole());
    }

    @Test
    void defaultsToUserRoleWhenRoleNotProvided() {
        String username = "user_" + UUID.randomUUID();

        registrationService.register(username, "secret1", "secret1", null);

        User saved = userRepository.findByUsername(username).orElseThrow();
        assertEquals(User.Role.USER, saved.getRole());
    }

    @Test
    void rejectsSelfRegistrationAsAdmin() {
        String username = "user_" + UUID.randomUUID();

        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register(username, "secret1", "secret1", User.Role.ADMIN));
    }
}
