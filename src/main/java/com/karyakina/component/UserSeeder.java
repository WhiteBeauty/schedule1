package com.karyakina.component;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@org.springframework.core.annotation.Order(10)
public class UserSeeder implements CommandLineRunner {

    private final UserRepository repository;
    private final PasswordEncoder passwordEncoder;

    public UserSeeder(UserRepository repository, PasswordEncoder passwordEncoder) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        if (repository.count() > 0) {
            return;
        }

        repository.save(new User("admin", passwordEncoder.encode("admin123"), User.Role.ADMIN));
        repository.save(new User("operator", passwordEncoder.encode("operator123"), User.Role.OPERATOR));
        repository.save(new User("user", passwordEncoder.encode("user123"), User.Role.USER));
    }
}
