package com.karyakina.web;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.JwtService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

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
    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private JwtService jwtService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String token;
    private String adminToken;
    private String operatorToken;
    private Long operatorId;
    private LocalDateTime nextMonday;

    @BeforeEach
    void setUp() {
        nextMonday = LocalDateTime.now()
                         .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                         .withHour(9)
                         .withMinute(0)
                         .withSecond(0)
                         .withNano(0);
        String username = "api_test_" + UUID.randomUUID();
        userRepository.save(new User(username, passwordEncoder.encode("irrelevant"), User.Role.USER));
        token = jwtService.generateToken(username);

        String adminUsername = "api_admin_" + UUID.randomUUID();
        userRepository.save(new User(adminUsername, passwordEncoder.encode("irrelevant"), User.Role.ADMIN));
        adminToken = jwtService.generateToken(adminUsername);

        String operatorUsername = "api_operator_" + UUID.randomUUID();
        User operator = userRepository.save(
            new User(operatorUsername, passwordEncoder.encode("irrelevant"), User.Role.OPERATOR));
        operatorId = operator.getId();
        operatorToken = jwtService.generateToken(operatorUsername);
    }

    @Test
    void rejectsRequestWithoutToken() throws Exception {
        mockMvc.perform(get("/api/tasks")).andExpect(status().isUnauthorized());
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
                                {
            "title" : "", "durationMinutes" : 15, "startTime" : "2026-11-02T09:00:00"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void deletesTask() throws Exception {
        List<Map<String, Object>> tasks = addPlannedTask("Удалить меня", "2030-01-16T09:00:00");
        Object createdId = tasks.stream()
                               .filter(task -> "Удалить меня".equals(task.get("title")))
                               .findFirst()
                               .orElseThrow()
                               .get("id");

        // Удаляем от имени админа — он может управлять любой заявкой в любом статусе
        // (см. canEditOrDelete), в отличие от создателя после того, как админ её одобрит.
        // POST, не DELETE (день 53) — и это soft-delete, не настоящее удаление строки.
        String responseBody = mockMvc
                                  .perform(post("/api/tasks/" + createdId + "/delete")
                                               .header("Authorization", "Bearer " + adminToken))
                                  .andExpect(status().isOk())
                                  .andReturn()
                                  .getResponse()
                                  .getContentAsString(StandardCharsets.UTF_8);

        List<Map<String, Object>> remaining = objectMapper.readValue(responseBody, List.class);
        assertFalse(remaining.stream().anyMatch(task -> createdId.equals(((Map<?, ?>) task).get("id"))));
    }

    @Test
    void historyTracksLifecycleAndSurvivesDeletion() throws Exception {
        List<Map<String, Object>> tasks = addPlannedTask("С историей", "2030-01-17T09:00:00");
        Object createdId = tasks.stream()
                               .filter(task -> "С историей".equals(task.get("title")))
                               .findFirst()
                               .orElseThrow()
                               .get("id");

        mockMvc
            .perform(
                post("/api/tasks/" + createdId + "/delete").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk());

        String historyBody = mockMvc
                                 .perform(get("/api/tasks/" + createdId + "/history")
                                              .header("Authorization", "Bearer " + adminToken))
                                 .andExpect(status().isOk())
                                 .andReturn()
                                 .getResponse()
                                 .getContentAsString(StandardCharsets.UTF_8);

        List<Map<String, Object>> history = objectMapper.readValue(historyBody, List.class);
        assertTrue(history.stream().anyMatch(h -> "DELETED".equals(h.get("action"))));
        assertTrue(history.stream().anyMatch(h -> "CREATED".equals(h.get("action"))));
    }

    @Test
    void operatorCannotCreateTaskViaApi() throws Exception {
        mockMvc
            .perform(post("/api/tasks/planned")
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
        mockMvc.perform(post("/api/tasks/999999/delete").header("Authorization", "Bearer " + token))
            .andExpect(status().isBadRequest());
    }

    /**
     * День 54: эндпоинты рабочего цикла (взять/завершить/отменить/отказаться +
     * "мои задачи"/общий список) — чтобы не зависеть от очереди одобрения
     * (её у REST нет осознанно, админу API не нужен), фикстуры создаются
     * сразу от имени админа — его заявки минуют модерацию (день 36).
     */
    @Test
    void unassignedListShowsAddresslessUrgentTask() throws Exception {
        Map<String, Object> task = addAdminUrgentTask("ОбщийСписокTest", null);

        String body = mockMvc.perform(get("/api/tasks/unassigned").header("Authorization", "Bearer " + token))
                          .andExpect(status().isOk())
                          .andReturn()
                          .getResponse()
                          .getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> unassigned = objectMapper.readValue(body, List.class);

        assertTrue(unassigned.stream().anyMatch(t -> task.get("id").equals(t.get("id"))));
    }

    @Test
    void operatorCanClaimThenItLeavesUnassignedList() throws Exception {
        Map<String, Object> task = addAdminUrgentTask("ВзятьTest", null);
        Object id = task.get("id");

        String claimBody =
            mockMvc
                .perform(
                    post("/api/tasks/" + id + "/claim").header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> claimed = objectMapper.readValue(claimBody, Map.class);
        assertTrue("ASSIGNED".equals(claimed.get("status")));

        String unassignedBody =
            mockMvc.perform(get("/api/tasks/unassigned").header("Authorization", "Bearer " + token))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> unassigned = objectMapper.readValue(unassignedBody, List.class);
        assertFalse(unassigned.stream().anyMatch(t -> id.equals(t.get("id"))));
    }

    @Test
    void operatorCanCompleteAssignedTask() throws Exception {
        Map<String, Object> task = createAddressedPlannedTask("ЗавершитьTest", weekday(0), operatorId);

        String body = mockMvc
                          .perform(post("/api/tasks/" + task.get("id") + "/complete")
                                       .header("Authorization", "Bearer " + operatorToken))
                          .andExpect(status().isOk())
                          .andReturn()
                          .getResponse()
                          .getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> completed = objectMapper.readValue(body, Map.class);

        assertTrue("DONE".equals(completed.get("status")));
    }

    @Test
    void creatorCanCancelTheirOwnAssignedTask() throws Exception {
        // Создатель здесь — сам админ (его заявки минуют модерацию), поэтому
        // отменять может adminToken, как и любой другой создатель свою заявку.
        Map<String, Object> task = createAddressedPlannedTask("ОтменитьTest", weekday(1), operatorId);

        String body = mockMvc
                          .perform(post("/api/tasks/" + task.get("id") + "/cancel")
                                       .header("Authorization", "Bearer " + adminToken))
                          .andExpect(status().isOk())
                          .andReturn()
                          .getResponse()
                          .getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> cancelled = objectMapper.readValue(body, Map.class);

        assertTrue("CANCELLED".equals(cancelled.get("status")));
    }

    @Test
    void operatorCanDeclineWithReasonAndTaskReturnsToUnassignedList() throws Exception {
        Map<String, Object> task = createAddressedPlannedTask("ОтказатьсяTest", weekday(2), operatorId);
        Object id = task.get("id");

        String body = mockMvc
                          .perform(post("/api/tasks/" + id + "/decline")
                                       .header("Authorization", "Bearer " + operatorToken)
                                       .contentType("application/json")
                                       .content("{\"reason\":\"Не успею сегодня\"}"))
                          .andExpect(status().isOk())
                          .andReturn()
                          .getResponse()
                          .getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> declined = objectMapper.readValue(body, Map.class);
        assertTrue("UNASSIGNED".equals(declined.get("status")));

        String unassignedBody =
            mockMvc.perform(get("/api/tasks/unassigned").header("Authorization", "Bearer " + token))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> unassigned = objectMapper.readValue(unassignedBody, List.class);
        assertTrue(unassigned.stream().anyMatch(t -> id.equals(t.get("id"))));

        mockMvc.perform(get("/admin/approvals/declines").session(webSession(adminToken, "ROLE_ADMIN")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Не успею сегодня")))
            .andExpect(content().string(containsString(jwtService.extractUsername(operatorToken))))
            .andExpect(content().string(containsString("/schedule/" + id + "/edit?from=declines")));
        mockMvc.perform(get("/admin/approvals/declines").session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isForbidden());
    }

    @Test
    void performanceInputsAndSlaPagesRenderWithRoleChecks() throws Exception {
        mockMvc.perform(get("/admin/performance-inputs").session(webSession(adminToken, "ROLE_ADMIN")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Назначить заявку в работу")));
        mockMvc.perform(get("/admin/performance-inputs").session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/shifts").session(webSession(adminToken, "ROLE_ADMIN")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString(java.time.LocalDate.now().toString())))
            .andExpect(content().string(containsString("Отметка за день")));
        mockMvc.perform(get("/admin/shifts").session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isForbidden());
        mockMvc
            .perform(get("/my-tasks")
                         .param("tab", "due-soon")
                         .param("q", "Тест")
                         .session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Подгорает")))
            .andExpect(content().string(containsString("value=\"due-soon\"")));
        mockMvc.perform(get("/performance/" + operatorId).session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Качество закрытия")));
        mockMvc.perform(get("/schedule/calendar/week").session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isOk());
        mockMvc.perform(get("/schedule/calendar/month").session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isOk());
        mockMvc
            .perform(
                get("/schedule").param("dueSoon", "true").session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.not(containsString("dueSoon=true"))));
    }

    @Test
    void adminAssignsFreeTaskWithoutResponseDeadlineAndLegacySlaLinkUsesCalendar() throws Exception {
        String title = "Срочная для назначения";
        String body = mockMvc
                          .perform(post("/api/tasks/urgent")
                                       .header("Authorization", "Bearer " + token)
                                       .contentType("application/json")
                                       .content("{\"title\":\"" + title
                                           + "\",\"durationMinutes\":15,\"department\":\"IT\"}"))
                          .andExpect(status().isOk())
                          .andReturn()
                          .getResponse()
                          .getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> tasks = objectMapper.readValue(body, List.class);
        String taskId = tasks.stream()
                            .filter(task -> title.equals(task.get("title")))
                            .findFirst()
                            .orElseThrow()
                            .get("id")
                            .toString();

        MockHttpSession admin = webSession(adminToken, "ROLE_ADMIN");
        MockHttpSession operator = webSession(operatorToken, "ROLE_OPERATOR");
        String inputs = "/admin/performance-inputs";
        CsrfToken adminCsrf = csrfAt(inputs, admin);
        mockMvc.perform(get(inputs).session(admin))
            .andExpect(content().string(containsString("Назначить заявку в работу")));
        CsrfToken operatorCsrf = csrfAt("/schedule", operator);
        mockMvc
            .perform(post(inputs + "/assign")
                         .session(operator)
                         .param(operatorCsrf.getParameterName(), operatorCsrf.getToken())
                         .param("taskId", taskId)
                         .param("operatorId", operatorId.toString()))
            .andExpect(status().isForbidden());
        mockMvc
            .perform(post(inputs + "/assign")
                         .session(admin)
                         .param(adminCsrf.getParameterName(), adminCsrf.getToken())
                         .param("taskId", taskId)
                         .param("operatorId", operatorId.toString()))
            .andExpect(redirectedUrl(inputs + "?operatorId=" + operatorId));
        mockMvc.perform(get("/api/tasks/mine").header("Authorization", "Bearer " + operatorToken))
            .andExpect(jsonPath("$[0].id").value(Integer.valueOf(taskId)))
            .andExpect(jsonPath("$[0].status").value("ASSIGNED"));
        mockMvc.perform(get("/schedule").session(operator))
            .andExpect(content().string(org.hamcrest.Matchers.not(containsString(title))));

        String settings = "/admin/settings";
        CsrfToken settingsCsrf = csrfAt(settings, admin);
        mockMvc
            .perform(post(settings + "/sla")
                         .session(admin)
                         .param(settingsCsrf.getParameterName(), settingsCsrf.getToken())
                         .param("slaClock", "OPERATOR_SHIFTS")
                         .param("stageCompletionDeviationTargetHours", "0"))
            .andExpect(redirectedUrl(settings));
        mockMvc
            .perform(
                post("/api/tasks/" + taskId + "/complete").header("Authorization", "Bearer " + operatorToken))
            .andExpect(status().isOk());
        mockMvc.perform(get("/performance/" + operatorId).session(operator))
            .andExpect(status().isOk())
            .andExpect(
                content().string(org.hamcrest.Matchers.not(containsString("Отмеченные смены оператора"))))
            .andExpect(content().string(org.hamcrest.Matchers.not(containsString(">Нет данных</span>"))));
        mockMvc.perform(get("/performance/" + operatorId).param("clock", "CALENDAR").session(operator))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Календарное время")))
            .andExpect(content().string(org.hamcrest.Matchers.not(containsString(">Нет данных</span>"))));
        mockMvc.perform(get("/performance/" + operatorId).session(operator))
            .andExpect(content().string(org.hamcrest.Matchers.not(containsString(">Нет данных</span>"))));
    }

    @Test
    void absenceRangeFormSavesWithCsrfAndIsRestrictedToAdmin() throws Exception {
        MockHttpSession admin = webSession(adminToken, "ROLE_ADMIN");
        MockHttpSession operator = webSession(operatorToken, "ROLE_OPERATOR");
        CsrfToken csrf = csrfAt("/admin/shifts", admin);
        String today = java.time.LocalDate.now().toString();
        String end = java.time.LocalDate.now().plusDays(2).toString();
        mockMvc
            .perform(post("/admin/shifts/absence")
                         .session(admin)
                         .param(csrf.getParameterName(), csrf.getToken())
                         .param("operatorId", operatorId.toString())
                         .param("from", today)
                         .param("to", end)
                         .param("status", "SICK"))
            .andExpect(redirectedUrl("/admin/shifts?operatorId=" + operatorId))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attribute(
                "importMessage", "Период отсутствия сохранён"));
        mockMvc.perform(get("/admin/shifts").param("operatorId", operatorId.toString()).session(admin))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Больничный")))
            .andExpect(content().string(containsString(java.time.LocalDate.parse(end).format(
                java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")))));
        mockMvc.perform(post("/admin/shifts/absence").session(operator)).andExpect(status().isForbidden());
        mockMvc
            .perform(post("/admin/shifts/absence")
                         .session(admin)
                         .param(csrf.getParameterName(), csrf.getToken())
                         .param("operatorId", operatorId.toString())
                         .param("from", end)
                         .param("to", today)
                         .param("status", "SICK"))
            .andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attributeExists(
                    "importError"));
    }

    @Test
    void adminSetsPriorityCapAndOperatorCannotClaimAboveIt() throws Exception {
        MockHttpSession admin = webSession(adminToken, "ROLE_ADMIN");
        CsrfToken csrf = csrfAt("/admin/users", admin);
        mockMvc
            .perform(post("/admin/users/" + operatorId + "/priority-limit")
                         .session(admin)
                         .param(csrf.getParameterName(), csrf.getToken())
                         .param("maxPriority", "5"))
            .andExpect(redirectedUrl("/admin/users"));
        String title = "Приоритет выше допуска";
        String body =
            mockMvc
                .perform(post("/api/tasks/urgent")
                             .header("Authorization", "Bearer " + token)
                             .contentType("application/json")
                             .content("{\"title\":\"" + title
                                 + "\",\"priority\":6,\"durationMinutes\":15,\"department\":\"IT\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> tasks = objectMapper.readValue(body, List.class);
        String taskId = tasks.stream()
                            .filter(task -> title.equals(task.get("title")))
                            .findFirst()
                            .orElseThrow()
                            .get("id")
                            .toString();
        mockMvc
            .perform(
                post("/api/tasks/" + taskId + "/claim").header("Authorization", "Bearer " + operatorToken))
            .andExpect(status().isBadRequest());
        mockMvc
            .perform(get("/schedule/" + taskId + "/edit").session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/performance/" + operatorId).session(webSession(operatorToken, "ROLE_OPERATOR")))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Какие заявки вошли в коэффициент")));
    }

    @Autowired private com.karyakina.repository.PerformanceAdjustmentRepository adjustmentRepository;

    @Test
    void adjustmentJournalAllowsOnlyAdministratorToCancelAndRequiresReason() throws Exception {
        var record = adjustmentRepository.save(new com.karyakina.domain.PerformanceAdjustment(operatorId, -1L,
            null, "Запись проверки", com.karyakina.domain.PerformanceAdjustment.Kind.PENALTY,
            new java.math.BigDecimal("-0.25"), "Подтверждённая переделка", LocalDateTime.now()));
        Long id = record.getId();
        MockHttpSession admin = webSession(adminToken, "ROLE_ADMIN");
        MockHttpSession operator = webSession(operatorToken, "ROLE_OPERATOR");
        String page = "/performance/" + operatorId;
        CsrfToken operatorCsrf = csrfAt(page, operator);
        CsrfToken adminCsrf = csrfAt(page, admin);
        mockMvc.perform(get(page).session(operator))
            .andExpect(content().string(containsString("Штрафы и поощрения")))
            .andExpect(
                content().string(org.hamcrest.Matchers.not(containsString(">Отменить начисление</button>"))));
        mockMvc
            .perform(post("/performance/adjustments/" + id + "/cancel")
                         .session(operator)
                         .param(operatorCsrf.getParameterName(), operatorCsrf.getToken())
                         .param("reason", "Самостоятельная отмена"))
            .andExpect(status().isForbidden());
        mockMvc
            .perform(post("/performance/adjustments/" + id + "/cancel")
                         .session(admin)
                         .param(adminCsrf.getParameterName(), adminCsrf.getToken())
                         .param("reason", " "))
            .andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attributeExists(
                    "importError"));
        mockMvc
            .perform(post("/performance/adjustments/" + id + "/cancel")
                         .session(admin)
                         .param(adminCsrf.getParameterName(), adminCsrf.getToken())
                         .param("reason", "Ошибка проверки"))
            .andExpect(redirectedUrl(page));
        mockMvc.perform(get(page).session(admin))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Отменено")))
            .andExpect(content().string(containsString("Ошибка проверки")));
    }

    @Test
    void qualityReviewRequestAndAdminDecisionGoThroughWebForms() throws Exception {
        Object id = createAddressedPlannedTask("Проверка качества", weekday(2), operatorId).get("id");
        mockMvc
            .perform(
                post("/api/tasks/" + id + "/complete").header("Authorization", "Bearer " + operatorToken))
            .andExpect(status().isOk());
        MockHttpSession admin = webSession(adminToken, "ROLE_ADMIN");
        MockHttpSession stranger = webSession(token, "ROLE_USER");
        String card = "/schedule/" + id + "/edit";
        CsrfToken adminCsrf = csrfAt(card, admin);
        CsrfToken strangerCsrf = csrfAt("/schedule", stranger);
        mockMvc
            .perform(post("/schedule/" + id + "/quality/request")
                         .session(stranger)
                         .param(strangerCsrf.getParameterName(), strangerCsrf.getToken())
                         .param("reason", "Чужая заявка"))
            .andExpect(status().is3xxRedirection())
            .andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash().attributeExists(
                    "importError"));
        mockMvc
            .perform(post("/schedule/" + id + "/quality/request")
                         .session(admin)
                         .param(adminCsrf.getParameterName(), adminCsrf.getToken())
                         .param("reason", "Исходный дефект остался"))
            .andExpect(redirectedUrl(card));
        mockMvc.perform(get("/admin/performance-inputs").session(admin))
            .andExpect(content().string(containsString("Исходный дефект остался")));
        mockMvc
            .perform(post("/admin/performance-inputs/quality/" + id)
                         .session(stranger)
                         .param(strangerCsrf.getParameterName(), strangerCsrf.getToken())
                         .param("operatorFault", "true")
                         .param("reason", "Подтверждено"))
            .andExpect(status().isForbidden());
        mockMvc
            .perform(post("/admin/performance-inputs/quality/" + id)
                         .session(admin)
                         .param(adminCsrf.getParameterName(), adminCsrf.getToken())
                         .param("operatorFault", "true")
                         .param("reason", "Подтверждено"))
            .andExpect(redirectedUrl("/admin/performance-inputs"));
        mockMvc.perform(get(card).session(admin))
            .andExpect(content().string(containsString("Переделка по вине оператора")));
    }

    private CsrfToken csrfAt(String url, MockHttpSession session) throws Exception {
        HttpServletRequest request =
            mockMvc.perform(get(url).session(session)).andExpect(status().isOk()).andReturn().getRequest();
        return (CsrfToken) request.getAttribute("_csrf");
    }

    @Test
    void loginCookieLifetimeDependsOnCheckboxAndCannotBeUpgradedByRenaming() throws Exception {
        for (boolean remember : new boolean[] {false, true}) {
            var session = new MockHttpSession();
            CsrfToken csrf = csrfAt("/login", session);
            var login = post("/login")
                            .session(session)
                            .param(csrf.getParameterName(), csrf.getToken())
                            .param("username", jwtService.extractUsername(operatorToken))
                            .param("password", "irrelevant");
            if (remember)
                login.param("remember-me", "true");
            String name = remember ? "login-365-days" : "login-10-days";
            var cookie = mockMvc.perform(login)
                             .andExpect(redirectedUrl("/schedule"))
                             .andReturn()
                             .getResponse()
                             .getCookie(name);
            org.junit.jupiter.api.Assertions.assertNotNull(cookie);
            org.junit.jupiter.api.Assertions.assertEquals((remember ? 365 : 10) * 86400, cookie.getMaxAge());
            org.junit.jupiter.api.Assertions.assertTrue(cookie.isHttpOnly());
            if (!remember) {
                mockMvc
                    .perform(
                        get("/my-tasks")
                            .cookie(new jakarta.servlet.http.Cookie("login-365-days", cookie.getValue())))
                    .andExpect(status().is3xxRedirection());
            }
            mockMvc.perform(get("/my-tasks").cookie(cookie)).andExpect(status().isOk());
        }
    }

    @Test
    void userCreatesMonthLongUrgentTaskWithoutDateOrApproval() throws Exception {
        String body = mockMvc.perform(post("/api/tasks/urgent")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("""
                                {
            "title" : "Срочная на месяц",
                      "durationMinutes" : 1,
                      "durationUnit" : "MONTH",
                                       "department" : "IT",
                                                      "backdateComment" : "Лишний комментарий"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> tasks = objectMapper.readValue(body, List.class);
        Map<String, Object> created = tasks.stream().filter(t -> "Срочная на месяц".equals(t.get("title"))).findFirst().orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals("UNASSIGNED", created.get("status"));
        org.junit.jupiter.api.Assertions.assertNotNull(created.get("number"));
        org.junit.jupiter.api.Assertions.assertNull(created.get("backdateComment"));
        org.junit.jupiter.api.Assertions.assertEquals(1, created.get("durationMonths"));
    }

    private MockHttpSession webSession(String jwt, String role) {
        var session = new MockHttpSession();
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
            jwtService.extractUsername(jwt), null, List.of(new SimpleGrantedAuthority(role)));
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
        return session;
    }

    @Test
    void declineWithoutReasonIsRejected() throws Exception {
        Map<String, Object> task = createAddressedPlannedTask("ОтказБезПричиныTest", weekday(3), operatorId);

        mockMvc
            .perform(post("/api/tasks/" + task.get("id") + "/decline")
                         .header("Authorization", "Bearer " + operatorToken)
                         .contentType("application/json")
                         .content("{\"reason\":\"\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void mineReturnsOnlyOperatorsOwnAssignedTasks() throws Exception {
        Map<String, Object> task = createAddressedPlannedTask("МоиTest", weekday(4), operatorId);

        String body =
            mockMvc.perform(get("/api/tasks/mine").header("Authorization", "Bearer " + operatorToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> mine = objectMapper.readValue(body, List.class);

        assertTrue(mine.stream().anyMatch(t -> task.get("id").equals(t.get("id"))));

        // У обычного пользователя, который ничего не создавал, в "моих" этой задачи быть не должно.
        String otherBody = mockMvc.perform(get("/api/tasks/mine").header("Authorization", "Bearer " + token))
                               .andReturn()
                               .getResponse()
                               .getContentAsString(StandardCharsets.UTF_8);
        List<Map<String, Object>> other = objectMapper.readValue(otherBody, List.class);
        assertFalse(other.stream().anyMatch(t -> task.get("id").equals(t.get("id"))));
    }

    /**
     * Понедельник + offset рабочих дней (0..4 => Пн..Пт) — чтобы не угадывать даты вручную и не упереться в
     * выходной.
     */
    private String weekday(int offsetDays) {
        return nextMonday.plusDays(offsetDays).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> addPlannedTask(String title, String startTime) throws Exception {
        String responseBody =
            mockMvc
                .perform(post("/api/tasks/planned")
                             .header("Authorization", "Bearer " + token)
                             .contentType("application/json")
                             .content("{\"title\":\"" + title + "\",\"durationMinutes\":15,\"startTime\":\""
                                 + startTime + "\",\"department\":\"IT\",\"priority\":2,\"addressedToId\":"
                                 + operatorId + "}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        return objectMapper.readValue(responseBody, List.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> createAddressedPlannedTask(String title, String startTime, Long addressedToId)
        throws Exception {
        String responseBody =
            mockMvc
                .perform(post("/api/tasks/planned")
                             .header("Authorization", "Bearer " + adminToken)
                             .contentType("application/json")
                             .content("{\"title\":\"" + title + "\",\"durationMinutes\":15,\"startTime\":\""
                                 + startTime + "\",\"department\":\"IT\",\"priority\":2,\"addressedToId\":"
                                 + addressedToId + "}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        List<Map<String, Object>> tasks = objectMapper.readValue(responseBody, List.class);
        Map<String, Object> created =
            tasks.stream().filter(t -> title.equals(t.get("title"))).findFirst().orElseThrow();
        // Явно указанный исполнитель получает заявку сразу; повторное взятие не требуется.
        org.junit.jupiter.api.Assertions.assertEquals("ASSIGNED", created.get("status"));
        return created;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> addAdminUrgentTask(String title, Long addressedToId) throws Exception {
        String addressed = addressedToId == null ? "null" : String.valueOf(addressedToId);
        String responseBody = mockMvc
                                  .perform(post("/api/tasks/urgent")
                                               .header("Authorization", "Bearer " + adminToken)
                                               .contentType("application/json")
                                               .content("{\"title\":\"" + title + "\",\"durationMinutes\":15,"
                                                   + "\"department\":\"IT\",\"priority\":2,\"addressedToId\":"
                                                   + addressed + "}"))
                                  .andExpect(status().isOk())
                                  .andReturn()
                                  .getResponse()
                                  .getContentAsString(StandardCharsets.UTF_8);

        List<Map<String, Object>> tasks = objectMapper.readValue(responseBody, List.class);
        return tasks.stream().filter(t -> title.equals(t.get("title"))).findFirst().orElseThrow();
    }
}
