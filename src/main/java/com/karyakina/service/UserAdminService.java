package com.karyakina.service;

import com.karyakina.domain.User;
import com.karyakina.repository.NotificationRepository;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class UserAdminService {

    private static final int MIN_PASSWORD_LENGTH = 6;

    private final UserRepository repository;
    private final SupportTaskRepository taskRepository;
    private final RecurringTaskDefinitionRepository recurringRepository;
    private final NotificationRepository notificationRepository;
    private final PasswordEncoder passwordEncoder;

    public UserAdminService(UserRepository repository, SupportTaskRepository taskRepository,
                             RecurringTaskDefinitionRepository recurringRepository,
                             NotificationRepository notificationRepository, PasswordEncoder passwordEncoder) {
        this.repository = repository;
        this.taskRepository = taskRepository;
        this.recurringRepository = recurringRepository;
        this.notificationRepository = notificationRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public List<User> getAllUsers() {
        return repository.findAll();
    }

    @Transactional
    public void changeRole(Long userId, User.Role newRole) {
        User user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        requireNotDemotingLastAdmin(user, newRole);

        user.setRole(newRole);
        repository.save(user);
    }

    /**
     * Полное редактирование — логин, роль и (опционально) пароль за один раз.
     * Пустой {@code newPassword} означает "оставить как есть" — так форма не
     * заставляет админа каждый раз вводить новый пароль, если он просто чинит
     * опечатку в логине.
     */
    @Transactional
    public void updateUser(Long userId, String newUsername, String newPassword, User.Role newRole) {
        User user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (newUsername == null || newUsername.isBlank()) {
            throw new IllegalArgumentException("Логин не может быть пустым");
        }
        if (!newUsername.equals(user.getUsername()) && repository.findByUsername(newUsername).isPresent()) {
            throw new IllegalArgumentException("Такой логин уже занят");
        }
        requireNotDemotingLastAdmin(user, newRole);

        user.setUsername(newUsername);
        user.setRole(newRole);
        if (newPassword != null && !newPassword.isBlank()) {
            if (newPassword.length() < MIN_PASSWORD_LENGTH) {
                throw new IllegalArgumentException("Пароль должен быть не короче " + MIN_PASSWORD_LENGTH + " символов");
            }
            user.setPassword(passwordEncoder.encode(newPassword));
        }
        repository.save(user);
    }

    /**
     * Удалить можно только "пустого" пользователя — без единой заявки/уведомления/цикла
     * в истории (иначе пришлось бы либо рвать внешние ключи, либо стирать историю
     * вместе с ним — оба варианта хуже явного отказа). Для "живых" аккаунтов —
     * смена роли, не удаление.
     */
    @Transactional
    public void deleteUser(Long userId, Long currentAdminId) {
        User user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (user.getId().equals(currentAdminId)) {
            throw new IllegalArgumentException("Нельзя удалить самого себя");
        }
        if (user.getRole() == User.Role.ADMIN && repository.findByRole(User.Role.ADMIN).size() <= 1) {
            throw new IllegalArgumentException("Нельзя удалить последнего администратора");
        }
        if (taskRepository.existsByAnyUserRole(userId)
                || recurringRepository.existsByAddressedToIdOrCreatedById(userId, userId)
                || notificationRepository.existsByRecipientId(userId)) {
            throw new IllegalArgumentException(
                    "Нельзя удалить — за пользователем числятся заявки или уведомления. Смените роль вместо удаления.");
        }

        repository.deleteById(userId);
    }

    private void requireNotDemotingLastAdmin(User user, User.Role newRole) {
        if (user.getRole() == User.Role.ADMIN && newRole != User.Role.ADMIN
                && repository.findByRole(User.Role.ADMIN).size() <= 1) {
            throw new IllegalArgumentException("Нельзя снять роль администратора с последнего администратора");
        }
    }
}
