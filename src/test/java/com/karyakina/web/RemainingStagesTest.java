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
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockHttpSession;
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
class RemainingStagesTest {
    static class TestClock extends Clock {
        private volatile Instant value = Instant.parse("2026-12-10T07:00:00Z");
        void set(LocalDateTime time) {
            value = time.atZone(getZone()).toInstant();
        }
        public ZoneId getZone() {
            return ZoneId.of("Europe/Moscow");
        }
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(value, zone);
        }
        public Instant instant() {
            return value;
        }
    }
    @TestConfiguration
    static class TimeConfig {
        @Bean
        @Primary
        TestClock remainingClock() {
            return new TestClock();
        }
    }
    @Autowired TestClock clock;
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired SupportTaskRepository tasks;
    @Autowired TaskDailyWorkRepository work;
    @Autowired OperatorShiftRepository shifts;
    @Autowired TaskWorkPeriodRepository periods;
    @Autowired AbsenceReturnRequestRepository returnRows;
    @Autowired TaskQualityReviewRepository reviews;
    @Autowired SettingsService settings;
    @Autowired TaskCreationService creation;
    @Autowired DailyPlanningService planning;
    @Autowired TaskCarryoverService carryover;
    @Autowired OperatorCalendar calendar;
    @Autowired PerformanceScoreService scores;
    @Autowired PerformanceAdjustmentService adjustments;
    @Autowired CompletionShiftService completions;
    @Autowired AbsenceReturnService returns;
    @Autowired ScheduleService schedule;
    @Autowired TaskDuplicateService duplicates;
    @Autowired PlacementQueueService queue;
    @Autowired WebTaskSubmissionService submission;
    @Autowired PlatformTransactionManager manager;
    @BeforeEach
    void reset() {
        clock.set(LocalDateTime.of(2026, 12, 10, 10, 0));
        settings.setPlanningOptions(30, 5, false);
    }
    @AfterEach
    void cleanSettings() {
        settings.setPlanningOptions(30, 5, false);
    }
    private <T> T tx(Supplier<T> action) {
        return new TransactionTemplate(manager).execute(status -> action.get());
    }
    private User user(User.Role role) {
        return users.save(new User("remain_" + UUID.randomUUID(), "unused", role));
    }
    private SupportTask assigned(User op, LocalDateTime start, int minutes, int priority) {
        var task = new SupportTask("remaining_" + UUID.randomUUID(), TaskType.PLANNED, start, minutes);
        task.setDepartment("Test 118");
        task.setOperator(op);
        task.setStatus(TaskStatus.ASSIGNED);
        task.setPriority(priority);
        task.setCompletionDueAt(start.plusDays(15));
        task.setEstimatedWorkMinutes(minutes);
        return tasks.save(task);
    }
    private void plan(Long operatorId) {
        tx(() -> {
            planning.plan(tasks.findAssignedForUpdate(operatorId), LocalDate.now(clock));
            return null;
        });
    }
    private SupportTask row(Long id) {
        return tasks.findById(id).orElseThrow();
    }
    private MockHttpSession auth(User user) {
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
    private TaskRequest request() {
        var request = new TaskRequest();
        request.setTitle("created_" + UUID.randomUUID());
        request.setDepartment("118");
        return request;
    }
    private void shift(User op, LocalDate date, OperatorShift.Status state, LocalTime start, LocalTime end) {
        var mark = new OperatorShift(op.getId(), date);
        mark.update(state, start, end);
        shifts.save(mark);
    }
    @SuppressWarnings("unchecked")
    private Map<LocalDate, List<CalendarEntry>> week(User viewer, LocalDate date) throws Exception {
        return (Map<LocalDate, List<CalendarEntry>>) mvc
            .perform(get("/schedule/calendar/week").param("date", date.toString()).session(auth(viewer)))
            .andExpect(status().isOk())
            .andReturn()
            .getModelAndView()
            .getModel()
            .get("tasksByDay");
    }
    @Test
    void fifteenDaysAreInclusiveAndEstimateIsIndependent() {
        var author = user(User.Role.USER);
        var request = request();
        request.setDurationUnit(RecurrenceUnit.DAY);
        request.setDurationMinutes(15);
        var task = creation.create(request, TaskType.PLANNED, author);
        assertEquals(LocalDateTime.of(2026, 12, 24, 16, 0), task.getCompletionDeadline());
        assertEquals(30, task.getEstimatedWorkMinutes());
        assertEquals(15 * 1440, task.getDurationMinutes());
    }
    @Test
    void oneDayAndCalendarMonthHaveInclusiveEndAndHoursKeepExactTime() {
        var start = LocalDateTime.of(2026, 12, 10, 10, 0);
        assertEquals(start.toLocalDate().atTime(16, 0),
            TaskTiming.relativeDeadline(start, 1440, null, RecurrenceUnit.DAY));
        assertEquals(LocalDateTime.of(2027, 1, 9, 16, 0),
            TaskTiming.relativeDeadline(start, 43200, 1, RecurrenceUnit.MONTH));
        assertEquals(
            start.plusHours(24), TaskTiming.relativeDeadline(start, 1440, null, RecurrenceUnit.HOUR));
        assertEquals(
            start.plusMinutes(1440), TaskTiming.relativeDeadline(start, 1440, null, RecurrenceUnit.MINUTE));
    }
    @Test
    void explicitDeadlineAndConfiguredWorkBudgetOverrideDefaults() {
        settings.setPlanningOptions(45, 5, false);
        var request = request();
        request.setCompletionDueAt(LocalDateTime.of(2026, 12, 11, 14, 30));
        var task = creation.create(request, TaskType.URGENT, user(User.Role.USER));
        assertEquals(45, task.getEstimatedWorkMinutes());
        assertEquals(request.getCompletionDueAt(), task.getCompletionDeadline());
    }
    @Test
    void longEstimatedWorkUsesPartialDayInsteadOfRejecting() {
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 15, 0), 1000, 3);
        plan(op.getId());
        assertEquals(LocalDateTime.of(2026, 12, 10, 16, 0), row(task.getId()).getScheduledEnd());
        assertEquals(1000, row(task.getId()).getRemainingWorkMinutes());
        clock.set(LocalDateTime.of(2026, 12, 11, 9, 0));
        plan(op.getId());
        assertEquals(940, row(task.getId()).getRemainingWorkMinutes());
        assertEquals(LocalDateTime.of(2026, 12, 11, 16, 0), row(task.getId()).getScheduledEnd());
    }
    @Test
    void threeHoursAtFifteenCarryTwoHoursAndKeepSourceDates() {
        var op = user(User.Role.OPERATOR);
        var start = LocalDateTime.of(2026, 12, 10, 15, 0);
        var task = assigned(op, start, 180, 4);
        var due = task.getCompletionDeadline();
        plan(op.getId());
        clock.set(LocalDateTime.of(2026, 12, 11, 8, 0));
        plan(op.getId());
        var saved = row(task.getId());
        assertEquals(120, saved.getRemainingWorkMinutes());
        assertEquals(start, saved.getStartTime());
        assertEquals(due, saved.getCompletionDeadline());
        assertEquals(LocalDateTime.of(2026, 12, 11, 8, 0), saved.getScheduledStart());
        assertEquals(LocalDateTime.of(2026, 12, 11, 10, 0), saved.getScheduledEnd());
        plan(op.getId());
        assertEquals(120, row(task.getId()).getRemainingWorkMinutes());
    }
    @Test
    void exhaustedBudgetReservesConfiguredDefaultAgain() {
        settings.setPlanningOptions(40, 5, false);
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        plan(op.getId());
        clock.set(LocalDateTime.of(2026, 12, 11, 8, 0));
        plan(op.getId());
        assertEquals(40, row(task.getId()).getRemainingWorkMinutes());
        assertEquals(LocalDateTime.of(2026, 12, 11, 8, 40), row(task.getId()).getScheduledEnd());
    }
    @Test
    void carriedTaskMovesFollowersAndHigherPriorityWinsOrder() {
        var op = user(User.Role.OPERATOR);
        var old = assigned(op, LocalDateTime.of(2026, 12, 9, 15, 0), 180, 3);
        var next = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 3);
        plan(op.getId());
        assertEquals(LocalDateTime.of(2026, 12, 10, 8, 0), row(old.getId()).getScheduledStart());
        assertEquals(LocalDateTime.of(2026, 12, 10, 10, 0), row(next.getId()).getScheduledStart());
        var high = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 5);
        plan(op.getId());
        assertEquals(LocalDateTime.of(2026, 12, 10, 8, 0), row(high.getId()).getScheduledStart());
    }
    @Test
    void halfDayAndConfirmedShiftSetCapacity() {
        var op = user(User.Role.OPERATOR);
        op.setWorkSchedule(true, LocalTime.of(8, 0), LocalTime.of(12, 0));
        users.save(op);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 11, 0), 180, 4);
        plan(op.getId());
        assertEquals(LocalDateTime.of(2026, 12, 10, 12, 0), row(task.getId()).getScheduledEnd());
        clock.set(LocalDateTime.of(2026, 12, 11, 8, 0));
        plan(op.getId());
        assertEquals(120, row(task.getId()).getRemainingWorkMinutes());
        shift(op, LocalDate.of(2026, 12, 12), OperatorShift.Status.PRESENT, LocalTime.of(10, 0),
            LocalTime.of(14, 0));
        assertEquals(
            LocalDateTime.of(2026, 12, 12, 10, 0), calendar.window(op, LocalDate.of(2026, 12, 12)).start());
    }
    @Test
    void halfDayCompletionOutsideProfileIsMarkedWithoutBlocking() {
        var op = user(User.Role.OPERATOR);
        op.setWorkSchedule(true, LocalTime.of(8, 0), LocalTime.of(12, 0));
        users.save(op);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        completions.record(task, LocalDateTime.of(2026, 12, 10, 13, 0));
        assertTrue(task.getCompletedOutsideShift());
    }
    @Test
    void prioritySixAndSevenNeverChangeOriginalStartDuringAutomaticPlanning() {
        var op = user(User.Role.OPERATOR);
        var start = LocalDateTime.of(2026, 12, 9, 9, 0);
        var fixed = assigned(op, start, 60, 7);
        var other = assigned(op, start.plusHours(1), 30, 6);
        plan(op.getId());
        assertEquals(start, row(fixed.getId()).getStartTime());
        assertEquals(LocalDateTime.of(2026, 12, 10, 9, 0), row(fixed.getId()).getScheduledStart());
        assertEquals(start.plusHours(1), row(other.getId()).getStartTime());
    }
    @Test
    void fixedConflictsStayAssignedAndVisibleInPlacementQueue() {
        var op = user(User.Role.OPERATOR);
        var first = assigned(op, LocalDateTime.of(2026, 12, 10, 9, 0), 120, 7);
        var second = assigned(op, LocalDateTime.of(2026, 12, 10, 10, 0), 120, 6);
        plan(op.getId());
        assertEquals(TaskStatus.ASSIGNED, row(second.getId()).getStatus());
        assertNotNull(row(second.getId()).getPlanningConflict());
        assertTrue(queue.conflictsFor(op).stream().anyMatch(task -> task.getId().equals(second.getId())));
        assertEquals(2, tasks.findAllByOperatorIdAndStatus(op.getId(), TaskStatus.ASSIGNED).size());
    }
    @Test
    void activeCalendarDoesNotRepeatAcrossFifteenDays() throws Exception {
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        var data = week(op, LocalDate.of(2026, 12, 10));
        assertEquals(1,
            data.values()
                .stream()
                .flatMap(List::stream)
                .filter(entry -> entry.id().equals(task.getId()))
                .count());
        assertEquals(0, data.get(LocalDate.of(2026, 12, 9)).size());
        assertEquals(0, data.get(LocalDate.of(2026, 12, 11)).size());
        clock.set(LocalDateTime.of(2026, 12, 11, 8, 0));
        data = week(op, LocalDate.of(2026, 12, 11));
        assertTrue(data.get(LocalDate.of(2026, 12, 10)).isEmpty());
        assertEquals(1, data.get(LocalDate.of(2026, 12, 11)).size());
    }
    @Test
    void startedDayRemainsHistoryWhileTomorrowHasOneActiveCard() throws Exception {
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        planning.startedToday(task.getId(), op);
        planning.startedToday(task.getId(), op);
        assertEquals(1, work.findAllByTaskIdIn(List.of(task.getId())).size());
        clock.set(LocalDateTime.of(2026, 12, 11, 9, 0));
        var data = week(op, LocalDate.of(2026, 12, 11));
        assertTrue(data.get(LocalDate.of(2026, 12, 10)).getFirst().history());
        assertFalse(data.get(LocalDate.of(2026, 12, 11)).getFirst().history());
        clock.set(LocalDateTime.of(2026, 12, 12, 9, 0));
        data = week(op, LocalDate.of(2026, 12, 12));
        assertTrue(data.get(LocalDate.of(2026, 12, 11)).isEmpty());
        assertEquals(1, tasks.findAllByOperatorIdAndStatus(op.getId(), TaskStatus.ASSIGNED).size());
    }
    @Test
    void startedHistorySurvivesDeletionWithoutExposingCardLink() throws Exception {
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        planning.startedToday(task.getId(), op);
        tx(() -> {
            tasks.findById(task.getId()).orElseThrow().setDeleted(true);
            return null;
        });
        clock.set(LocalDateTime.of(2026, 12, 11, 9, 0));
        var data = week(op, LocalDate.of(2026, 12, 11));
        var entry = data.get(LocalDate.of(2026, 12, 10)).getFirst();
        assertTrue(entry.history());
        assertFalse(entry.canOpen());
        assertEquals(task.getTitle(), entry.title());
    }
    @Test
    void startMarkRequiresExecutorAndCsrfAndMonthExportUsesHistory() throws Exception {
        var op = user(User.Role.OPERATOR);
        var outsider = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> planning.startedToday(task.getId(), outsider));
        mvc.perform(post("/schedule/" + task.getId() + "/start-today").session(auth(op)))
            .andExpect(status().isForbidden());
        planning.startedToday(task.getId(), op);
        clock.set(LocalDateTime.of(2026, 12, 11, 9, 0));
        var bytes =
            mvc.perform(get("/schedule/calendar/month/export").param("date", "2026-12-11").session(auth(op)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsByteArray();
        try (var workbook =
                 new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))) {
            var text = new StringBuilder();
            for (var excelRow : workbook.getSheetAt(0))
                for (var cell : excelRow) text.append(cell.toString());
            assertTrue(text.toString().contains("история начала"));
        }
    }
    @Test
    void completedTaskCanCloseBeforeDeadlineAndAppearsOnCompletionDay() throws Exception {
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        var due = task.getCompletionDeadline();
        schedule.completeTask(task.getId(), op.getId());
        assertEquals(TaskStatus.DONE, row(task.getId()).getStatus());
        assertEquals(due, row(task.getId()).getCompletionDeadline());
        assertEquals(0, row(task.getId()).getRemainingWorkMinutes());
        var data = week(op, LocalDate.of(2026, 12, 10));
        assertTrue(data.get(LocalDate.of(2026, 12, 10)).getFirst().done());
    }
    @Test
    void deadlineRemainsOverdueAfterMultipleCarryovers() {
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 9, 8, 0), 30, 3);
        var due = LocalDateTime.of(2026, 12, 9, 9, 0);
        tx(() -> {
            tasks.findById(task.getId()).orElseThrow().setCompletionDueAt(due);
            return null;
        });
        plan(op.getId());
        clock.set(LocalDateTime.of(2026, 12, 14, 10, 0));
        plan(op.getId());
        assertEquals(due, row(task.getId()).getCompletionDeadline());
    }
    @Test
    void returnRequestDoesNotChangeAbsenceUntilAdminApproves() {
        var op = user(User.Role.OPERATOR);
        var admin = user(User.Role.ADMIN);
        var day = LocalDate.of(2026, 12, 10);
        for (int i = -1; i <= 3; i++) shift(op, day.plusDays(i), OperatorShift.Status.VACATION, null, null);
        var request = returns.request(op.getId(), op, day, LocalTime.of(9, 0), LocalTime.of(13, 0), false);
        assertEquals(OperatorShift.Status.VACATION,
            shifts.findByOperatorIdAndWorkDate(op.getId(), day).orElseThrow().getStatus());
        returns.decide(
            request.getId(), admin, true, day, LocalTime.of(9, 0), LocalTime.of(13, 0), "Выход согласован");
        assertEquals(OperatorShift.Status.PRESENT,
            shifts.findByOperatorIdAndWorkDate(op.getId(), day).orElseThrow().getStatus());
        assertTrue(shifts.findByOperatorIdAndWorkDate(op.getId(), day.plusDays(1)).isEmpty());
        assertEquals(OperatorShift.Status.VACATION,
            shifts.findByOperatorIdAndWorkDate(op.getId(), day.minusDays(1)).orElseThrow().getStatus());
    }
    @Test
    void rejectionAndDuplicateDecisionKeepAttendanceUnchanged() {
        var op = user(User.Role.OPERATOR);
        var admin = user(User.Role.ADMIN);
        var day = LocalDate.of(2026, 12, 10);
        shift(op, day, OperatorShift.Status.SICK, null, null);
        var request = returns.request(op.getId(), op, day, LocalTime.of(8, 0), LocalTime.of(12, 0), false);
        assertThrows(IllegalArgumentException.class,
            () -> returns.request(op.getId(), op, day, LocalTime.of(8, 0), LocalTime.of(12, 0), false));
        returns.decide(request.getId(), admin, false, day, LocalTime.of(8, 0), LocalTime.of(12, 0),
            "Пока не подтверждено");
        assertEquals(OperatorShift.Status.SICK,
            shifts.findByOperatorIdAndWorkDate(op.getId(), day).orElseThrow().getStatus());
        assertThrows(IllegalArgumentException.class,
            ()
                -> returns.decide(
                    request.getId(), admin, true, day, LocalTime.of(8, 0), LocalTime.of(12, 0), "Повтор"));
    }
    @Test
    void operatorCannotConfirmOwnReturnOrRequestForSomeoneElse() {
        var op = user(User.Role.OPERATOR);
        var other = user(User.Role.OPERATOR);
        var day = LocalDate.of(2026, 12, 10);
        shift(op, day, OperatorShift.Status.SICK, null, null);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> returns.request(op.getId(), other, day, LocalTime.of(8, 0), LocalTime.of(12, 0), false));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> returns.request(op.getId(), op, day, LocalTime.of(8, 0), LocalTime.of(12, 0), true));
        assertTrue(returns.own(op.getId()).isEmpty());
    }
    @Test
    void adminCanDirectlyReturnWithoutRestoringReleasedTasks() {
        var op = user(User.Role.OPERATOR);
        var admin = user(User.Role.ADMIN);
        var day = LocalDate.of(2026, 12, 10);
        shift(op, day, OperatorShift.Status.SICK, null, null);
        var request = request();
        var author = user(User.Role.USER);
        var pool = creation.create(request, TaskType.URGENT, author);
        returns.request(op.getId(), admin, day, LocalTime.of(8, 0), LocalTime.of(12, 0), true);
        assertEquals(TaskStatus.UNASSIGNED, row(pool.getId()).getStatus());
        assertEquals(OperatorShift.Status.PRESENT,
            shifts.findByOperatorIdAndWorkDate(op.getId(), day).orElseThrow().getStatus());
    }
    @Test
    void absenceReturnFormsAreAccessibleAndProtected() throws Exception {
        var op = user(User.Role.OPERATOR);
        shift(op, LocalDate.now(clock), OperatorShift.Status.SICK, null, null);
        var admin = user(User.Role.ADMIN);
        mvc.perform(get("/my-shifts").session(auth(op)))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Запросить досрочный выход")));
        mvc.perform(get("/admin/shifts").session(auth(admin)).param("operatorId", op.getId().toString()))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("Оформить досрочный выход")));
        mvc.perform(post("/my-shifts/return")
                        .session(auth(op))
                        .param("workDate", "2026-12-10")
                        .param("start", "08:00")
                        .param("end", "12:00"))
            .andExpect(status().isForbidden());
    }
    private SupportTask done(User op, LocalDateTime due, LocalDateTime finished) {
        var task = assigned(op, due.minusHours(1), 30, 5);
        tx(() -> {
            var saved = tasks.findById(task.getId()).orElseThrow();
            saved.setStatus(TaskStatus.DONE);
            saved.setCompletedAt(finished);
            return null;
        });
        periods.save(
            new TaskWorkPeriod(task.getId(), op.getId(), due.minusHours(1), due, finished, true, 5, 5));
        return row(task.getId());
    }
    @Test
    void qualityZeroIsImmediateAndConfigurableWaitingIsReal() {
        var op = user(User.Role.OPERATOR);
        op.setMaxPriority(5);
        users.save(op);
        var date = LocalDate.of(2026, 12, 9);
        shift(op, date, OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        var task = done(op, date.atTime(10, 0), date.atTime(9, 30));
        var completed = List.of(task);
        assertNull(scores.compute(op.getId(), completed).details().getFirst().qualityScore());
        settings.setPlanningOptions(30, 0, false);
        assertEquals(1.0, scores.compute(op.getId(), completed).details().getFirst().qualityScore());
        adjustments.refresh(op.getId());
        assertEquals(.02, adjustments.summarize(op.getId(), scores.compute(op.getId(), completed)).applied());
    }
    @Test
    void pendingReviewPreventsAutomaticQualityEvenWithZeroWait() {
        var op = user(User.Role.OPERATOR);
        var date = LocalDate.of(2026, 12, 9);
        shift(op, date, OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        var task = done(op, date.atTime(10, 0), date.atTime(9, 30));
        reviews.save(new TaskQualityReview(task.getId(), "author", date.atTime(11, 0), "Проверить"));
        settings.setPlanningOptions(30, 0, false);
        var detail = scores.compute(op.getId(), List.of(task)).details().getFirst();
        assertNull(detail.qualityScore());
        assertEquals("",
            adjustments.bonusExplanation(
                detail, adjustments.summarize(op.getId(), scores.compute(op.getId(), List.of(task)))));
    }
    @Test
    void halfDayOverdueCountsOnlyItsWorkingHoursAndLongLatenessLowersScore() {
        var op = user(User.Role.OPERATOR);
        var date = LocalDate.of(2026, 12, 9);
        shift(op, date, OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(12, 0));
        var task = done(op, date.atTime(11, 0), date.atTime(14, 0));
        assertEquals(1.0, scores.compute(op.getId(), List.of(task)).details().getFirst().workingHoursLate());
        assertTrue(PerformanceScore.deadlineScore(8) > PerformanceScore.deadlineScore(40));
        assertTrue(PerformanceScore.deadlineScore(40) > PerformanceScore.deadlineScore(160));
    }
    @Test
    void rankingIsAdminControlledAndTiesHaveSamePlace() throws Exception {
        var admin = user(User.Role.ADMIN);
        var first = user(User.Role.OPERATOR);
        var second = user(User.Role.OPERATOR);
        mvc.perform(get("/performance/ranking").session(auth(first))).andExpect(status().isForbidden());
        var result = mvc.perform(get("/performance/ranking").session(auth(admin)))
                         .andExpect(status().isOk())
                         .andReturn();
        @SuppressWarnings("unchecked")
        var rows =
            (List<PerformanceController.RankingRow>) result.getModelAndView().getModel().get("ranking");
        var one =
            rows.stream().filter(row -> row.username().equals(first.getUsername())).findFirst().orElseThrow();
        var two = rows.stream()
                      .filter(row -> row.username().equals(second.getUsername()))
                      .findFirst()
                      .orElseThrow();
        assertEquals(one.place(), two.place());
        settings.setPlanningOptions(30, 5, true);
        mvc.perform(get("/performance/ranking").session(auth(first)))
            .andExpect(status().isOk())
            .andExpect(content().string(not(containsString("/performance/" + second.getId()))));
        mvc.perform(get("/performance/ranking").session(auth(user(User.Role.USER))))
            .andExpect(status().isForbidden());
    }
    @Test
    void queuedTasksParticipateInManualDuplicateCheck() {
        var admin = user(User.Role.ADMIN);
        var author = user(User.Role.USER);
        var first = new SupportTask("Broken PC", TaskType.PLANNED, LocalDateTime.of(2026, 12, 10, 10, 0), 30);
        first.setDepartment("Отдел   123");
        first.setCreatedBy(author);
        first.setStatus(TaskStatus.PLACEMENT_PENDING);
        tasks.save(first);
        var second = new SupportTask("Same PC", TaskType.PLANNED, first.getStartTime(), 30);
        second.setDepartment("отдел 123");
        second.setCreatedBy(author);
        second.setStatus(TaskStatus.UNASSIGNED);
        tasks.save(second);
        assertTrue(
            duplicates.candidates(first).stream().anyMatch(task -> task.getId().equals(second.getId())));
        duplicates.link(first.getId(), second.getId(), admin.getId(), "Одна поломка");
        assertEquals(TaskStatus.DUPLICATE, row(first.getId()).getStatus());
        assertTrue(queue.tasksFor(author).stream().noneMatch(task -> task.getId().equals(first.getId())));
    }
    @Test
    void duplicateReviewIsAdminOnlyAndDoesNotConfirmAnythingAutomatically() throws Exception {
        mvc.perform(get("/admin/duplicates").session(auth(user(User.Role.ADMIN)))).andExpect(status().isOk());
        mvc.perform(get("/admin/duplicates").session(auth(user(User.Role.OPERATOR))))
            .andExpect(status().isForbidden());
    }
    @Test
    void invalidTimingEditRollsBackOtherFields() {
        var author = user(User.Role.USER);
        var request = request();
        var task = creation.create(request, TaskType.PLANNED, author);
        assertThrows(IllegalArgumentException.class,
            ()
                -> schedule.updateTask(task.getId(), "Should not survive", 30, null, task.getStartTime(),
                    "118", 0, null, null, author.getId(), "", -1, task.getCompletionDeadline()));
        assertEquals(request.getTitle(), row(task.getId()).getTitle());
    }
    @Test
    void timingAndShiftSettingsWorkThroughForms() throws Exception {
        var admin = user(User.Role.ADMIN);
        var op = user(User.Role.OPERATOR);
        var adminSession = auth(admin);
        var token = csrf(adminSession, "/admin/settings");
        mvc.perform(post("/admin/settings/planning")
                        .session(adminSession)
                        .param(token.getParameterName(), token.getToken())
                        .param("defaultWorkMinutes", "45")
                        .param("qualityWaitDays", "0")
                        .param("rankingVisible", "true"))
            .andExpect(status().is3xxRedirection());
        assertEquals(45, settings.getDefaultWorkMinutes());
        assertEquals(0, settings.getQualityWaitDays());
        assertTrue(settings.isOperatorRankingVisible());
        mvc.perform(post("/admin/users/" + op.getId() + "/work-schedule")
                        .session(adminSession)
                        .param(token.getParameterName(), token.getToken())
                        .param("partTime", "true")
                        .param("start", "09:00")
                        .param("end", "13:00"))
            .andExpect(status().is3xxRedirection());
        assertEquals(LocalTime.of(13, 0), users.findById(op.getId()).orElseThrow().getWorkEndsAt());
    }
    @Test
    void absenceReturnPostUsesIsoDateAndDoesNotConfirmItself() throws Exception {
        var op = user(User.Role.OPERATOR);
        shift(op, LocalDate.of(2026, 12, 10), OperatorShift.Status.VACATION, null, null);
        var session = auth(op);
        var token = csrf(session, "/my-shifts");
        mvc.perform(post("/my-shifts/return")
                        .session(session)
                        .param(token.getParameterName(), token.getToken())
                        .param("workDate", "2026-12-10")
                        .param("start", "08:00")
                        .param("end", "12:00"))
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attribute("importMessage", "Запрос отправлен администратору"));
        assertEquals(AbsenceReturnRequest.State.PENDING, returns.own(op.getId()).getFirst().getState());
        var pending = returns.own(op.getId()).getFirst();
        var adminSession = auth(user(User.Role.ADMIN));
        var adminToken = csrf(adminSession, "/admin/shifts?operatorId=" + op.getId());
        mvc.perform(post("/admin/shifts/returns/" + pending.getId())
                        .session(adminSession)
                        .param(adminToken.getParameterName(), adminToken.getToken())
                        .param("operatorId", op.getId().toString())
                        .param("approve", "true")
                        .param("workDate", "2026-12-10")
                        .param("start", "08:00")
                        .param("end", "12:00")
                        .param("reason", "Выход согласован"))
            .andExpect(redirectedUrl("/admin/shifts?operatorId=" + op.getId()));
    }
    @Test
    void missingStartAndMissingOperatorAppearAsPlanningConflicts() {
        var op = user(User.Role.OPERATOR);
        var admin = user(User.Role.ADMIN);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        tx(() -> {
            row(task.getId()).setStartTime(null);
            return null;
        });
        plan(op.getId());
        assertTrue(queue.conflictsFor(op).stream().anyMatch(found -> found.getId().equals(task.getId())));
        tx(() -> {
            row(task.getId()).setOperator(null);
            return null;
        });
        assertTrue(queue.conflictsFor(admin).stream().anyMatch(found -> found.getId().equals(task.getId())));
    }
    @Test
    void activeDeadlineRevisionUpdatesOnlyCurrentResponsibilityPeriod() {
        var author = user(User.Role.ADMIN);
        var op = user(User.Role.OPERATOR);
        var request = request();
        request.setAddressedToId(op.getId());
        var task = creation.create(request, TaskType.PLANNED, author);
        var due = task.getCompletionDeadline().plusHours(2);
        schedule.updateTask(task.getId(), task.getTitle(), task.getDurationMinutes(),
            task.getDurationMonths(), task.getStartTime(), "118", 0, null, null, author.getId(),
            "Уточнён срок", 30, due);
        assertEquals(periods.findByTaskIdAndEndedAtIsNull(task.getId()).orElseThrow().getPersonalDueAt(),
            periods.findByTaskIdAndEndedAtIsNull(task.getId()).orElseThrow().getDueAt());
    }
    @Test
    void concurrentStartsAndCarryoverUseOneMarkPerTask() throws Exception {
        var op = user(User.Role.OPERATOR);
        var first = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        var second = assigned(op, LocalDateTime.of(2026, 12, 10, 9, 0), 30, 2);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(3);
        var begin = new java.util.concurrent.CountDownLatch(1);
        try {
            var one = pool.submit(() -> {
                begin.await();
                planning.startedToday(first.getId(), op);
                return true;
            });
            var two = pool.submit(() -> {
                begin.await();
                planning.startedToday(second.getId(), op);
                return true;
            });
            var three = pool.submit(() -> {
                begin.await();
                carryover.carryOver();
                return true;
            });
            begin.countDown();
            assertTrue(one.get(30, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(two.get(30, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(three.get(30, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, work.findAllByTaskIdIn(List.of(first.getId(), second.getId())).size());
        } finally {
            pool.shutdownNow();
        }
    }
    @Test
    void administratorCanRecoverOrphanWithoutAutomaticAssignment() {
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 8, 0), 30, 2);
        var due = task.getCompletionDeadline();
        tx(() -> {
            row(task.getId()).setOperator(null);
            return null;
        });
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> schedule.recoverOrphanToPool(task.getId(), op));
        schedule.recoverOrphanToPool(task.getId(), user(User.Role.ADMIN));
        assertEquals(TaskStatus.UNASSIGNED, row(task.getId()).getStatus());
        assertNull(row(task.getId()).getOperator());
        assertEquals(due, row(task.getId()).getCompletionDeadline());
    }
    @Test
    void explicitStartAfterShiftStaysInCurrentDay() throws Exception {
        clock.set(LocalDateTime.of(2026, 12, 10, 18, 0));
        var op = user(User.Role.OPERATOR);
        var task = assigned(op, LocalDateTime.of(2026, 12, 10, 18, 0), 120, 2);
        plan(op.getId());
        assertNotNull(row(task.getId()).getPlanningConflict());
        planning.startedToday(task.getId(), op);
        assertEquals(LocalDate.of(2026, 12, 10), row(task.getId()).getScheduledDay());
        assertEquals(LocalDateTime.of(2026, 12, 10, 18, 0), row(task.getId()).getScheduledStart());
        assertEquals(1, week(op, LocalDate.of(2026, 12, 10)).get(LocalDate.of(2026, 12, 10)).size());
    }
    @Test
    void hoursRemainHoursInCardAndEditForm() throws Exception {
        var author = user(User.Role.USER);
        var request = request();
        request.setDurationMinutes(24);
        request.setDurationUnit(RecurrenceUnit.HOUR);
        var task = creation.create(request, TaskType.PLANNED, author);
        assertEquals("24 ч", task.getDurationLabel());
        assertEquals(LocalDateTime.now(clock).plusHours(24), task.getCompletionDeadline());
        var result = mvc.perform(get("/schedule/" + task.getId() + "/edit").session(auth(author)))
                         .andExpect(status().isOk())
                         .andReturn();
        var form = (TaskRequest) result.getModelAndView().getModel().get("editRequest");
        assertEquals(RecurrenceUnit.HOUR, form.getDurationUnit());
        assertEquals(24, form.getDurationMinutes());
    }
    @Test
    void monthRecurrenceKeepsEstimateAndCreatesOnlyOneActiveInstance() {
        var author = user(User.Role.USER);
        var op = user(User.Role.OPERATOR);
        var request = request();
        request.setRecurring(true);
        request.setAddressedToId(op.getId());
        request.setDurationUnit(RecurrenceUnit.DAY);
        request.setDurationMinutes(15);
        request.setEstimatedWorkMinutes(120);
        submission.create(request, TaskType.PLANNED, author);
        var task = tasks.findAllByOperatorIdAndStatus(op.getId(), TaskStatus.ASSIGNED).getFirst();
        assertEquals(120, task.getEstimatedWorkMinutes());
        assertEquals(LocalDateTime.of(2026, 12, 24, 16, 0), task.getCompletionDeadline());
    }
}
