package com.karyakina.web;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Проверяет REST API (/api/tasks) через настоящий HTTP-слой: JWT-фильтр,
 * SecurityConfig и контроллер вместе — а не только сервис напрямую.
 * Токен берём из JwtService, минуя /api/auth/login — пароль фильтру не нужен,
 * он только проверяет подпись токена и что пользователь существует.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SupportTaskControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String token;
    private String adminToken;
    private String operatorToken;
    private Long operatorId;

    @BeforeEach
    void setUp() {
        String username = "api_test_" + UUID.randomUUID();
        userRepository.save(new User(username, passwordEncoder.encode("irrelevant"), User.Role.USER));
        token = jwtService.generateToken(username);

        String adminUsername = "api_admin_" + UUID.randomUUID();
        userRepository.save(new User(adminUsername, passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        adminToken = jwtService.generateToken(adminUsername);

        String operatorUsername = "api_operator_" + UUID.randomUUID();
        User operator = userRepository.save(new User(operatorUsername, passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        operatorId = operator.getId();
        operatorToken = jwtService.generateToken(operatorUsername);
    }

    @Test
    void rejectsRequestWithoutToken() throws Exception {
        mockMvc.perform(get("/api/tasks"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void addsPlannedTaskAndListsIt() throws Exception {
        List<Map<String, Object>> tasks = addPlannedTask("Обновление ПО", "2030-01-15T09:00:00");

        assertTrue(tasks.stream().anyMatch(task -> "Обновление ПО".equals(task.get("title"))));
    }

    @Test
    void addingTaskWithBlankTitleIsRejected() throws Exception {
        mockMvc.perform(post("/api/tasks/planned")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("""
                                {"title":"","durationMinutes":15,"startTime":"2026-11-02T09:00:00"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void deletesTask() throws Exception {
        List<Map<String, Object>> tasks = addPlannedTask("Удалить меня", "2030-01-16T09:00:00");
        Object createdId = tasks.stream()
                .filter(task -> "Удалить меня".equals(task.get("title")))
                .findFirst().orElseThrow().get("id");

        // Удаляем от имени админа — он может управлять любой заявкой в любом статусе
        // (см. canEditOrDelete), в отличие от создателя после того, как админ её одобрит.
        // POST, не DELETE (день 53) — и это soft-delete, не настоящее удаление строки.
        String responseBody = mockMvc.perform(post("/api/tasks/" + createdId + "/delete")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<Map<String, Object>> remaining = objectMapper.readValue(responseBody, List.class);
        assertFalse(remaining.stream().anyMatch(task -> createdId.equals(((Map<?, ?>) task).get("id"))));
    }

    @Test
    void historyTracksLifecycleAndSurvivesDeletion() throws Exception {
        List<Map<String, Object>> tasks = addPlannedTask("С историей", "2030-01-17T09:00:00");
        Object createdId = tasks.stream()
                .filter(task -> "С историей".equals(task.get("title")))
                .findFirst().orElseThrow().get("id");

        mockMvc.perform(post("/api/tasks/" + createdId + "/delete")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        String historyBody = mockMvc.perform(get("/api/tasks/" + createdId + "/history")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<Map<String, Object>> history = objectMapper.readValue(historyBody, List.class);
        assertTrue(history.stream().anyMatch(h -> "DELETED".equals(h.get("action"))));
        assertTrue(history.stream().anyMatch(h -> "CREATED".equals(h.get("action"))));
    }

    @Test
    void operatorCannotCreateTaskViaApi() throws Exception {
        mockMvc.perform(post("/api/tasks/planned")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType("application/json")
                        .content("{\"title\":\"Должно отклониться\",\"durationMinutes\":15,"
                                + "\"startTime\":\"2026-11-02T09:00:00\",\"department\":\"IT\",\"priority\":2,"
                                + "\"addressedToId\":" + operatorId + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void deletingUnknownTaskReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/tasks/999999/delete")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> addPlannedTask(String title, String startTime) throws Exception {
        String responseBody = mockMvc.perform(post("/api/tasks/planned")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("{\"title\":\"" + title + "\",\"durationMinutes\":15,\"startTime\":\"" + startTime
                                + "\",\"department\":\"IT\",\"priority\":2,\"addressedToId\":" + operatorId + "}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        return objectMapper.readValue(responseBody, List.class);
    }
}
