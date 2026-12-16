package com.karyakina.web;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.karyakina.domain.*;
import com.karyakina.dto.*;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(RemainingStagesTest.TimeConfig.class)
class WorkflowRevisionTest {
    @Autowired MockMvc mvc;
    @Autowired PerformanceResetService resets;
    @Autowired PerformanceResetRepository resetAudit;
    @Autowired RemainingStagesTest.TestClock clock;
    @Autowired UserRepository users;
    @Autowired SupportTaskRepository tasks;
    @Autowired TaskWorkPeriodRepository periods;
    @Autowired OperatorShiftRepository shifts;
    @Autowired TaskDailyWorkRepository work;
    @Autowired NotificationService notifications;
    @Autowired TaskAttachmentService attachments;
    @Autowired TaskCreationService creation;
    @Autowired ScheduleService schedule;
    @Autowired SettingsService settings;
    @Autowired RecurringTaskDefinitionRepository definitions;
    @Autowired RecurringManagementService recurrence;
    @Autowired RegistrationService registration;
    @Autowired PerformanceEvidenceService evidence;
    @Autowired OperatorPerformanceService performance;
    @Autowired StatisticsChartService charts;
    @Autowired ProblemTemplateRepository templates;
    @Autowired TaskHistoryService history;
    @Autowired PlatformTransactionManager manager;
    @BeforeEach
    void reset() {
        clock.set(LocalDateTime.of(2026, 12, 15, 10, 0));
        settings.setPlanningOptions(30, 0, false);
    }
    @AfterEach
    void cleanup() {
        settings.setPlanningOptions(30, 5, false);
    }
    User user(User.Role role) {
        return users.save(new User("review119_" + UUID.randomUUID(), "unused", role));
    }
    MockHttpSession auth(User user) {
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT",
            new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
                user.getUsername(), "", List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return session;
    }
    CsrfToken token(MockHttpSession session, String path) throws Exception {
        return (CsrfToken) mvc.perform(get(path).session(session))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getAttribute("_csrf");
    }
    SupportTask task(User author, LocalDateTime start) {
        var task = new SupportTask("review_" + UUID.randomUUID(), TaskType.PLANNED, start, 30);
        task.setCreatedBy(author);
        task.setEstimatedWorkMinutes(30);
        task.setStatus(TaskStatus.UNASSIGNED);
        task.setCompletionDueAt(start.plusMinutes(30));
        return tasks.save(task);
    }
    @ParameterizedTest
    @EnumSource(value = User.Role.class, names = {"USER", "OPERATOR"})
    void queueIsForbiddenForNonAdminsIncludingDirectPost(User.Role role) throws Exception {
        var session = auth(user(role));
        var csrf = token(session, "/my-tasks");
        mvc.perform(get("/placement-queue").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/placement-queue/task/1/retry")
                        .session(session)
                        .param(csrf.getParameterName(), csrf.getToken()))
            .andExpect(status().isForbidden());
        mvc.perform(get("/my-tasks").session(session))
            .andExpect(content().string(not(containsString("href=\"/placement-queue\""))));
    }
    @Test
    void adminQueueAndToolsHaveDedicatedNavigation() throws Exception {
        mvc.perform(get("/placement-queue").session(auth(user(User.Role.ADMIN))))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Назначение и качество")))
            .andExpect(content().string(containsString("<details")));
    }
    @Test
    void poolKeepsCountdownButHasNoHotTab() throws Exception {
        mvc.perform(get("/schedule").session(auth(user(User.Role.OPERATOR))))
            .andExpect(status().isOk())
            .andExpect(content().string(not(containsString("dueSoon=true"))))
            .andExpect(content().string(containsString("До срока / просрочка")));
    }
    @Test
    void notificationFeedNeverLeaksAnotherUsersMessageAndHonorsCursor() throws Exception {
        var me = user(User.Role.OPERATOR);
        var other = user(User.Role.OPERATOR);
        notifications.notify(me, NotificationType.TASK_ASSIGNED, "own119", null);
        notifications.notify(other, NotificationType.TASK_ASSIGNED, "secret119", null);
        var own = notifications.findForUser(me.getId()).getFirst();
        mvc.perform(get("/notifications/feed").session(auth(me)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].message").value("own119"))
            .andExpect(content().string(not(containsString("secret119"))));
        mvc.perform(get("/notifications/feed").param("after", own.getId().toString()).session(auth(me)))
            .andExpect(jsonPath("$.items").isEmpty());
    }
    @ParameterizedTest
    @ValueSource(
        strings = {"video.mp4", "archive.zip", "report.docx", "note.txt", "page.html", "picture.svg"})
    void
    arbitraryFilesDownloadWithoutInlineExecution(String filename) throws Exception {
        var author = user(User.Role.USER);
        var request = new TaskRequest();
        request.setAttachments(List.of(
            new MockMultipartFile("attachments", filename, "text/html", "<script>test</script>".getBytes())));
        attachments.stage(request, author);
        var task = task(author, LocalDateTime.now(clock));
        attachments.bind(request, author, task.getId(), null);
        mvc.perform(get("/schedule/" + task.getId() + "/attachments/" + request.getAttachmentIds().getFirst())
                        .param("inline", "true")
                        .session(auth(author)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "application/octet-stream"))
            .andExpect(header().string("Content-Disposition", containsString("attachment")))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }
    @Test
    void newRegisteredOperatorStartsAtFiveWithoutChangingExistingAllowances() {
        var username = "new119_" + UUID.randomUUID();
        registration.register(username, "password119", "password119", User.Role.OPERATOR);
        assertEquals(5, users.findByUsername(username).orElseThrow().getMaxPriority());
        var existing = user(User.Role.OPERATOR);
        existing.setMaxPriority(7);
        users.save(existing);
        assertEquals(7, users.findById(existing.getId()).orElseThrow().getMaxPriority());
    }
    @Test
    void earlyReturnPanelNeedsActualAbsenceToday() throws Exception {
        var op = user(User.Role.OPERATOR);
        var session = auth(op);
        mvc.perform(get("/my-shifts").session(session))
            .andExpect(content().string(not(containsString("Запросить досрочный выход"))));
        var mark = new OperatorShift(op.getId(), LocalDate.now(clock));
        mark.update(OperatorShift.Status.SICK, null, null);
        shifts.save(mark);
        mvc.perform(get("/my-shifts").session(session))
            .andExpect(content().string(containsString("Запросить досрочный выход")));
    }
    @Test
    void unavailableMessageDoesNotForgeAnAttendanceMark() throws Exception {
        var op = user(User.Role.OPERATOR);
        var admin = user(User.Role.ADMIN);
        var session = auth(op);
        var csrf = token(session, "/my-shifts");
        mvc.perform(post("/my-shifts/unavailable")
                        .session(session)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("date", "2026-12-15")
                        .param("reason", "Не могу выйти"))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attributeExists("importMessage"));
        assertTrue(shifts.findByOperatorIdAndWorkDate(op.getId(), LocalDate.now(clock)).isEmpty());
        assertTrue(notifications.findForUser(admin.getId())
                       .stream()
                       .anyMatch(n
                           -> n.getType() == NotificationType.SHIFT_UNAVAILABLE
                               && n.getMessage().contains(op.getUsername())));
    }
    @Test
    void pausedRecurrenceDoesNotBecomeDueAndCanResumeWithoutDeletingInstance() {
        var admin = user(User.Role.ADMIN);
        var definition =
            definitions.save(new RecurringTaskDefinition("repeat119", 30, 1, RecurrenceUnit.DAY));
        assertTrue(definition.isDue(LocalDateTime.now(clock)));
        recurrence.pause(definition.getId(), true, admin);
        assertFalse(definitions.findById(definition.getId()).orElseThrow().isDue(LocalDateTime.now(clock)));
        recurrence.pause(definition.getId(), false, admin);
        assertTrue(definitions.findById(definition.getId()).orElseThrow().isDue(LocalDateTime.now(clock)));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> recurrence.pause(definition.getId(), true, user(User.Role.OPERATOR)));
    }
    @Test
    void completedPeriodUsesActualFinishAndKeepsOwnersSeparate() throws Exception {
        var owner = user(User.Role.USER);
        var other = user(User.Role.USER);
        var recent = task(owner, LocalDateTime.now(clock).minusMonths(2));
        var old = task(owner, LocalDateTime.now(clock).minusMonths(2));
        var secret = task(other, LocalDateTime.now(clock));
        for (var row : List.of(recent, old, secret)) {
            row.setStatus(TaskStatus.DONE);
            row.setCompletedAt(LocalDateTime.now(clock));
            tasks.save(row);
        }
        old.setCompletedAt(LocalDateTime.now(clock).minusMonths(1));
        tasks.save(old);
        var result =
            mvc.perform(
                   get("/my-tasks").param("tab", "completed").param("period", "week").session(auth(owner)))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        var rows = (List<SupportTask>) result.getModelAndView().getModel().get("completedTasks");
        assertEquals(List.of(recent.getId()), rows.stream().map(SupportTask::getId).toList());
    }
    @Test
    void slowGrowthMatchesAgreedExamplesAndStillHasAPreliminaryScore() {
        assertEquals(4, PerformanceScore.calculateWeighted(0, 0, 0, 0, 0, 0).coefficient());
        assertEquals(5.33, PerformanceScore.calculateWeighted(5, 40, 40, 5, 40, 40).coefficient());
        assertEquals(6.67, PerformanceScore.calculateWeighted(20, 160, 160, 20, 160, 160).coefficient());
        assertEquals(4.24, PerformanceScore.calculateWeighted(5, 5, 5, 5, 5, 5).coefficient());
        assertTrue(PerformanceScore.calculateWeighted(5, 0, 40, 5, 40, 40).coefficient() < 4);
    }
    @Test
    void acceptanceGetsPersonalBudgetAfterOldPoolDeadlineAndPartTimeHours() {
        var op = user(User.Role.OPERATOR);
        op.setWorkSchedule(true, LocalTime.of(8, 0), LocalTime.of(12, 0));
        users.save(op);
        var task = task(user(User.Role.USER), LocalDateTime.now(clock).minusDays(10));
        task.setEstimatedWorkMinutes(180);
        tasks.save(task);
        var original = task.getCompletionDeadline();
        schedule.claimTask(task.getId(), op.getId());
        var period = periods.findByTaskIdAndEndedAtIsNull(task.getId()).orElseThrow();
        assertEquals(LocalDateTime.of(2026, 12, 16, 9, 0), period.getPersonalDueAt());
        assertEquals(original, period.getOriginalDueAt());
        assertEquals(original, tasks.findById(task.getId()).orElseThrow().getCompletionDeadline());
    }
    @Test
    void averagePriorityIsActualPriorityNotPriorityPlusOne() {
        var op = user(User.Role.OPERATOR);
        var task = task(user(User.Role.USER), LocalDateTime.now(clock));
        task.setOperator(op);
        task.setPriority(5);
        task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(LocalDateTime.now(clock));
        tasks.save(task);
        assertEquals(5, performance.computeFor(op.getId()).avgPriority());
    }
    @Test
    void templatesAreAdminManagedAndOnlyActiveOnesAreOfferedToUsers() throws Exception {
        var admin = auth(user(User.Role.ADMIN));
        var csrf = token(admin, "/admin/problem-templates");
        var title = "Шаблон119_" + UUID.randomUUID();
        mvc.perform(post("/admin/problem-templates")
                        .session(admin)
                        .param(csrf.getParameterName(), csrf.getToken())
                        .param("title", title)
                        .param("description", "Укажите компьютер, отдел и что происходит")
                        .param("active", "true"))
            .andExpect(flash().attributeExists("importMessage"));
        mvc.perform(get("/my-tasks").session(auth(user(User.Role.USER))))
            .andExpect(content().string(containsString(title)));
        mvc.perform(get("/admin/problem-templates").session(auth(user(User.Role.OPERATOR))))
            .andExpect(status().isForbidden());
    }
    @Test
    void chartCountsOnlyTheCurrentOperatorsRealCompletedTasks() {
        var op = user(User.Role.OPERATOR);
        var other = user(User.Role.OPERATOR);
        for (var user : List.of(op, other)) {
            var task = task(user, LocalDateTime.now(clock));
            task.setOperator(user);
            task.setStatus(TaskStatus.DONE);
            task.setCompletedAt(LocalDateTime.now(clock));
            tasks.save(task);
        }
        var rows = charts.days(op);
        assertEquals(14, rows.size());
        assertEquals(1, rows.stream().mapToLong(StatisticsChartService.Day::completed).sum());
    }
    @Test
    void takingAutomaticallyStartsWithoutDailyButtonAndSurvivesRollover() throws Exception {
        var op = user(User.Role.OPERATOR);
        var task = task(user(User.Role.USER), LocalDateTime.now(clock));
        task.setCompletionDueAt(LocalDateTime.now(clock).plusDays(15));
        tasks.save(task);
        schedule.claimTask(task.getId(), op.getId());
        mvc.perform(get("/my-tasks").session(auth(op))).andExpect(status().isOk());
        assertTrue(
            work.existsByTaskIdAndOperatorIdAndWorkDate(task.getId(), op.getId(), LocalDate.now(clock)));
        mvc.perform(get("/schedule/" + task.getId() + "/edit").session(auth(op)))
            .andExpect(content().string(not(containsString("Начал выполнять сегодня"))));
        clock.set(LocalDateTime.now(clock).plusDays(1));
        mvc.perform(get("/my-tasks").session(auth(op))).andExpect(status().isOk());
        assertTrue(
            work.existsByTaskIdAndOperatorIdAndWorkDate(task.getId(), op.getId(), LocalDate.now(clock)));
        assertEquals(2, work.findAllByTaskIdIn(List.of(task.getId())).size());
    }
    @ParameterizedTest
    @ValueSource(ints = {2, 7})
    void rescueBonusIsSmallAndDoesNotStackWithMaximumPriority(int priority) {
        var op = user(User.Role.OPERATOR);
        var mark = new OperatorShift(op.getId(), LocalDate.now(clock));
        mark.update(OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        shifts.save(mark);
        var task = task(user(User.Role.USER), LocalDateTime.now(clock));
        task.setPriority(priority);
        task.setCompletionDueAt(LocalDateTime.now(clock).plusMinutes(20));
        tasks.save(task);
        schedule.claimTask(task.getId(), op.getId());
        clock.set(LocalDateTime.now(clock).plusMinutes(15));
        schedule.completeTask(task.getId(), op.getId());
        assertEquals(
            priority == 7 ? 0.02 : 0.01, performance.computeFor(op.getId()).adjustments().applied(), 0.0001);
    }
    @Test
    void multipleAfterShiftAssignmentsDoNotOverlap() {
        clock.set(LocalDateTime.of(2026, 12, 15, 18, 0));
        var op = user(User.Role.OPERATOR);
        var one = task(user(User.Role.USER), LocalDateTime.now(clock));
        var two = task(user(User.Role.USER), LocalDateTime.now(clock));
        schedule.claimTask(one.getId(), op.getId());
        schedule.claimTask(two.getId(), op.getId());
        one = tasks.findById(one.getId()).orElseThrow();
        two = tasks.findById(two.getId()).orElseThrow();
        assertFalse(two.getScheduledStart().isBefore(one.getScheduledEnd()));
    }
    @Test
    void formEditsPreserveChangedTextAndExplanationInHistory() {
        var author = user(User.Role.USER);
        var task = task(author, LocalDateTime.now(clock));
        schedule.updateTask(task.getId(), "Уточнённая проблема", 30, null, task.getStartTime(), "Отдел119", 0,
            "Новый текст описания", null, author.getId(), "Уточнение симптомов");
        var details = history.findForTask(task.getId()).getFirst().getDetails();
        assertTrue(details.contains("Новый текст описания"));
        assertTrue(details.contains("Уточнение симптомов"));
        assertTrue(details.contains("Описание"));
    }
    @Test void adminResetStartsAtFourWithoutDeletingTasksOrCountingOldAssignments() throws Exception {
        var op=user(User.Role.OPERATOR);var admin=user(User.Role.ADMIN);
        var mark=new OperatorShift(op.getId(),LocalDate.now(clock));mark.update(OperatorShift.Status.PRESENT,LocalTime.of(8,0),LocalTime.of(16,0));shifts.save(mark);
        var done=task(user(User.Role.USER),LocalDateTime.now(clock));schedule.claimTask(done.getId(),op.getId());
        clock.set(LocalDateTime.now(clock).plusMinutes(10));schedule.completeTask(done.getId(),op.getId());assertTrue(performance.computeFor(op.getId()).coefficient()>4);
        var oldActive=task(user(User.Role.USER),LocalDateTime.now(clock));schedule.claimTask(oldActive.getId(),op.getId());
        clock.set(LocalDateTime.now(clock).plusMinutes(1));resets.reset(op.getId(),admin);
        var initial=performance.computeFor(op.getId());assertEquals(4,initial.coefficient());assertEquals(0,initial.completedCount());
        assertEquals(TaskStatus.DONE,tasks.findById(done.getId()).orElseThrow().getStatus());
        clock.set(LocalDateTime.now(clock).plusMinutes(1));schedule.completeTask(oldActive.getId(),op.getId());assertEquals(4,performance.computeFor(op.getId()).coefficient());
        var fresh=task(user(User.Role.USER),LocalDateTime.now(clock));schedule.claimTask(fresh.getId(),op.getId());clock.set(LocalDateTime.now(clock).plusMinutes(5));schedule.completeTask(fresh.getId(),op.getId());
        assertTrue(performance.computeFor(op.getId()).coefficient()>4);assertEquals(1,performance.computeFor(op.getId()).completedCount());
        assertTrue(resetAudit.findAll().stream().anyMatch(row->row.getOperatorId().equals(op.getId()) && row.getAdministrator().equals(admin.getUsername())));
    }
    @Test void operatorCannotResetStatisticsByForgedPostOrServiceCall()throws Exception{
        var op=user(User.Role.OPERATOR);var session=auth(op);var csrf=token(session,"/performance/"+op.getId());
        mvc.perform(post("/admin/performance/"+op.getId()+"/reset").session(session).param(csrf.getParameterName(),csrf.getToken())).andExpect(status().isForbidden());
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->resets.reset(op.getId(),op));
        mvc.perform(get("/performance/"+op.getId()).session(session)).andExpect(content().string(not(containsString("Сбросить статистику оператора"))));
    }

}
