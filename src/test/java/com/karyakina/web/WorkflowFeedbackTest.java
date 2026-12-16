package com.karyakina.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.karyakina.domain.*;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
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
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WorkflowFeedbackTest {
    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private SupportTaskRepository tasks;
    @Autowired private NotificationRepository notifications;
    @Autowired private TaskQualityReviewRepository reviews;
    @Autowired private TaskWorkPeriodRepository periods;
    @Autowired private TaskCreationService creation;
    @Autowired private ScheduleService schedule;
    @Autowired private TaskReworkService rework;
    @Autowired private PerformanceEvidenceService evidence;
    @Autowired private OperatorPerformanceService performance;
    @Autowired private PerformanceAdjustmentService adjustments;
    @Autowired private NotificationService notificationService;
    @Autowired private JwtService jwt;
    @Autowired private Clock clock;

    private User admin;
    private User operator;
    private User author;

    @BeforeEach
    void setUp() {
        admin = user(User.Role.ADMIN);
        operator = user(User.Role.OPERATOR);
        author = user(User.Role.USER);
    }

    @Test
    void newPlannedAndUrgentKeepAnExplicitOperator() {
        for (User creator : List.of(admin, author)) {
            for (TaskType type : TaskType.values()) {
                TaskRequest request = request("Новая в пул");
                request.setAddressedToId(operator.getId());
                SupportTask task = creation.create(request, type, creator);
                assertEquals(TaskStatus.ASSIGNED, task.getStatus());
                assertEquals(operator.getId(), task.getOperator().getId());
                assertEquals(operator.getId(), task.getAddressedTo().getId());
                assertNotNull(task.getClaimedAt());
            }
        }
    }

    @Test
    void previousPendingMovesToPoolOnlyOnceAndOldDecisionRoutesDoNotReject() throws Exception {
        SupportTask pending =
            new SupportTask("Старая ожидающая", TaskType.PLANNED, LocalDateTime.now(clock).plusDays(1), 30);
        pending.setDepartment("123");
        pending.setCreatedBy(author);
        schedule.submitPlannedForApproval(pending, operator.getId());
        schedule.releasePendingToPool(pending.getId());
        schedule.releasePendingToPool(pending.getId());
        assertEquals(TaskStatus.UNASSIGNED, pending.getStatus());
        assertNull(pending.getAddressedTo());
        assertEquals(2, schedule.getHistory(pending.getId()).size());
        var session = session(admin);
        var csrf = csrf(session, "/admin/users");
        mvc.perform(get("/admin/approvals").session(session)).andExpect(redirectedUrl("/schedule"));
        mvc.perform(post("/admin/approvals/" + pending.getId() + "/reject")
                        .session(session)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("comment", "Старое действие"))
            .andExpect(redirectedUrl("/schedule"));
        assertEquals(TaskStatus.UNASSIGNED, pending.getStatus());
    }

    @Test
    void poolFiltersPriorityInPageApiExportAndDirectCard() throws Exception {
        operator.setMaxPriority(2);
        TaskRequest lowRequest = request("Доступная_101");
        lowRequest.setPriority(2);
        SupportTask low = creation.create(lowRequest, TaskType.URGENT, admin);
        TaskRequest highRequest = request("Недоступная_101");
        highRequest.setPriority(7);
        SupportTask high = creation.create(highRequest, TaskType.URGENT, admin);
        var session = session(operator);
        mvc.perform(get("/schedule").session(session))
            .andExpect(content().string(containsString(low.getTitle())))
            .andExpect(content().string(not(containsString(high.getTitle()))));
        mvc.perform(get("/api/tasks/unassigned")
                        .header("Authorization", "Bearer " + jwt.generateToken(operator.getUsername())))
            .andExpect(status().isOk())
            .andExpect(content().string(not(containsString(high.getTitle()))));
        mvc.perform(get("/schedule/" + high.getId() + "/edit").session(session))
            .andExpect(status().isForbidden());
        byte[] export = mvc.perform(get("/schedule/export").session(session))
                            .andExpect(status().isOk())
                            .andReturn()
                            .getResponse()
                            .getContentAsByteArray();
        try (var workbook =
                 new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(export))) {
            StringBuilder text = new StringBuilder();
            workbook.getSheetAt(0).forEach(row -> row.forEach(cell -> text.append(cell.toString())));
            assertTrue(text.toString().contains(low.getTitle()));
            assertFalse(text.toString().contains(high.getTitle()));
        }
    }

    @Test
    void unconfirmedShiftBlocksTakingAndAssignmentButDoesNotBlockCompletion() {
        SupportTask existing = creation.create(request("Ранее взятая"), TaskType.URGENT, admin);
        schedule.claimTask(existing.getId(), operator.getId());
        operator = users.findById(operator.getId()).orElseThrow();
        operator.setWorkWithoutConfirmedShift(false);
        tasks.flush();
        SupportTask next = creation.create(request("Следующая"), TaskType.URGENT, admin);
        assertThrows(
            IllegalArgumentException.class, () -> schedule.claimTask(next.getId(), operator.getId()));
        assertThrows(
            IllegalArgumentException.class, () -> schedule.assignTask(next.getId(), operator.getId(), admin));
        schedule.completeTask(existing.getId(), operator.getId());
        assertEquals(TaskStatus.DONE, schedule.getTask(existing.getId()).getStatus());

        evidence.setShift(operator.getId(), LocalDate.now(clock), OperatorShift.Status.PRESENT,
            LocalTime.of(8, 0), LocalTime.of(16, 0));
        schedule.claimTask(next.getId(), operator.getId());
        assertEquals(TaskStatus.ASSIGNED, schedule.getTask(next.getId()).getStatus());
    }

    @Test
    void administratorSavesShiftPolicyAndAbsencePeriodThroughOneDayForm() throws Exception {
        var session = session(admin);
        var csrf = csrf(session, "/admin/users");
        mvc.perform(post("/admin/users/" + operator.getId() + "/work-policy")
                        .session(session)
                        .param(csrf.getParameterName(), csrf.getToken()))
            .andExpect(redirectedUrl("/admin/users"));
        assertFalse(operator.isWorkWithoutConfirmedShift());
        mvc.perform(post("/admin/users/" + operator.getId() + "/work-policy").session(session(operator)))
            .andExpect(status().isForbidden());
        LocalDate from = LocalDate.now(clock).plusDays(2);
        mvc.perform(post("/admin/shifts")
                        .session(session)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("operatorId", operator.getId().toString())
                        .param("workDate", from.toString())
                        .param("absenceTo", from.plusDays(2).toString())
                        .param("status", "SICK"))
            .andExpect(status().is3xxRedirection());
        assertEquals(3, evidence.shiftsFor(operator.getId()).size());
        mvc.perform(get("/admin/shifts").param("operatorId", operator.getId().toString()).session(session))
            .andExpect(content().string(containsString("onchange=\"this.form.requestSubmit()\"")))
            .andExpect(content().string(containsString("data-absence-period")));
    }

    @Test
    void openingOwnNotificationMarksReadAndPreservesOriginWhileForeignCannotBeOpened() throws Exception {
        SupportTask task = creation.create(request("Уведомление"), TaskType.URGENT, author);
        notificationService.notify(
            operator, NotificationType.TASK_ASSIGNED, "Открыть_101", "/my-tasks?highlight=" + task.getId());
        var notification = notificationService.findForUser(operator.getId()).getFirst();
        var session = session(operator);
        var csrf = csrf(session, "/notifications");
        mvc.perform(post("/notifications/" + notification.getId() + "/open")
                        .session(session)
                        .param(csrf.getParameterName(), csrf.getToken()))
            .andExpect(redirectedUrl("/schedule/" + task.getId() + "/edit?from=%2Fnotifications"));
        assertTrue(notification.isRead());
        assertEquals(0, notificationService.countUnread(operator.getId()));
        notification.setRead(false);
        var foreignSession = session(author);
        var foreignCsrf = csrf(foreignSession, "/notifications");
        mvc.perform(post("/notifications/" + notification.getId() + "/open")
                        .session(foreignSession)
                        .param(foreignCsrf.getParameterName(), foreignCsrf.getToken()))
            .andExpect(redirectedUrl("/notifications"));
        assertFalse(notification.isRead());
    }

    @Test
    void cardReturnPreservesFiltersAndRejectsExternalOrEncodedPaths() throws Exception {
        String origin = "/performance/" + operator.getId() + "?clock=OPERATOR_SHIFTS";
        SupportTask task = creation.create(request("Возврат"), TaskType.URGENT, admin);
        mvc.perform(get("/schedule/" + task.getId() + "/edit").param("from", origin).session(session(admin)))
            .andExpect(model().attribute("returnUrl", origin));
        assertTrue(TaskReturnLocation.isAllowed("/schedule?dueSoon=true&priority=3"));
        assertFalse(TaskReturnLocation.isAllowed("//example.com"));
        assertFalse(TaskReturnLocation.isAllowed("/schedule%2f..%2fadmin/users"));
        assertFalse(TaskReturnLocation.isAllowed("/schedule?x=ok\r\nLocation:bad"));
    }

    @Test
    void adminReworkToPoolRetainsDeadlineAndDoesNotTransferFaultToNextOperator() {
        SupportTask task = completedTask();
        Long previousId = operator.getId();
        LocalDateTime deadline = task.getCompletionDeadline();
        Long id = task.getId();
        rework.reopen(id, admin, "Администратор выявил дефект", TaskReworkService.Destination.POOL,
            TaskReworkService.DeadlineMode.KEEP, null);
        assertEquals(TaskStatus.UNASSIGNED, task.getStatus());
        assertNull(task.getOperator());
        assertNull(task.getCompletedAt());
        assertEquals(deadline, task.getCompletionDeadline());
        assertEquals(previousId, reviews.findById(id).orElseThrow().getEvaluatedOperatorId());
        assertEquals(-0.25, performance.computeFor(previousId).adjustments().applied(), 0.001);
        User nextOperator = user(User.Role.OPERATOR);
        schedule.claimTask(id, nextOperator.getId());
        schedule.completeTask(id, nextOperator.getId());
        assertEquals(0, performance.computeFor(nextOperator.getId()).adjustments().applied(), 0.001);
        assertThrows(IllegalArgumentException.class,
            ()
                -> rework.reopen(id, author, "Нет прав", TaskReworkService.Destination.POOL,
                    TaskReworkService.DeadlineMode.KEEP, null));
    }

    @Test
    void sameOperatorReworkSetsExplicitDeadlineAndRejectsRepeatedRequest() {
        SupportTask task = completedTask();
        LocalDateTime newDeadline = LocalDateTime.now(clock).plusDays(2);
        rework.reopen(task.getId(), admin, "Исправить настройку", TaskReworkService.Destination.SAME_OPERATOR,
            TaskReworkService.DeadlineMode.NEW, newDeadline);
        assertEquals(TaskStatus.ASSIGNED, task.getStatus());
        assertEquals(operator.getId(), task.getOperator().getId());
        assertEquals(newDeadline, task.getCompletionDeadline());
        assertEquals(
            newDeadline, periods.findByTaskIdAndEndedAtIsNull(task.getId()).orElseThrow().getOriginalDueAt());
        assertNotNull(periods.findByTaskIdAndEndedAtIsNull(task.getId()).orElseThrow().getPersonalDueAt());
        assertThrows(IllegalArgumentException.class,
            ()
                -> rework.reopen(task.getId(), admin, "Повтор", TaskReworkService.Destination.POOL,
                    TaskReworkService.DeadlineMode.KEEP, null));
        assertTrue(notificationService.findForUser(operator.getId())
                       .stream()
                       .anyMatch(item -> item.getMessage().contains("на переделку")));
    }

    @Test
    void explicitQualityDecisionCreditsBonusImmediatelyWithoutFiveDayWait() {
        SupportTask task = completedTask();
        evidence.requestReview(task.getId(), author, "Проверить выполненную работу");
        evidence.decideReview(task.getId(), admin, false, "Работа выполнена качественно");
        var result = performance.computeFor(operator.getId());
        assertEquals(0.02, result.adjustments().applied(), 0.001);
        var detail = result.score()
                         .details()
                         .stream()
                         .filter(row -> row.taskId().equals(task.getId()))
                         .findFirst()
                         .orElseThrow();
        assertTrue(adjustments.bonusExplanation(detail, result.adjustments()).startsWith("Начислено +0.02"));
    }

    private SupportTask completedTask() {
        TaskRequest request = request("Работа для проверки");
        request.setAddressedToId(operator.getId());
        request.setPriority(operator.getMaxPriority());
        request.setStartTime(
            LocalDateTime.now(clock).minusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0));
        request.setCompletedAt(request.getStartTime().plusMinutes(30));
        request.setBackdateComment("Внесено по журналу");
        evidence.setShift(operator.getId(), request.getStartTime().toLocalDate(),
            OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        return creation.create(request, TaskType.PLANNED, author);
    }

    private TaskRequest request(String title) {
        TaskRequest request = new TaskRequest();
        request.setTitle(title);
        request.setDepartment("123");
        request.setDurationMinutes(30);
        return request;
    }

    private User user(User.Role role) {
        User user = new User("feedback_" + UUID.randomUUID(), "unused", role);
        user.setDailyTaskLimit(0);
        return users.save(user);
    }

    private MockHttpSession session(User user) {
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT",
            new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
                user.getUsername(), "", List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return session;
    }

    private CsrfToken csrf(MockHttpSession session, String path) throws Exception {
        return (CsrfToken) mvc.perform(get(path).session(session))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getAttribute("_csrf");
    }
}
