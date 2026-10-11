package com.karyakina.service;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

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

        registrationService.register(username, "secret1", "secret1");

        User saved = userRepository.findByUsername(username).orElseThrow();
        assertTrue(saved.getPassword().startsWith("$2")); // BCrypt-хеш, не сам пароль
    }

    @Test
    void rejectsDuplicateUsername() {
        String username = "user_" + UUID.randomUUID();
        registrationService.register(username, "secret1", "secret1");

        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register(username, "secret2", "secret2"));
    }

    @Test
    void rejectsTooShortPassword() {
        String username = "user_" + UUID.randomUUID();

        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register(username, "abc", "abc"));
    }

    @Test
    void rejectsMismatchedPasswords() {
        String username = "user_" + UUID.randomUUID();

        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register(username, "secret1", "secret2"));
    }

    @Test
    void rejectsBlankUsername() {
        assertThrows(IllegalArgumentException.class,
                () -> registrationService.register("   ", "secret1", "secret1"));
    }
}
