package com.karyakina.service;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {
    private static final int MIN_PASSWORD_LENGTH = 6;

    private final UserRepository repository;
    private final PasswordEncoder passwordEncoder;

    public RegistrationService(UserRepository repository, PasswordEncoder passwordEncoder) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public void register(String username, String password, String confirmPassword, User.Role role) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Логин не может быть пустым");
        }
        if (repository.findByUsername(username).isPresent()) {
            throw new IllegalArgumentException("Такой логин уже занят");
        }
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                "Пароль должен быть не короче " + MIN_PASSWORD_LENGTH + " символов");
        }
        if (!password.equals(confirmPassword)) {
            throw new IllegalArgumentException("Пароли не совпадают");
        }
        if (role == User.Role.ADMIN) {
            throw new IllegalArgumentException("Регистрация с ролью администратора недоступна");
        }

        User.Role effectiveRole = role != null ? role : User.Role.USER;
        var user = new User(username, passwordEncoder.encode(password), effectiveRole);
        if (effectiveRole == User.Role.OPERATOR)
            user.setMaxPriority(5);
        repository.save(user);
    }
}
