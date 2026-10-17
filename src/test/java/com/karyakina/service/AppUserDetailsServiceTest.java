package com.karyakina.service;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class AppUserDetailsServiceTest {

    @Autowired
    private AppUserDetailsService detailsService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void grantsAuthorityMatchingUserRole() {
        String username = "user_" + UUID.randomUUID();
        userRepository.save(new User(username, passwordEncoder.encode("irrelevant"), User.Role.USER));

        UserDetails details = detailsService.loadUserByUsername(username);

        assertTrue(details.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_USER")));
    }

    @Test
    void grantsAuthorityMatchingOperatorRole() {
        String username = "operator_" + UUID.randomUUID();
        userRepository.save(new User(username, passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));

        UserDetails details = detailsService.loadUserByUsername(username);

        assertTrue(details.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_OPERATOR")));
    }

    @Test
    void grantsAuthorityMatchingAdminRole() {
        String username = "admin_" + UUID.randomUUID();
        userRepository.save(new User(username, passwordEncoder.encode("irrelevant"), User.Role.ADMIN));

        UserDetails details = detailsService.loadUserByUsername(username);

        assertTrue(details.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
    }
}
