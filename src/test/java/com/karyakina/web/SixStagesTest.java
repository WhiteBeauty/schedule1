package com.karyakina.web;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.karyakina.domain.*;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.time.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Реальные независимые транзакции: вложения черновика переживают откат создания. */
@SpringBootTest
@AutoConfigureMockMvc
class SixStagesTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired SupportTaskRepository tasks;
    @Autowired TaskAttachmentRepository attachments;
    @Autowired TaskAttachmentService files;
    @Autowired WebTaskSubmissionService submission;
    @Autowired RecurringPlacementService recurring;
    @Autowired ScheduleService schedule;
    @Autowired PriorityPromotionService promotions;
    @Autowired PriorityPromotionRepository promotionHistory;
    @Autowired OperatorShiftRepository shifts;
    @Autowired TaskWorkPeriodRepository periods;
    @Autowired TaskQualityReviewRepository reviews;
    @Autowired TaskHistoryService history;
    @Autowired PlatformTransactionManager transactions;
    @Autowired Clock clock;
    private User user(User.Role role) {
        return users.save(new User("six_" + UUID.randomUUID(), "unused", role));
    }
    private TaskRequest request() {
        var request = new TaskRequest();
        request.setTitle("six_" + UUID.randomUUID());
        request.setDepartment("123");
        return request;
    }
    private byte[] image() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(3, 3, BufferedImage.TYPE_INT_RGB), "PNG", bytes);
        return bytes.toByteArray();
    }
    private MockMultipartFile png() throws Exception {
        return new MockMultipartFile("attachments", "photo.png", "image/png", image());
    }
    private MockMultipartFile pdf() {
        return new MockMultipartFile(
            "attachments", "report.pdf", "application/pdf", "%PDF-1.4\n%%EOF".getBytes());
    }
    private SupportTask created(TaskRequest request, User author) {
        return tasks.findAll()
            .stream()
            .filter(task -> task.getTitle().equals(request.getTitle()))
            .findFirst()
            .orElseThrow();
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
            .andReturn()
            .getRequest()
            .getAttribute("_csrf");
    }
    @Test
    void operatorCannotCreateRecurringTaskOrStageFilesThroughSubmissionService() throws Exception {
        var operator=user(User.Role.OPERATOR);
        var request=request();request.setRecurring(true);request.setAddressedToId(operator.getId());request.setAttachments(List.of(png()));
        assertThrows(IllegalArgumentException.class,()->submission.create(request,TaskType.PLANNED,operator));
        assertTrue(request.getAttachmentIds().isEmpty());
    }
    @Test
    void imagesAndPdfAreBoundAtomicallyAndDownloadWithCorrectHeaders() throws Exception {
        var author = user(User.Role.USER);
        var request = request();
        request.setAttachments(List.of(png(), pdf()));
        submission.create(request, TaskType.PLANNED, author);
        var task = created(request, author);
        var stored = files.forTask(task, author);
        assertEquals(2, stored.size());
        var photo = stored.stream().filter(TaskAttachment::isImage).findFirst().orElseThrow();
        mvc.perform(get("/schedule/" + task.getId() + "/attachments/" + photo.getId())
                        .param("inline", "true")
                        .session(session(author)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "image/png"))
            .andExpect(header().string("Content-Disposition", containsString("inline")))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(content().bytes(image()));
        var document = stored.stream().filter(file -> !file.isImage()).findFirst().orElseThrow();
        mvc.perform(get("/schedule/" + task.getId() + "/attachments/" + document.getId())
                        .param("inline", "true")
                        .session(session(author)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", containsString("attachment")));
        mvc.perform(get("/schedule/" + task.getId() + "/edit").session(session(author)))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("photo.png")))
            .andExpect(content().string(containsString("report.pdf")));
    }
    @Test
    void draftSurvivesFailedCreationAndCanBeRetriedWithoutReselectingFile() throws Exception {
        var author = user(User.Role.USER);
        var request = request();
        String title = request.getTitle();
        request.setTitle("");
        request.setAttachments(List.of(png()));
        assertThrows(
            IllegalArgumentException.class, () -> submission.create(request, TaskType.URGENT, author));
        assertEquals(1, request.getAttachmentIds().size());
        String id = request.getAttachmentIds().getFirst();
        assertTrue(attachments.findById(id).orElseThrow().isDraft());
        assertTrue(request.getAttachments().isEmpty());
        request.setTitle(title);
        submission.create(request, TaskType.URGENT, author);
        var task = created(request, author);
        assertEquals(id, files.forTask(task, author).getFirst().getId());
    }
    @Test
    void disguisedHtmlSvgAndCorruptPhotosAreRejectedWithoutCreatingTask() {
        var author = user(User.Role.USER);
        for (String data : List.of("<script>alert(1)</script>", "<svg></svg>", "bad photo")) {
            var request = request();
            request.setAttachments(
                List.of(new MockMultipartFile("attachments", "photo.png", "image/png", data.getBytes())));
            assertThrows(
                IllegalArgumentException.class, () -> submission.create(request, TaskType.PLANNED, author));
            assertTrue(request.getAttachmentIds().isEmpty());
        }
    }
    @Test
    void sizeCountAndCombinedSizeAreCheckedBeforePersistence() throws Exception {
        var author = user(User.Role.USER);
        var request = request();
        request.setAttachments(List.of(new MockMultipartFile("attachments", "huge.pdf", "application/pdf",
            new byte[(int) TaskAttachmentService.FILE_LIMIT + 1])));
        assertThrows(IllegalArgumentException.class, () -> files.stage(request, author));
        request.setAttachments(Collections.nCopies(11, pdf()));
        assertThrows(IllegalArgumentException.class, () -> files.stage(request, author));
        byte[] content = new byte[8 * 1024 * 1024];
        System.arraycopy("%PDF-1.4".getBytes(), 0, content, 0, 8);
        System.arraycopy("%%EOF".getBytes(), 0, content, content.length - 5, 5);
        request.setAttachments(Collections.nCopies(
            3, new MockMultipartFile("attachments", "large.pdf", "application/pdf", content)));
        assertThrows(IllegalArgumentException.class, () -> files.stage(request, author));
        assertTrue(request.getAttachmentIds().isEmpty());
    }
    @Test
    void foreignDraftTokenCannotBeUsedAndFileCannotBeReadThroughAnotherTask() throws Exception {
        var author = user(User.Role.USER);
        var other = user(User.Role.USER);
        var request = request();
        request.setAttachments(List.of(png()));
        files.stage(request, author);
        var stolen = request();
        stolen.setAttachmentIds(request.getAttachmentIds());
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> submission.create(stolen, TaskType.PLANNED, other));
        submission.create(request, TaskType.PLANNED, author);
        var first = created(request, author);
        var secondRequest = request();
        submission.create(secondRequest, TaskType.PLANNED, author);
        var second = created(secondRequest, author);
        mvc.perform(
               get("/schedule/" + second.getId() + "/attachments/" + request.getAttachmentIds().getFirst())
                   .session(session(author)))
            .andExpect(status().isNotFound());
        var operator = user(User.Role.OPERATOR);
        operator.setMaxPriority(0);
        users.save(operator);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var task = tasks.findById(first.getId()).orElseThrow();
            task.setPriority(7);
        });
        mvc.perform(
               get("/schedule/" + first.getId() + "/attachments/" + request.getAttachmentIds().getFirst())
                   .session(session(operator)))
            .andExpect(status().isForbidden());
    }
    @Test
    void privateTaskFilesRequireCurrentTaskAccessAndDeletedTaskDisappears() throws Exception {
        var author = user(User.Role.USER);
        var operator = user(User.Role.OPERATOR);
        var outsider = user(User.Role.USER);
        var request = request();
        request.setAddressedToId(operator.getId());
        request.setAttachments(List.of(pdf()));
        submission.create(request, TaskType.PLANNED, author);
        var task = created(request, author);
        String url = "/schedule/" + task.getId() + "/attachments/" + request.getAttachmentIds().getFirst();
        mvc.perform(get(url).session(session(outsider))).andExpect(status().isForbidden());
        mvc.perform(get(url).session(session(operator))).andExpect(status().isOk());
        new TransactionTemplate(transactions)
            .executeWithoutResult(tx -> tasks.findById(task.getId()).orElseThrow().setDeleted(true));
        assertTrue(tasks.findById(task.getId()).isEmpty());
        mvc.perform(get(url).session(session(author))).andExpect(status().isNotFound());
    }
    @Test
    void recurringInstancesShareTemplateFilesWithoutDuplicatingBytes() throws Exception {
        var author = user(User.Role.USER);
        var operator = user(User.Role.OPERATOR);
        var request = request();
        request.setAddressedToId(operator.getId());
        request.setRecurring(true);
        request.setRecurrenceUnit(RecurrenceUnit.MINUTE);
        request.setAttachments(List.of(png()));
        submission.create(request, TaskType.PLANNED, author);
        var first = created(request, author);
        String id = files.forTask(first, author).getFirst().getId();
        Long definitionId = first.getRecurringDefinitionId();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var task = tasks.findById(first.getId()).orElseThrow();
            task.setStatus(TaskStatus.DONE);
            task.setCompletedAt(LocalDateTime.now(clock));
        });
        recurring.placeDueRecurringTasks(LocalDateTime.now(clock).plusMinutes(3), author.getId());
        var instances = tasks.findAll()
                            .stream()
                            .filter(task -> definitionId.equals(task.getRecurringDefinitionId()))
                            .toList();
        assertEquals(2, instances.size());
        for (var task : instances) assertEquals(id, files.forTask(task, author).getFirst().getId());
        assertNull(attachments.findById(id).orElseThrow().getTaskId());
    }
    @Test
    void expiredDraftCleanupPreservesAttachedFiles() throws Exception {
        var author = user(User.Role.USER);
        var request = request();
        request.setAttachments(List.of(pdf()));
        submission.create(request, TaskType.URGENT, author);
        String attached = request.getAttachmentIds().getFirst();
        var expired = attachments.save(new TaskAttachment(UUID.randomUUID().toString(), author.getId(),
            "expired.pdf", "application/pdf", pdf().getBytes(), LocalDateTime.now(clock).minusDays(1)));
        new TransactionTemplate(transactions)
            .executeWithoutResult(tx -> attachments.deleteExpiredDrafts(LocalDateTime.now(clock)));
        assertTrue(attachments.findById(expired.getId()).isEmpty());
        assertTrue(attachments.findById(attached).isPresent());
    }
    @Test
    void multipartPostKeepsDraftAndDuplicateSuccessfulSubmissionDoesNotDuplicateFiles() throws Exception {
        var author = user(User.Role.USER);
        var auth = session(author);
        var token = csrf(auth, "/my-tasks");
        String id = UUID.randomUUID().toString(), title = "post_" + UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/my-tasks/urgent")
                            .file(png())
                            .session(auth)
                            .param(token.getParameterName(), token.getToken())
                            .param("title", title)
                            .param("department", "123")
                            .param("requestId", id))
                .andExpect(status().is3xxRedirection());
            mvc.perform(get("/my-tasks").session(auth)).andExpect(status().isOk());
        }
        var matches = tasks.findAll().stream().filter(task -> title.equals(task.getTitle())).toList();
        assertEquals(1, matches.size());
        assertEquals(1, files.forTask(matches.getFirst(), author).size());
        mvc.perform(multipart("/my-tasks/planned")
                        .file(png())
                        .session(auth)
                        .param(token.getParameterName(), token.getToken())
                        .param("department", "123")
                        .param("title", ""))
            .andExpect(flash().attributeExists("plannedRequest"));
        mvc.perform(get("/my-tasks").session(auth))
            .andExpect(content().string(containsString("name=\"attachmentIds\"")));
        mvc.perform(multipart("/my-tasks/urgent")
                        .file(png())
                        .session(auth)
                        .param("title", "csrf")
                        .param("department", "123"))
            .andExpect(status().isForbidden());
    }
    @Test
    void optionalCommentIsSavedEscapedAndCannotBeAddedByReader() throws Exception {
        var author = user(User.Role.USER);
        var request = request();
        submission.create(request, TaskType.PLANNED, author);
        var task = created(request, author);
        schedule.updateTask(task.getId(), task.getTitle(), task.getDurationMinutes(),
            task.getDurationMonths(), task.getStartTime(), "123", 0, null, null, author.getId(),
            "<b>Причина изменения</b>");
        assertTrue(history.findForTask(task.getId())
                       .stream()
                       .anyMatch(event -> "<b>Причина изменения</b>".equals(event.getDetails())));
        assertNull(tasks.findById(task.getId()).orElseThrow().getContentEditedAt());
        mvc.perform(get("/schedule/" + task.getId() + "/edit").session(session(author)))
            .andExpect(content().string(containsString("&lt;b&gt;Причина изменения&lt;/b&gt;")));
        var outsider = user(User.Role.USER);
        assertThrows(IllegalArgumentException.class,
            ()
                -> schedule.updateTask(task.getId(), task.getTitle(), 30, null, task.getStartTime(), "123", 0,
                    null, null, outsider.getId(), "Чужая правка"));
        assertThrows(IllegalArgumentException.class,
            ()
                -> schedule.updateTask(task.getId(), task.getTitle(), 30, null, task.getStartTime(), "123", 0,
                    null, null, author.getId(), "x".repeat(2001)));
    }
    private record Eligible(User admin, User operator, List<SupportTask> work) {}
    private Eligible eligible(int count) {
        var admin = user(User.Role.ADMIN);
        var operator = user(User.Role.OPERATOR);
        operator.setMaxPriority(5);
        users.save(operator);
        var start = LocalDateTime.now(clock).minusDays(8).toLocalDate().atTime(9, 0);
        var day = new OperatorShift(operator.getId(), start.toLocalDate());
        day.update(OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
        shifts.save(day);
        var work = new ArrayList<SupportTask>();
        for (int i = 0; i < count; i++) {
            var task = new SupportTask("promotion_" + UUID.randomUUID(), TaskType.PLANNED, start, 30);
            task.setDepartment("123");
            task.setPriority(5);
            task.setOperator(operator);
            task.setStatus(TaskStatus.DONE);
            task.setCompletedAt(start.plusMinutes(20));
            tasks.save(task);
            work.add(task);
            periods.save(new TaskWorkPeriod(task.getId(), operator.getId(), start, start.plusMinutes(30),
                start.plusMinutes(20), true, 5, 5));
        }
        return new Eligible(admin, operator, work);
    }
    @Test
    void promotionRequiresAdminAndDoesNotRunBeforeConfirmation() {
        var fixture = eligible(10);
        var offer = promotions.offers()
                        .stream()
                        .filter(row -> row.operatorId().equals(fixture.operator.getId()))
                        .findFirst()
                        .orElseThrow();
        assertTrue(offer.coefficient() >= 6);
        assertEquals(5, users.findById(fixture.operator.getId()).orElseThrow().getMaxPriority());
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
            () -> promotions.approve(fixture.operator.getId(), 5, fixture.operator.getId()));
        promotions.approve(fixture.operator.getId(), 5, fixture.admin.getId());
        assertEquals(6, users.findById(fixture.operator.getId()).orElseThrow().getMaxPriority());
        assertEquals(1,
            promotionHistory.findAll()
                .stream()
                .filter(row -> row.getOperatorId().equals(fixture.operator.getId()))
                .count());
        assertThrows(IllegalArgumentException.class,
            () -> promotions.approve(fixture.operator.getId(), 5, fixture.admin.getId()));
    }
    @Test
    void concurrentConfirmationCreatesOnePromotion() throws Exception {
        var fixture=eligible(10);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var start=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<Boolean> approve=()->{
            start.await();
            try{promotions.approve(fixture.operator.getId(),5,fixture.admin.getId());return true;}
            catch(IllegalArgumentException exception){return false;}
        };
        try{
            var first=pool.submit(approve);var second=pool.submit(approve);start.countDown();
            assertNotEquals(first.get(15,java.util.concurrent.TimeUnit.SECONDS),second.get(15,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(6,users.findById(fixture.operator.getId()).orElseThrow().getMaxPriority());
            assertEquals(1,promotionHistory.findAll().stream().filter(row->row.getOperatorId().equals(fixture.operator.getId())).count());
        } finally {pool.shutdownNow();}
    }
    @Test
    void disabledOffersReworkInsufficientCountAndCeilingPreventPromotion() {
        var fixture = eligible(10);
        Long id = fixture.operator.getId();
        promotions.setDisabled(id, true, fixture.admin.getId());
        assertTrue(promotions.evaluate(users.findById(id).orElseThrow()).isEmpty());
        promotions.setDisabled(id, false, fixture.admin.getId());
        assertTrue(promotions.evaluate(users.findById(id).orElseThrow()).isPresent());
        var review = new TaskQualityReview(
            fixture.work.getFirst().getId(), "test", LocalDateTime.now(clock), "defect");
        review.setEvaluatedOperatorId(id);
        review.decide("admin", LocalDateTime.now(clock), true, "confirmed");
        reviews.save(review);
        assertTrue(promotions.evaluate(users.findById(id).orElseThrow()).isEmpty());
        var small = eligible(9);
        assertTrue(promotions.evaluate(small.operator).isEmpty());
        new TransactionTemplate(transactions)
            .executeWithoutResult(
                tx -> users.findById(small.operator.getId()).orElseThrow().setMaxPriority(7));
        assertTrue(promotions.evaluate(users.findById(small.operator.getId()).orElseThrow()).isEmpty());
    }
    @Test
    void oldSuccessOutsideLastTwentyShiftsCannotGenerateOffer() {
        var fixture = eligible(10);
        for (int i = 0; i < 20; i++) {
            var date = LocalDate.now(clock).minusDays(i + 1);
            if (shifts.findAllByOperatorIdOrderByWorkDateDesc(fixture.operator.getId())
                    .stream()
                    .anyMatch(day -> day.getWorkDate().equals(date)))
                continue;
            var day = new OperatorShift(fixture.operator.getId(), date);
            day.update(OperatorShift.Status.PRESENT, LocalTime.of(8, 0), LocalTime.of(16, 0));
            shifts.save(day);
        }
        new TransactionTemplate(transactions)
            .executeWithoutResult(tx
                -> fixture.work.forEach(old
                    -> tasks.findById(old.getId())
                           .orElseThrow()
                           .setCompletedAt(LocalDateTime.now(clock).minusDays(40))));
        assertTrue(promotions.evaluate(users.findById(fixture.operator.getId()).orElseThrow()).isEmpty());
    }
    @Test
    void promotionEndpointsRequireAdminAndCsrfAndShowPersistentSwitch() throws Exception {
        var fixture = eligible(10);
        Long id = fixture.operator.getId();
        var auth = session(fixture.admin);
        var token = csrf(auth, "/admin/users");
        mvc.perform(get("/admin/users").session(auth))
            .andExpect(content().string(containsString("Не предлагать повышение")));
        mvc.perform(
               post("/admin/users/" + id + "/promote-priority").session(auth).param("expectedPriority", "5"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/admin/users/" + id + "/promotion-policy")
                        .session(auth)
                        .param(token.getParameterName(), token.getToken())
                        .param("disabled", "true"))
            .andExpect(status().is3xxRedirection());
        assertTrue(users.findById(id).orElseThrow().isPriorityPromotionDisabled());
        mvc.perform(get("/admin/users").session(session(fixture.operator))).andExpect(status().isForbidden());
    }
}
