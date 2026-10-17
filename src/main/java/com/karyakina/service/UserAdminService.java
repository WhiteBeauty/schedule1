package com.karyakina.service;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class UserAdminService {

    private final UserRepository repository;

    public UserAdminService(UserRepository repository) {
        this.repository = repository;
    }

    public List<User> getAllUsers() {
        return repository.findAll();
    }

    @Transactional
    public void changeRole(Long userId, User.Role newRole) {
        User user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (user.getRole() == User.Role.ADMIN && newRole != User.Role.ADMIN
                && repository.findByRole(User.Role.ADMIN).size() <= 1) {
            throw new IllegalArgumentException("Нельзя снять роль администратора с последнего администратора");
        }

        user.setRole(newRole);
        repository.save(user);
    }
}
