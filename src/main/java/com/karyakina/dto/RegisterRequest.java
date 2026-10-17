package com.karyakina.dto;

import com.karyakina.domain.User;

public class RegisterRequest {

    private String username;
    private String password;
    private String confirmPassword;

    /** Самостоятельно можно зарегистрироваться только пользователем или оператором — админа заводит сидер. */
    private User.Role role = User.Role.USER;

    public User.Role getRole() {
        return role;
    }

    public void setRole(User.Role role) {
        this.role = role;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getConfirmPassword() {
        return confirmPassword;
    }

    public void setConfirmPassword(String confirmPassword) {
        this.confirmPassword = confirmPassword;
    }
}
