package com.karyakina.web;

import com.karyakina.domain.*;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @Transactional
class OverallSlaPageTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired SupportTaskRepository tasks;
    @Autowired SettingsService settings;
    @Autowired ScheduleService schedule;
    @Autowired jakarta.persistence.EntityManager entityManager;
    @Autowired Clock clock;
    private User user(User.Role role) { return users.save(new User("sla_"+UUID.randomUUID(),"unused",role)); }
    private MockHttpSession session(User user) {
        var session=new MockHttpSession();session.setAttribute("SPRING_SECURITY_CONTEXT",new SecurityContextImpl(
                new UsernamePasswordAuthenticationToken(user.getUsername(),"",List.of(new SimpleGrantedAuthority("ROLE_"+user.getRole())))));
        return session;
    }
    @Test void adminSeesUnassignedOverdueTaskAndItsCardWithoutShiftChoice() throws Exception {
        var admin=user(User.Role.ADMIN);
        var task=new SupportTask("Unassigned SLA "+UUID.randomUUID(),TaskType.PLANNED,LocalDateTime.now(clock),30);
        task.setCreatedBy(admin);task.setStatus(TaskStatus.UNASSIGNED);task.setDepartment("123");
        task.setCompletionDueAt(LocalDateTime.now(clock).minusDays(2));tasks.saveAndFlush(task);
        var auth=session(admin);
        mvc.perform(get("/performance").session(auth).param("clock","OPERATOR_SHIFTS"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("Общий SLA по всем заявкам")))
            .andExpect(content().string(containsString(task.getTitle())))
            .andExpect(content().string(containsString("Открытые просроченные")))
            .andExpect(content().string(not(containsString("Отмеченные смены оператора"))));
        mvc.perform(get("/schedule/"+task.getId()+"/edit").session(auth))
            .andExpect(status().isOk()).andExpect(content().string(containsString("data-deadline-running=\"true\"")))
            .andExpect(content().string(containsString("Просрочка:")));
    }
    @Test void operatorCannotSeeGlobalTaskComposition() throws Exception {
        var operator=user(User.Role.OPERATOR);var admin=user(User.Role.ADMIN);
        var task=new SupportTask("PRIVATE-SLA-"+UUID.randomUUID(),TaskType.PLANNED,LocalDateTime.now(clock),30);
        task.setCreatedBy(admin);task.setStatus(TaskStatus.UNASSIGNED);tasks.saveAndFlush(task);
        mvc.perform(get("/performance").session(session(operator)))
            .andExpect(status().isOk()).andExpect(content().string(not(containsString(task.getTitle()))))
            .andExpect(content().string(not(containsString("Общий SLA по всем заявкам"))));
    }
    @Test void contentEditPersistsMarkerButNoOpAndPlacementDoNotCountAsEdits() throws Exception {
        var admin=user(User.Role.ADMIN);
        var start=LocalDateTime.now(clock).plusDays(2).withHour(9).withMinute(0).withSecond(0).withNano(0);
        var task=new SupportTask("Before edit",TaskType.PLANNED,start,30);
        task.setCreatedBy(admin);task.setDepartment("123");task.setStatus(TaskStatus.UNASSIGNED);
        tasks.saveAndFlush(task);Long id=task.getId();
        schedule.updateTask(id,"Before edit",30,start,"123",0,null,null,admin.getId());
        assertNull(tasks.findById(id).orElseThrow().getContentEditedAt());
        schedule.updateTask(id,"After edit",30,start,"123",0,"Changed description",null,admin.getId());
        entityManager.flush();entityManager.clear();
        var saved=tasks.findById(id).orElseThrow();
        assertEquals("After edit",saved.getTitle());assertEquals("After edit (изм.)",saved.getDisplayTitle());
        assertEquals(admin.getUsername(),saved.getContentEditedBy());assertNotNull(saved.getContentEditedAt());
        mvc.perform(get("/schedule/"+id+"/edit").session(session(admin)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("After edit (изм.)")));
        // Непосредственное изменение расписания не вызывает ручную пометку.
        var automatic=new SupportTask("Automatic placement",TaskType.PLANNED,start,30);
        automatic.setStartTime(start.plusDays(1));assertNull(automatic.getContentEditedAt());
    }
    @Test void freshTaskHasNoMarkerAndChangedDescriptionDoesNotChangeStoredTitle() {
        var task=new SupportTask("Original",TaskType.PLANNED,null,30);
        assertEquals("Original",task.getDisplayTitle());
        task.markContentEdited(LocalDateTime.now(clock),"admin");
        assertEquals("Original",task.getTitle());
        assertEquals("Original (изм.)",task.getDisplayTitle());
    }
    @Test void oldPersistedShiftSettingAndLinksCannotReenableShiftSla() throws Exception {
        settings.setCompletionSla(SlaClock.OPERATOR_SHIFTS);
        assertEquals(SlaClock.CALENDAR,settings.slaSettings(SlaClock.OPERATOR_SHIFTS).clock());
        mvc.perform(get("/admin/settings").session(session(user(User.Role.ADMIN))))
            .andExpect(status().isOk()).andExpect(content().string(not(containsString("name=\"slaClock\""))));
    }
}
