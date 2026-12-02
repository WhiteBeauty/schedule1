package com.karyakina.web;

import com.karyakina.domain.SlaClock;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.JwtService;
import com.karyakina.service.ScheduleService;
import com.karyakina.service.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class HistoricalTaskControllerTest {
    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private JwtService jwt;
    @Autowired private ScheduleService schedule;
    @Autowired private SettingsService settings;

    private User admin;
    private User operator;
    private String start;
    private String finish;

    @BeforeEach
    void setUp() {
        admin = users.save(new User("history_admin_" + UUID.randomUUID(), "unused", User.Role.ADMIN));
        operator = users.save(new User("history_operator_" + UUID.randomUUID(), "unused", User.Role.OPERATOR));
        LocalDateTime beginning = LocalDateTime.now().minusDays(2).withHour(9).withMinute(0);
        start = beginning.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
        finish = beginning.plusHours(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
    }

    @Test
    void apiUsesHistoricalCompletionAndRejectsMissingFacts() throws Exception {
        String token = jwt.generateToken(admin.getUsername());
        mvc.perform(post("/api/tasks/urgent").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content(payload("API история", finish)))
                .andExpect(status().isOk());
        var task = schedule.getTasks().stream().filter(row -> row.getTitle().equals("API история")).findFirst().orElseThrow();
        assertEquals(TaskStatus.DONE, task.getStatus());
        assertEquals(operator.getId(), task.getOperator().getId());
        assertEquals(LocalDateTime.parse(finish), task.getCompletedAt());

        mvc.perform(post("/api/tasks/planned").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content(payload("Без завершения", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("фактическое завершение")));
    }

    @Test
    void formShowsHistoricalFieldsAndCreatesCompletedWork() throws Exception {
        MockHttpSession session = session(admin);
        CsrfToken csrf = csrf(session, "/my-tasks");
        mvc.perform(get("/my-tasks").session(session))
                .andExpect(content().string(containsString("Фактическое завершение")));
        mvc.perform(post("/my-tasks/planned").session(session)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("title", "История через форму").param("department", "123")
                        .param("durationMinutes", "30").param("startTime", start)
                        .param("completedAt", finish).param("addressedToId", operator.getId().toString())
                        .param("backdateComment", "Работа из журнала"))
                .andExpect(redirectedUrl("/my-tasks"))
                .andExpect(flash().attribute("importMessage", "Выполненная работа сохранена"));
        var task = schedule.getTasks().stream().filter(row -> row.getTitle().equals("История через форму")).findFirst().orElseThrow();
        assertEquals(TaskStatus.DONE, task.getStatus());
        mvc.perform(get("/schedule/" + task.getId() + "/edit").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Внесена задним числом как выполненная работа")));
    }

    @Test
    void legacyGraceValueAndCraftedParameterCannotRestoreTolerance() throws Exception {
        settings.setInt("stage.completion.deviation.target.hours", 1000);
        MockHttpSession session = session(admin);
        CsrfToken csrf = csrf(session, "/admin/settings");
        mvc.perform(post("/admin/settings/sla").session(session)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("slaClock", "OPERATOR_SHIFTS")
                        .param("stageCompletionDeviationTargetHours", "1000"))
                .andExpect(redirectedUrl("/admin/settings"));
        assertEquals(SlaClock.OPERATOR_SHIFTS, settings.slaSettings(null).clock());
        mvc.perform(get("/admin/settings").session(session))
                .andExpect(content().string(not(containsString("name=\"stageCompletionDeviationTargetHours\""))));
        mvc.perform(get("/performance").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Без допустимой просрочки")));
        mvc.perform(post("/admin/settings/sla").session(session).param("slaClock", "CALENDAR"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/settings").session(session(operator)))
                .andExpect(status().isForbidden());
    }

    private String payload(String title, String completedAt) {
        return """
                {"title":"%s","department":"123","durationMinutes":30,
                 "startTime":"%s","completedAt":%s,"addressedToId":%d,
                 "backdateComment":"Внесено по журналу","description":"Описание через API"}
                """.formatted(title, start, completedAt == null ? "null" : "\"" + completedAt + "\"", operator.getId());
    }

    private MockHttpSession session(User user) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(
                new UsernamePasswordAuthenticationToken(user.getUsername(), "",
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return session;
    }

    private CsrfToken csrf(MockHttpSession session, String path) throws Exception {
        return (CsrfToken) mvc.perform(get(path).session(session)).andExpect(status().isOk())
                .andReturn().getRequest().getAttribute("_csrf");
    }
}
