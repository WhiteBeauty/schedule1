package com.karyakina.web;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.csrf.CsrfToken;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ImportAndReturnTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired SupportTaskRepository tasks;
    @Autowired RecurringTaskDefinitionRepository definitions;
    @Autowired ImportedTaskDraftRepository drafts;
    @Autowired ScheduleImportService imports;
    @Autowired ScheduleService schedule;
    @Autowired UserAdminService userAdmin;
    @Autowired OperatorAbsenceService absences;
    @Autowired RecurringLinkService links;
    @Autowired RecurringPlacementService placement;

    User user(User.Role role) {
        User user = new User("day72_" + UUID.randomUUID(), "test-unused", role);
        user.setDailyTaskLimit(0);
        return users.save(user);
    }
    MockHttpSession session(User user) {
        var result = new MockHttpSession();
        result.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(
                new UsernamePasswordAuthenticationToken(user.getUsername(), "", List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())))));
        return result;
    }
    CsrfToken csrf(MockHttpSession session, String url) throws Exception {
        return (CsrfToken) mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getRequest().getAttribute("_csrf");
    }
    MockMultipartFile file(String rows) {
        return new MockMultipartFile("file", "tasks.csv", "text/csv",
                ("type,title,duration_minutes,date,interval_months\n" + rows).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test void fixedImportIsPrivateUntilPublishedAndPublishIsIdempotent() throws Exception {
        User owner = user(User.Role.ADMIN), other = user(User.Role.USER);
        String title = "private72_" + UUID.randomUUID();
        var ownerSession = session(owner);
        var token = csrf(ownerSession, "/my-tasks");
        mvc.perform(multipart("/my-tasks/import").file(file("FIXED," + title + ",30,2035-06-04T09:00,\n"))
                .session(ownerSession).param(token.getParameterName(), token.getToken())).andExpect(status().is3xxRedirection());
        assertEquals(1, imports.pending(owner.getId()).size());
        mvc.perform(get("/my-tasks").session(ownerSession)).andExpect(content().string(containsString(title)));
        mvc.perform(get("/my-tasks").session(session(other))).andExpect(content().string(org.hamcrest.Matchers.not(containsString(title))));
        assertTrue(schedule.getTasks().stream().noneMatch(t -> title.equals(t.getTitle())));
        assertEquals(0, imports.distributeFixed(other));
        assertEquals(1, imports.distributeFixed(owner));
        assertEquals(0, imports.distributeFixed(owner));
        assertTrue(imports.pending(owner.getId()).isEmpty());
        var published = schedule.getUnassignedTasks().stream().filter(t -> title.equals(t.getTitle())).findFirst().orElseThrow();
        assertEquals(TaskStatus.UNASSIGNED, published.getStatus());
        assertNull(published.getOperator()); assertNull(published.getAddressedTo()); assertNull(published.getClaimedAt());
        mvc.perform(get("/my-tasks").session(ownerSession)).andExpect(model().attribute("importedDrafts", org.hamcrest.Matchers.empty()));
        mvc.perform(post("/my-tasks/distribute").session(ownerSession)).andExpect(status().isForbidden());
    }

    @Test void ownerWithPendingImportCannotBeDeleted() {
        User owner = user(User.Role.USER), admin = user(User.Role.ADMIN);
        imports.importFile(file("FIXED,preserved72,15,2035-06-04T09:00,\n"), owner);
        var failure = assertThrows(IllegalArgumentException.class, () -> userAdmin.deleteUser(owner.getId(),admin.getId()));
        assertTrue(failure.getMessage().contains("импорт"));
    }

    @Test void invalidImportRollsBackEveryDraft() {
        User owner = user(User.Role.ADMIN);
        assertThrows(IllegalArgumentException.class, () -> imports.importFile(file(
                "FIXED,valid72,15,2035-06-04T09:00,\nRECURRING,invalid72,15,,0\n"), owner));
        assertTrue(imports.pending(owner.getId()).isEmpty());
    }

    @Test void returnedFromSickLeaveCanBeClaimedByAnotherOperator() throws Exception {
        User old = user(User.Role.OPERATOR), next = user(User.Role.OPERATOR), author = user(User.Role.USER);
        var today = LocalDate.now();
        var task = new SupportTask("returned72_" + UUID.randomUUID(), TaskType.PLANNED, today.atTime(9,0),60);
        task.setDepartment("123"); task.setPriority(4); task.setOperator(old); task.setAddressedTo(old);
        task.setCreatedBy(author); task.setClaimedAt(today.minusDays(1).atTime(9,0)); task.setStatus(TaskStatus.ASSIGNED);
        task.assignNumber(tasks.nextPublicNumber()); tasks.save(task);
        var deadline = task.getCompletionDeadline();
        absences.setPeriod(old.getId(), today, today.plusDays(2), OperatorShift.Status.SICK);
        assertEquals(TaskStatus.UNASSIGNED, task.getStatus()); assertNull(task.getAddressedTo());
        var nextSession = session(next);
        String card = "/schedule/" + task.getId() + "/edit";
        var token = csrf(nextSession, card);
        mvc.perform(get(card).session(nextSession)).andExpect(content().string(containsString("Взять в работу")));
        mvc.perform(post("/schedule/" + task.getId() + "/claim").session(nextSession)
                .param(token.getParameterName(), token.getToken())).andExpect(redirectedUrl("/schedule"));
        var claimed = tasks.findById(task.getId()).orElseThrow();
        assertEquals(next.getId(), claimed.getOperator().getId()); assertEquals(TaskStatus.ASSIGNED, claimed.getStatus());
        assertNull(claimed.getAddressedTo()); assertEquals(deadline, claimed.getCompletionDeadline());
        absences.releaseAtAbsenceStart();
        assertEquals(next.getId(), schedule.getTask(task.getId()).getOperator().getId());
    }

    @Test void cardExplainsPriorityAndLimitInsteadOfSilentMissingButton() throws Exception {
        User op = user(User.Role.OPERATOR); op.setMaxPriority(2);
        var task = new SupportTask("priority72",TaskType.PLANNED,LocalDateTime.now(),30);
        task.setPriority(4); tasks.save(task);
        var s = session(op);
        mvc.perform(get("/schedule/" + task.getId() + "/edit").session(s))
                .andExpect(content().string(containsString("Ваш допуск")));
        assertThrows(IllegalArgumentException.class, () -> schedule.claimTask(task.getId(), op.getId()));
        op.setMaxPriority(7); op.setDailyTaskLimit(1);
        var busy = new SupportTask("busy72",TaskType.PLANNED,
                WorkCalendar.fitIntoWorkingWindowAnyDay(LocalDateTime.now(),30),30);
        busy.setOperator(op); busy.setStatus(TaskStatus.ASSIGNED); tasks.save(busy);
        mvc.perform(get("/schedule/" + task.getId() + "/edit").session(s))
                .andExpect(content().string(containsString("Дневной лимит заявок исчерпан")));
    }

    @Test void legacyLinkNeedsAdminAndBlocksNewRepeat() throws Exception {
        User admin = user(User.Role.ADMIN), operator = user(User.Role.OPERATOR);
        String title = "legacy72_" + UUID.randomUUID();
        var def = new RecurringTaskDefinition(title,30,1,RecurrenceUnit.DAY); def.setCreatedBy(admin); definitions.save(def);
        var old = new SupportTask(title,TaskType.PLANNED,LocalDateTime.now(),30);
        old.setCreatedBy(admin); tasks.save(old);
        var a = session(admin);
        var token = csrf(a,"/admin/recurring-links");
        mvc.perform(get("/admin/recurring-links").session(a)).andExpect(content().string(containsString(title)));
        mvc.perform(get("/admin/recurring-links").session(session(operator))).andExpect(status().isForbidden());
        mvc.perform(post("/admin/recurring-links").session(a).param("definitionId",def.getId().toString())
                .param("taskId",old.getId().toString())).andExpect(status().isForbidden());
        mvc.perform(post("/admin/recurring-links").session(a).param(token.getParameterName(),token.getToken())
                .param("definitionId",def.getId().toString()).param("taskId",old.getId().toString()))
                .andExpect(redirectedUrl("/admin/recurring-links"));
        assertEquals(def.getId(),old.getRecurringDefinitionId());
        assertEquals(0,placement.placeDueRecurringTasks(LocalDateTime.now(),admin.getId()));
        assertThrows(IllegalArgumentException.class, () -> links.link(def.getId(),old.getId(),operator));
        assertTrue(schedule.getHistory(old.getId()).stream().anyMatch(h -> h.getDetails() != null && h.getDetails().contains("подтвердил связь")));
    }
}
