package com.karyakina.web;

import com.karyakina.domain.*;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.*;
import com.karyakina.service.*;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TaskCreationRecoveryTest {
    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private SupportTaskRepository tasks;
    @Autowired private RecurringTaskDefinitionRepository definitions;
    @Autowired private TaskCreationService creation;
    @Autowired private ScheduleService schedule;
    @Autowired private RecurringPlacementService recurrence;
    @Autowired private JwtService jwt;
    @Autowired private Clock clock;

    @Test
    void bothTypesCanBeCreatedByBothRolesWithHoursAndAnExplicitOperator() throws Exception {
        User operator=user(User.Role.OPERATOR);
        for(User.Role role:List.of(User.Role.USER,User.Role.ADMIN)){
            for(String kind:List.of("planned","urgent")){
                User author=user(role);MockHttpSession session=session(author);CsrfToken csrf=csrf(session);
                String title="Создание "+UUID.randomUUID();
                mvc.perform(validPost(session,csrf,kind,title).param("addressedToId",operator.getId().toString()))
                        .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("createdKind",kind))
                        .andExpect(flash().attribute("importMessage",containsString(operator.getUsername())));
                SupportTask task=find(title);
                assertEquals(TaskStatus.ASSIGNED,task.getStatus());assertEquals(120,task.getDurationMinutes());
                assertEquals(operator.getId(),task.getOperator().getId());assertEquals(operator.getId(),task.getAddressedTo().getId());
                assertFalse(schedule.getUnassignedTasks().contains(task));
                mvc.perform(get("/my-tasks").session(session(operator))).andExpect(status().isOk())
                        .andExpect(content().string(containsString(title)));
            }
        }
    }

    @Test
    void failedValidationKeepsTheDraftAndOpensTheRightFormOnRedirect() throws Exception {
        User author=user(User.Role.USER),operator=user(User.Role.OPERATOR);
        MockHttpSession session=session(author);CsrfToken csrf=csrf(session);
        String title="Не терять "+UUID.randomUUID();
        var result=mvc.perform(validPost(session,csrf,"planned",title).with(replaceParam("department",""))
                .param("description","Сохранить подробности").param("addressedToId",operator.getId().toString()))
                .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("draftKind","planned"))
                .andExpect(flash().attributeExists("importError")).andReturn();
        var draft=(TaskRequest)result.getFlashMap().get("plannedRequest");
        assertEquals(title,draft.getTitle());assertEquals(RecurrenceUnit.HOUR,draft.getDurationUnit());
        assertEquals(operator.getId(),draft.getAddressedToId());
        mvc.perform(get("/my-tasks").session(session).flashAttrs(result.getFlashMap()))
                .andExpect(status().isOk()).andExpect(content().string(containsString(title)))
                .andExpect(content().string(containsString("Сохранить подробности")))
                .andExpect(content().string(containsString("data-server-draft=\"true\"")));
        assertTrue(tasks.findAll().stream().noneMatch(t->title.equals(t.getTitle())));
    }

    @Test
    void invalidDatesAndUnitsReturnDraftInsteadOfTheGeneric400Page() throws Exception {
        User author=user(User.Role.ADMIN);MockHttpSession session=session(author);CsrfToken csrf=csrf(session);
        for(String[] invalid:List.of(new String[]{"startTime","not-a-date"},new String[]{"durationUnit","BOGUS"})){
            String title="Ошибка привязки "+UUID.randomUUID();
            mvc.perform(validPost(session,csrf,"urgent",title).with(replaceParam(invalid[0],invalid[1])))
                    .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("draftKind","urgent"))
                    .andExpect(flash().attributeExists("urgentRequest","importError"));
            assertTrue(tasks.findAll().stream().noneMatch(t->title.equals(t.getTitle())));
        }
    }

    @Test
    void successfulRetryWithSameSubmissionKeyDoesNotCreateAnotherTask() throws Exception {
        User author=user(User.Role.ADMIN);MockHttpSession session=session(author);CsrfToken csrf=csrf(session);
        String title="Повтор POST "+UUID.randomUUID(),key=UUID.randomUUID().toString();
        for(int attempt=0;attempt<2;attempt++){
            mvc.perform(validPost(session,csrf,"planned",title).param("requestId",key))
                    .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("createdKind","planned"));
        }
        assertEquals(1,tasks.findAll().stream().filter(t->title.equals(t.getTitle())).count());
    }

    @Test
    void editedAlreadySubmittedFormKeepsTheNewDraftInsteadOfSilentlyDiscardingIt() throws Exception {
        User author=user(User.Role.ADMIN);MockHttpSession session=session(author);CsrfToken csrf=csrf(session);
        String first="Первая "+UUID.randomUUID(),second="Вторая "+UUID.randomUUID(),key=UUID.randomUUID().toString();
        mvc.perform(validPost(session,csrf,"planned",first).param("requestId",key)).andExpect(flash().attribute("createdKind","planned"));
        mvc.perform(validPost(session,csrf,"planned",second).param("requestId",key))
                .andExpect(flash().attribute("draftKind","planned")).andExpect(flash().attribute("renewSubmissionKind","planned"));
        assertTrue(tasks.findAll().stream().noneMatch(t->second.equals(t.getTitle())));
        mvc.perform(validPost(session,csrf,"planned",second).param("requestId",UUID.randomUUID().toString()))
                .andExpect(flash().attribute("createdKind","planned"));
        assertNotEquals(find(first).getId(),find(second).getId());
    }

    @Test
    void failedAttemptDoesNotConsumeSubmissionKey() throws Exception {
        User author=user(User.Role.ADMIN);MockHttpSession session=session(author);CsrfToken csrf=csrf(session);
        String title="Исправленный черновик "+UUID.randomUUID(),key=UUID.randomUUID().toString();
        mvc.perform(validPost(session,csrf,"urgent",title).with(replaceParam("durationMinutes","0")).param("requestId",key))
                .andExpect(flash().attributeExists("importError"));
        mvc.perform(validPost(session,csrf,"urgent",title).param("requestId",key))
                .andExpect(flash().attribute("createdKind","urgent"));
        assertEquals(1,tasks.findAll().stream().filter(t->title.equals(t.getTitle())).count());
    }

    @Test
    void insufficientAccessAndUnconfirmedShiftDoNotSilentlySendAddressedWorkToPool() {
        User author=user(User.Role.USER),operator=user(User.Role.OPERATOR);operator.setMaxPriority(1);
        TaskRequest request=request();request.setAddressedToId(operator.getId());request.setPriority(7);
        assertThrows(IllegalArgumentException.class,()->creation.create(request,TaskType.PLANNED,author));
        request.setPriority(1);operator.setWorkWithoutConfirmedShift(false);
        SupportTask queued=creation.create(request,TaskType.URGENT,author);
        assertEquals(TaskStatus.PLACEMENT_PENDING,queued.getStatus());
        assertEquals(operator.getId(),queued.getAddressedTo().getId());
        assertFalse(schedule.getUnassignedTasks().contains(queued));
    }

    @Test
    void unaddressedWorkStillWaitsInPoolAndApiAlsoKeepsExplicitOperator() throws Exception {
        User author=user(User.Role.ADMIN),operator=user(User.Role.OPERATOR);
        SupportTask pooled=creation.create(request(),TaskType.PLANNED,author);
        assertEquals(TaskStatus.UNASSIGNED,pooled.getStatus());assertNull(pooled.getOperator());
        String title="API "+UUID.randomUUID();
        mvc.perform(post("/api/tasks/urgent").header("Authorization","Bearer "+jwt.generateToken(author.getUsername()))
                .contentType("application/json").content("{\"title\":\""+title+"\",\"department\":\"123\",\"durationMinutes\":2,\"durationUnit\":\"HOUR\",\"addressedToId\":"+operator.getId()+"}"))
                .andExpect(status().isOk());
        assertEquals(operator.getId(),find(title).getOperator().getId());assertEquals(120,find(title).getDurationMinutes());
    }

    @Test
    void recurringFormKeepsOperatorForFirstAndNextInstance() throws Exception {
        User author=user(User.Role.ADMIN),operator=user(User.Role.OPERATOR);
        MockHttpSession session=session(author);CsrfToken csrf=csrf(session);
        String title="Повтор с адресатом "+UUID.randomUUID();
        mvc.perform(validPost(session,csrf,"planned",title).param("addressedToId",operator.getId().toString())
                .param("recurring","true").param("intervalAmount","1").param("recurrenceUnit","DAY"))
                .andExpect(flash().attribute("createdKind","planned"));
        SupportTask first=find(title);assertEquals(TaskStatus.ASSIGNED,first.getStatus());
        assertEquals(operator.getId(),first.getOperator().getId());
        var definition=definitions.findById(first.getRecurringDefinitionId()).orElseThrow();
        assertEquals(operator.getId(),definition.getAddressedTo().getId());
        schedule.completeTask(first.getId(),operator.getId());
        recurrence.placeDueRecurringTasks(definition.getNextDueAt(),author.getId());
        var instances=tasks.findAll().stream().filter(t->title.equals(t.getTitle())).toList();
        assertEquals(2,instances.size());
        assertTrue(instances.stream().allMatch(t->operator.getId().equals(t.getOperator().getId())));
        assertTrue(instances.stream().noneMatch(t->t.getStatus()==TaskStatus.UNASSIGNED));
    }

    @Test
    void operatorCannotCreateAndMissingCsrfDoesNotWriteAnything() throws Exception {
        User operator=user(User.Role.OPERATOR);MockHttpSession session=session(operator);CsrfToken csrf=csrf(session);
        String title="Запрещённая "+UUID.randomUUID();
        mvc.perform(validPost(session,csrf,"planned",title)).andExpect(flash().attributeExists("importError"));
        mvc.perform(post("/my-tasks/planned").session(session).param("title",title)).andExpect(status().isForbidden());
        assertTrue(tasks.findAll().stream().noneMatch(t->title.equals(t.getTitle())));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor replaceParam(String name,String value){
        return request->{request.setParameter(name,value);return request;};
    }
    private TaskRequest request(){var r=new TaskRequest();r.setTitle("Новая "+UUID.randomUUID());r.setDepartment("123");return r;}
    private User user(User.Role role){return users.save(new User("recovery_"+UUID.randomUUID(),"unused",role));}
    private SupportTask find(String title){return tasks.findAll().stream().filter(t->title.equals(t.getTitle())).findFirst().orElseThrow();}
    private MockHttpSession session(User user){var s=new MockHttpSession();s.setAttribute("SPRING_SECURITY_CONTEXT",new SecurityContextImpl(
            new UsernamePasswordAuthenticationToken(user.getUsername(),"",List.of(new SimpleGrantedAuthority("ROLE_"+user.getRole())))));return s;}
    private CsrfToken csrf(MockHttpSession session)throws Exception{return (CsrfToken)mvc.perform(get("/my-tasks").session(session))
            .andExpect(status().isOk()).andReturn().getRequest().getAttribute("_csrf");}
    private MockHttpServletRequestBuilder validPost(MockHttpSession session,CsrfToken csrf,String kind,String title){
        return post("/my-tasks/"+kind).session(session).param(csrf.getParameterName(),csrf.getToken()).param("title",title)
                .param("department","123").param("durationMinutes","2").param("durationUnit","HOUR");
    }
}
