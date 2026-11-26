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
class ShiftCompletionTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired SupportTaskRepository tasks;
    @Autowired ScheduleService schedule;
    @Autowired PerformanceEvidenceService evidence;
    @Autowired jakarta.persistence.EntityManager em;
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


    @Test void completionOutsideShiftIsAllowedAndSnapshotSurvivesShiftCorrection() throws Exception {
        User op=user(User.Role.OPERATOR), author=user(User.Role.USER);
        var now=LocalDateTime.now();
        var task=new SupportTask("outside74_"+UUID.randomUUID(),TaskType.PLANNED,now.minusMinutes(30),30);
        task.setCreatedBy(author); task.setOperator(op); task.setStatus(TaskStatus.ASSIGNED);
        task.assignNumber(tasks.nextPublicNumber()); tasks.save(task);
        evidence.setShift(op.getId(),now.toLocalDate(),OperatorShift.Status.DAY_OFF,null,null);
        Long id=task.getId(), opId=op.getId();
        var session=session(op); var token=csrf(session,"/schedule/"+id+"/edit");
        mvc.perform(post("/schedule/"+id+"/complete").session(session).param(token.getParameterName(),token.getToken())
                .param("completedOutsideShift","false")).andExpect(status().is3xxRedirection());
        assertEquals(TaskStatus.DONE,task.getStatus()); assertEquals(true,task.getCompletedOutsideShift());
        assertTrue(schedule.getHistory(id).stream().anyMatch(h->h.getDetails()!=null && h.getDetails().contains("вне смены")));
        evidence.setShift(opId,now.toLocalDate(),OperatorShift.Status.PRESENT,LocalTime.of(8,0),LocalTime.of(16,0));
        em.flush(); em.clear();
        var reloaded=tasks.findById(id).orElseThrow();
        assertEquals("DAY_OFF",reloaded.getCompletionShiftSource()); assertEquals(true,reloaded.getCompletedOutsideShift());
        mvc.perform(get("/schedule/"+id+"/edit").session(session)).andExpect(content().string(containsString("Завершено вне смены")));
        mvc.perform(get("/my-tasks?tab=completed").session(session)).andExpect(content().string(containsString("Вне смены")));
    }
}
