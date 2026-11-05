package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * День 57: дашборд/статистика через REST (/api/dashboard) — зеркалит
 * DashboardController, та же разбивка по ролям.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DashboardApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private String operatorToken;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        User operator = userRepository.save(new User("api_dash_op_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        operatorToken = jwtService.generateToken(operator.getUsername());

        User user = userRepository.save(new User("api_dash_usr_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        userToken = jwtService.generateToken(user.getUsername());

        User admin = userRepository.save(new User("api_dash_admin_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        adminToken = jwtService.generateToken(admin.getUsername());
    }

    @Test
    void operatorSeesOnlyOwnStat() throws Exception {
        mockMvc.perform(get("/api/dashboard").header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stages.length()").value(3))
                .andExpect(jsonPath("$.myOperatorStat").exists())
                .andExpect(jsonPath("$.myUserStat").doesNotExist())
                .andExpect(jsonPath("$.operatorStats").doesNotExist())
                .andExpect(jsonPath("$.userStats").doesNotExist());
    }

    @Test
    void userSeesOnlyOwnStat() throws Exception {
        mockMvc.perform(get("/api/dashboard").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.myUserStat").exists())
                .andExpect(jsonPath("$.myOperatorStat").doesNotExist())
                .andExpect(jsonPath("$.operatorStats").doesNotExist())
                .andExpect(jsonPath("$.userStats").doesNotExist());
    }

    @Test
    void adminSeesSummaryTablesNotPersonalStat() throws Exception {
        mockMvc.perform(get("/api/dashboard").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operatorStats").isArray())
                .andExpect(jsonPath("$.userStats").isArray())
                .andExpect(jsonPath("$.myOperatorStat").doesNotExist())
                .andExpect(jsonPath("$.myUserStat").doesNotExist());
    }

    @Test
    void rejectsRequestWithoutToken() throws Exception {
        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isUnauthorized());
    }
}
