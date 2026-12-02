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
@SpringBootTest @AutoConfigureMockMvc @Transactional
class QualityActionsTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired SupportTaskRepository tasks;
    @Autowired PerformanceEvidenceService evidence;
    @Autowired NotificationService notices;
    @Autowired ScheduleService schedule;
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

    SupportTask completed(User author, User operator) {
        var task = new SupportTask("quality73_"+UUID.randomUUID(),TaskType.PLANNED,LocalDateTime.now().minusHours(1),30);
        task.setCreatedBy(author); task.setOperator(operator); task.setStatus(TaskStatus.DONE);
        task.setCompletedAt(LocalDateTime.now()); task.assignNumber(tasks.nextPublicNumber());
        return tasks.save(task);
    }
    @Test void requestAndDecisionNotifyParticipantsOnce() {
        User author=user(User.Role.USER), operator=user(User.Role.OPERATOR), admin=user(User.Role.ADMIN);
        var task=completed(author,operator);
        evidence.requestReview(task.getId(),author,"Нужна переделка");
        assertEquals(1,notices.findForUser(operator.getId()).stream().filter(n->n.getType()==NotificationType.QUALITY_REVIEW_REQUESTED).count());
        assertTrue(notices.findForUser(admin.getId()).stream().anyMatch(n->n.getType()==NotificationType.QUALITY_REVIEW_REQUESTED));
        assertThrows(IllegalArgumentException.class,()->evidence.requestReview(task.getId(),author,"Повтор"));
        evidence.decideReview(task.getId(),admin,true,"Дефект подтверждён");
        assertEquals(1,notices.findForUser(author.getId()).stream().filter(n->n.getType()==NotificationType.QUALITY_REVIEW_DECIDED).count());
        assertEquals(1,notices.findForUser(operator.getId()).stream().filter(n->n.getType()==NotificationType.QUALITY_REVIEW_DECIDED).count());
        assertThrows(IllegalArgumentException.class,()->evidence.decideReview(task.getId(),admin,true,"Ещё раз"));
    }
    @Test void decisionFromCardReturnsToSameCard() throws Exception {
        User author=user(User.Role.USER), operator=user(User.Role.OPERATOR), admin=user(User.Role.ADMIN);
        var task=completed(author,operator); evidence.requestReview(task.getId(),author,"Проверить");
        var a=session(admin); String card="/schedule/"+task.getId()+"/edit"; var token=csrf(a,card);
        mvc.perform(post("/admin/performance-inputs/quality/"+task.getId()).session(a)
                .param(token.getParameterName(),token.getToken()).param("operatorFault","false")
                .param("reason","Вина не подтверждена").param("returnToTask","true")).andExpect(redirectedUrl(card));
    }
    @Test void assignmentFromCardChecksRoleCsrfAndPriority() throws Exception {
        User admin=user(User.Role.ADMIN), op=user(User.Role.OPERATOR);
        var task=new SupportTask("assign73",TaskType.PLANNED,LocalDateTime.now(),30);
        task.setPriority(3); tasks.save(task);
        var a=session(admin); String card="/schedule/"+task.getId()+"/edit"; var token=csrf(a,card);
        mvc.perform(get(card).session(a)).andExpect(content().string(containsString("Назначить оператору")));
        mvc.perform(post("/schedule/"+task.getId()+"/assign").session(a).param("operatorId",op.getId().toString())).andExpect(status().isForbidden());
        var o=session(op); var ot=csrf(o,card);
        mvc.perform(post("/schedule/"+task.getId()+"/assign").session(o).param("operatorId",op.getId().toString())
                .param(ot.getParameterName(),ot.getToken())).andExpect(status().isForbidden());
        mvc.perform(post("/schedule/"+task.getId()+"/assign").session(a).param("operatorId",op.getId().toString())
                .param(token.getParameterName(),token.getToken())).andExpect(redirectedUrl(card));
        assertEquals(op.getId(),schedule.getTask(task.getId()).getOperator().getId());
    }
    @Test void approvalButtonsAndSeparateQueueAreRemoved() throws Exception {
        User admin=user(User.Role.ADMIN);
        var task=new SupportTask("pending73",TaskType.PLANNED,LocalDateTime.now(),30);
        task.setStatus(TaskStatus.PENDING_APPROVAL); tasks.save(task);
        mvc.perform(get("/schedule/"+task.getId()+"/edit").session(session(admin)))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString(">Одобрить заявку<"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString(">Отклонить заявку<"))));
        mvc.perform(get("/admin/approvals").session(session(admin))).andExpect(redirectedUrl("/schedule"));
        assertEquals(TaskStatus.PENDING_APPROVAL,task.getStatus());
    }
    @Test void sentTabsArePrivateAndReflectReadStatus() throws Exception {
        User admin=user(User.Role.ADMIN), other=user(User.Role.ADMIN), recipient=user(User.Role.USER);
        notices.sendAdminMessage(recipient,"unread73",admin);
        notices.sendAdminMessage(recipient,"read73",admin);
        notices.sendAdminMessage(recipient,"private73",other);
        notices.findSentBy(admin.getId()).stream().filter(n->n.getMessage().equals("read73")).forEach(n->n.setRead(true));
        var a=session(admin);
        mvc.perform(get("/admin/messages?tab=unread").session(a)).andExpect(content().string(containsString("unread73")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString(">read73<"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("private73"))));
        mvc.perform(get("/admin/messages?tab=read").session(a)).andExpect(content().string(containsString(">read73<")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("unread73"))));
        mvc.perform(get("/admin/messages?tab=wrong").session(a)).andExpect(model().attribute("activeTab","all"));
        mvc.perform(get("/admin/messages").session(session(recipient))).andExpect(status().isForbidden());
    }
}
