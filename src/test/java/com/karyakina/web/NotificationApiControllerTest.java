package com.karyakina.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.karyakina.domain.NotificationType;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.JwtService;
import com.karyakina.service.NotificationService;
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

/** День 57: уведомления через REST (/api/notifications) — зеркалит NotificationController. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NotificationApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private NotificationService notificationService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private User me;
    private User stranger;
    private String token;

    @BeforeEach
    void setUp() {
        me = userRepository.save(new User("api_notif_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
        token = jwtService.generateToken(me.getUsername());
        stranger = userRepository.save(new User("api_notif_stranger_" + UUID.randomUUID(),
                passwordEncoder.encode("irrelevant"), User.Role.USER));
    }

    @Test
    void getAllReturnsOnlyMyNotifications() throws Exception {
        notificationService.notify(me, NotificationType.TASK_CLAIMED, "Моё уведомление", null);
        notificationService.notify(stranger, NotificationType.TASK_CLAIMED, "Чужое уведомление", null);

        String body = mockMvc.perform(get("/api/notifications").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> list = objectMapper.readValue(body, List.class);

        assertTrue(list.stream().anyMatch(n -> "Моё уведомление".equals(n.get("message"))));
        assertFalse(list.stream().anyMatch(n -> "Чужое уведомление".equals(n.get("message"))));
    }

    @Test
    void unreadCountReflectsActualCount() throws Exception {
        notificationService.notify(me, NotificationType.TASK_CLAIMED, "Первое", null);
        notificationService.notify(me, NotificationType.TASK_CLAIMED, "Второе", null);

        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));
    }

    @Test
    void markReadUpdatesUnreadCount() throws Exception {
        notificationService.notify(me, NotificationType.TASK_CLAIMED, "Прочитать меня", null);
        String listBody = mockMvc.perform(get("/api/notifications").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> list = objectMapper.readValue(listBody, List.class);
        Object id = list.stream().filter(n -> "Прочитать меня".equals(n.get("message"))).findFirst().orElseThrow().get("id");

        mockMvc.perform(post("/api/notifications/" + id + "/read").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void markReadRejectsSomeoneElsesNotification() throws Exception {
        notificationService.notify(stranger, NotificationType.TASK_CLAIMED, "Не моё", null);
        String strangerToken = jwtService.generateToken(stranger.getUsername());
        String listBody = mockMvc.perform(get("/api/notifications").header("Authorization", "Bearer " + strangerToken))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> list = objectMapper.readValue(listBody, List.class);
        Object id = list.stream().filter(n -> "Не моё".equals(n.get("message"))).findFirst().orElseThrow().get("id");

        mockMvc.perform(post("/api/notifications/" + id + "/read").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void readAllMarksEverythingRead() throws Exception {
        notificationService.notify(me, NotificationType.TASK_CLAIMED, "Раз", null);
        notificationService.notify(me, NotificationType.TASK_ASSIGNED, "Два", null);

        mockMvc.perform(post("/api/notifications/read-all").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications/unread-count").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void rejectsRequestWithoutToken() throws Exception {
        mockMvc.perform(get("/api/notifications"))
                .andExpect(status().isUnauthorized());
    }
}
