package com.karyakina.web;
import com.karyakina.domain.*;
import com.karyakina.repository.*;
import com.karyakina.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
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
import static org.mockito.Mockito.*;
@SpringBootTest @AutoConfigureMockMvc @Transactional
class CalendarAndShiftsTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ProductionCalendarService calendar;
    @Autowired ProductionCalendarDayRepository days;
    @Autowired PerformanceEvidenceService evidence;
    @Autowired ShiftQueryService shiftQuery;
    @Autowired ScheduleExportService export;
    @Autowired ScheduleService schedule;
    @MockBean RussianCalendarClient source;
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


    Map<LocalDate,RussianCalendarClient.Day> data(int year){
        var map=new LinkedHashMap<LocalDate,RussianCalendarClient.Day>();
        for(var d=LocalDate.of(year,1,1);d.getYear()==year;d=d.plusDays(1))
            map.put(d,new RussianCalendarClient.Day(ProductionCalendarDay.defaultKind(d),"Обычный день"));
        map.put(LocalDate.of(year,11,4),new RussianCalendarClient.Day(ProductionCalendarDay.Kind.HOLIDAY,"День народного единства"));
        return map;
    }
    @Test void importsAreRepeatablePreserveCorrectionAndResetToLatestSource(){
        User admin=user(User.Role.ADMIN);var date=LocalDate.of(2026,11,4);var initial=data(2026);
        when(source.fetch(2026)).thenReturn(initial);
        assertEquals(365,calendar.importYear(2026,admin));
        calendar.correct(date,ProductionCalendarDay.Kind.WORKING,"Дежурный день",admin);
        var revised=data(2026);revised.put(date,new RussianCalendarClient.Day(ProductionCalendarDay.Kind.HOLIDAY,"Уточнённый праздник"));
        when(source.fetch(2026)).thenReturn(revised);calendar.importYear(2026,admin);
        assertEquals("Дежурный день",days.findById(date).orElseThrow().getTitle());
        assertEquals(365,calendar.range(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)).size());
        calendar.reset(date,admin);
        assertEquals("Уточнённый праздник",days.findById(date).orElseThrow().getTitle());
        assertFalse(days.findById(date).orElseThrow().isManualOverride());
        assertNotNull(calendar.metadata(2026).getLoadedAt());
    }
    @Test void invalidOrFailedSourceDoesNotReplaceSavedData(){
        User admin=user(User.Role.ADMIN);when(source.fetch(2026)).thenReturn(data(2026));calendar.importYear(2026,admin);
        when(source.fetch(2026)).thenReturn(Map.of());assertThrows(IllegalArgumentException.class,()->calendar.importYear(2026,admin));
        assertEquals(365,calendar.range(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)).size());
        when(source.fetch(2026)).thenThrow(new IllegalArgumentException("Недоступен источник"));
        assertThrows(IllegalArgumentException.class,()->calendar.importYear(2026,admin));assertNotNull(calendar.metadata(2026).getLoadedAt());
    }
    @Test void calendarRightsCsrfAndVisibleMarkers() throws Exception {
        User admin=user(User.Role.ADMIN),op=user(User.Role.OPERATOR);var a=session(admin);var o=session(op);
        when(source.fetch(2026)).thenReturn(data(2026));
        mvc.perform(post("/admin/calendar/import").session(a).param("year","2026")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/calendar").session(o)).andExpect(status().isForbidden());
        var token=csrf(a,"/admin/calendar?year=2026");
        mvc.perform(post("/admin/calendar/import").session(a).param(token.getParameterName(),token.getToken()).param("year","2026"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/schedule/calendar/week?date=2026-11-04").session(o)).andExpect(content().string(containsString("День народного единства")));
        mvc.perform(get("/schedule/calendar/month?date=2026-11-01").session(o)).andExpect(content().string(containsString("День народного единства")));
        assertThrows(IllegalArgumentException.class,()->calendar.correct(LocalDate.of(2026,11,4),ProductionCalendarDay.Kind.WORKING,"Нет",op));
    }
    @Test void holidayDoesNotBlockTakingWorkAndAdminCanSearchDates() throws Exception {
        User admin=user(User.Role.ADMIN),op=user(User.Role.OPERATOR);var today=LocalDate.now();
        calendar.correct(today,ProductionCalendarDay.Kind.HOLIDAY,"Местный праздник",admin);
        var task=new SupportTask("Работа в праздник",TaskType.URGENT,LocalDateTime.now(),15);
        task.setDepartment("123");schedule.addUrgentTask(task,(Long)null);schedule.claimTask(task.getId(),op.getId());
        assertEquals(TaskStatus.ASSIGNED,schedule.getTask(task.getId()).getStatus());
        mvc.perform(get("/admin/calendar").session(session(admin)).param("year",String.valueOf(today.getYear()))
                .param("month",String.valueOf(today.getMonthValue())).param("q","местный"))
                .andExpect(model().attribute("days",org.hamcrest.Matchers.hasSize(1)));
    }
    @Test void ownShiftPageIgnoresOtherIdAndCannotWrite() throws Exception {
        User op=user(User.Role.OPERATOR),other=user(User.Role.OPERATOR);
        evidence.setShift(op.getId(),LocalDate.of(2026,11,26),OperatorShift.Status.PRESENT,LocalTime.of(9,0),LocalTime.of(13,0));
        evidence.setShift(other.getId(),LocalDate.of(2026,11,30),OperatorShift.Status.SICK,null,null);
        var o=session(op);var token=csrf(o,"/my-shifts");
        var result=mvc.perform(get("/my-shifts").session(o).param("operatorId",other.getId().toString())).andExpect(status().isOk()).andReturn();
        var rows=(java.util.List<?>)result.getModelAndView().getModel().get("shifts");assertEquals(1,rows.size());
        assertEquals(LocalDate.of(2026,11,26),((OperatorShift)rows.getFirst()).getWorkDate());
        assertFalse(result.getResponse().getContentAsString().contains("action="+(char)34+"/admin/shifts"+(char)34));
        mvc.perform(post("/admin/shifts").session(o).param(token.getParameterName(),token.getToken())
                .param("operatorId",op.getId().toString()).param("workDate","2026-11-26").param("status","SICK")).andExpect(status().isForbidden());
        mvc.perform(post("/my-shifts").session(o).param(token.getParameterName(),token.getToken())).andExpect(status().is4xxClientError());
        mvc.perform(get("/my-shifts").session(session(user(User.Role.USER)))).andExpect(status().isForbidden());
    }
    @Test void shiftFiltersCombineAndKeepSelectedOperator() throws Exception {
        User op=user(User.Role.OPERATOR),admin=user(User.Role.ADMIN);
        evidence.setShift(op.getId(),LocalDate.of(2026,11,26),OperatorShift.Status.SICK,null,null);
        evidence.setShift(op.getId(),LocalDate.of(2026,11,25),OperatorShift.Status.PRESENT,LocalTime.of(8,0),LocalTime.of(16,0));
        var result=shiftQuery.search(op.getId(),"26.11",OperatorShift.Status.SICK,LocalDate.of(2026,11,1),LocalDate.of(2026,11,30),"asc");
        assertEquals(1,result.rows().size());
        assertEquals(2,shiftQuery.search(op.getId(),"",null,null,null,"desc").total());
        assertEquals(LocalDate.of(2026,11,25),shiftQuery.search(op.getId(),"",null,null,null,"asc").rows().getFirst().getWorkDate());
        assertEquals(LocalDate.of(2026,11,26),shiftQuery.search(op.getId(),"",null,null,null,"desc").rows().getFirst().getWorkDate());
        assertNotNull(shiftQuery.search(op.getId(),"",null,LocalDate.of(2026,12,1),LocalDate.of(2026,11,1),"asc").error());
        mvc.perform(get("/admin/shifts").session(session(admin)).param("operatorId",op.getId().toString()).param("status","SICK").param("q","26.11"))
                .andExpect(model().attribute("filterQ","26.11")).andExpect(content().string(containsString("Найдено 1 из 2")));
    }
    @Test void monthExportContainsCalendarLabels() throws Exception {
        var day=LocalDate.of(2026,11,2);var week=new java.util.ArrayList<LocalDate>();
        for(int i=0;i<7;i++)week.add(day.plusDays(i));
        byte[] bytes=export.exportMonthGrid("Ноябрь",List.of(week),Map.of(),Map.of(day.plusDays(2),"Праздник организации"));
        try(var workbook=org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(bytes))){
            assertTrue(workbook.getSheetAt(0).getRow(2).getCell(2).getStringCellValue().contains("Праздник организации"));
        }
    }
}
