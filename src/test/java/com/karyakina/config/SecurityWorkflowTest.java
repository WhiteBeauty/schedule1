package com.karyakina.config;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.JwtService;
import com.karyakina.service.UserAdminService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SecurityWorkflowTest {
    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private PasswordEncoder passwords;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtService jwt;
    @Autowired private UserAdminService administration;

    @Test
    void checkboxSelectsTenDaysOr365DaysAndBothSurviveBrowserClosure() throws Exception {
        for (boolean remembered : List.of(false,true)) {
            User user=user(User.Role.USER);
            MvcResult login=login(user,remembered);
            Cookie cookie=persistentCookie(login);
            assertEquals(remembered?"login-365-days":"login-10-days",cookie.getName());
            assertEquals(Duration.ofDays(remembered?365:10).toSeconds(),cookie.getMaxAge());
            assertTrue(cookie.isHttpOnly()); assertEquals("Lax",cookie.getAttribute("SameSite"));
            MockHttpSession original=(MockHttpSession)login.getRequest().getSession();
            long expiry=(Long)original.getAttribute(LoginPersistence.EXPIRY);
            assertTrue(Math.abs(expiry-System.currentTimeMillis()-Duration.ofDays(remembered?365:10).toMillis())<5000);
            original.invalidate();
            mvc.perform(get("/my-tasks").cookie(cookie)).andExpect(status().isOk());
        }
    }

    @Test
    void restoringLoginDoesNotExtendItsOriginalAbsoluteLifetime() throws Exception {
        User user=user(User.Role.USER);
        Cookie cookie=persistentCookie(login(user,false));
        Instant issued=Instant.now().minus(Duration.ofDays(9));
        jdbc.update("update persistent_logins set last_used=? where username=?",Timestamp.from(issued),user.getUsername());
        MvcResult restored=mvc.perform(get("/my-tasks").cookie(cookie)).andExpect(status().isOk()).andReturn();
        long expiry=(Long)restored.getRequest().getSession().getAttribute(LoginPersistence.EXPIRY);
        assertTrue(Math.abs(expiry-issued.plus(Duration.ofDays(10)).toEpochMilli())<1000);
        assertTrue(Math.abs(jdbc.queryForObject("select last_used from persistent_logins where username=?",Timestamp.class,user.getUsername()).toInstant().toEpochMilli()-issued.toEpochMilli())<1000);
    }

    @Test
    void expiredPersistenceCannotRestoreEitherKindOfLogin() throws Exception {
        for(boolean remembered:List.of(false,true)){
            User user=user(User.Role.USER); Cookie cookie=persistentCookie(login(user,remembered));
            jdbc.update("update persistent_logins set last_used=? where username=?",
                    Timestamp.from(Instant.now().minus(Duration.ofDays(remembered?366:11))),user.getUsername());
            mvc.perform(get("/my-tasks").cookie(cookie)).andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrlPattern("**/login"));
        }
    }

    @Test
    void expiredSessionIsRejectedAndShortTokenCannotBeRenamedToYearToken() throws Exception {
        User user=user(User.Role.USER); MvcResult login=login(user,false);
        MockHttpSession session=(MockHttpSession)login.getRequest().getSession();
        session.setAttribute(LoginPersistence.EXPIRY,System.currentTimeMillis()-1);
        mvc.perform(get("/my-tasks").session(session)).andExpect(status().is3xxRedirection());
        Cookie shortCookie=persistentCookie(login);
        Cookie renamed=new Cookie("login-365-days",shortCookie.getValue());
        mvc.perform(get("/my-tasks").cookie(renamed)).andExpect(status().is3xxRedirection());
    }

    @Test
    void logoutRevokesPersistedLoginAndClearsBothCookies() throws Exception {
        User user=user(User.Role.USER); MvcResult login=login(user,true);
        MockHttpSession session=(MockHttpSession)login.getRequest().getSession();
        Cookie remembered=persistentCookie(login); CsrfToken csrf=csrf(session,"/my-tasks");
        mvc.perform(post("/logout").session(session).cookie(remembered).param(csrf.getParameterName(),csrf.getToken()))
                .andExpect(status().is3xxRedirection()).andExpect(cookie().maxAge("login-10-days",0))
                .andExpect(cookie().maxAge("login-365-days",0));
        assertEquals(0,jdbc.queryForObject("select count(*) from persistent_logins where username=?",Integer.class,user.getUsername()));
        mvc.perform(get("/my-tasks").cookie(remembered)).andExpect(status().is3xxRedirection());
    }

    @Test
    void failedLoginNeverCreatesPersistentAccess() throws Exception {
        User user=user(User.Role.USER); MockHttpSession session=new MockHttpSession();CsrfToken csrf=csrf(session,"/login");
        mvc.perform(post("/login").session(session).param(csrf.getParameterName(),csrf.getToken())
                .param("username",user.getUsername()).param("password","wrong").param("remember-me","true"))
                .andExpect(redirectedUrl("/login?error"));
        assertEquals(0,jdbc.queryForObject("select count(*) from persistent_logins where username=?",Integer.class,user.getUsername()));
    }

    @Test
    void ownAdminRoleIsProtectedInFormAndInDirectServiceCall() throws Exception {
        User admin=user(User.Role.ADMIN);user(User.Role.ADMIN);
        MockHttpSession session=authenticated(admin); CsrfToken csrf=csrf(session,"/admin/users");
        mvc.perform(post("/admin/users/"+admin.getId()+"/edit").session(session)
                .param(csrf.getParameterName(),csrf.getToken()).param("username",admin.getUsername()).param("role","USER"))
                .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("settingsError",containsString("самого себя")));
        assertEquals(User.Role.ADMIN,users.findById(admin.getId()).orElseThrow().getRole());
        assertThrows(IllegalArgumentException.class,()->administration.changeRole(admin.getId(),User.Role.OPERATOR,admin.getId()));
        User ordinary=user(User.Role.USER);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                ()->administration.updateUser(admin.getId(),admin.getUsername(),"",User.Role.USER,ordinary.getId()));
    }

    @Test
    void changedAndDeletedUsersDoNotKeepOldWebPermissions() throws Exception {
        User admin=user(User.Role.ADMIN);MockHttpSession session=authenticated(admin);
        mvc.perform(get("/admin/users").session(session)).andExpect(status().isOk());
        admin.setRole(User.Role.USER);users.flush();
        mvc.perform(get("/admin/users").session(session)).andExpect(status().isForbidden());
        users.delete(admin);users.flush();
        mvc.perform(get("/my-tasks").session(session)).andExpect(status().is3xxRedirection());
    }

    @Test
    void apiUsesCurrentRoleAndCannotAuthenticateWithWebSession() throws Exception {
        User user=user(User.Role.ADMIN);String token=jwt.generateToken(user.getUsername());
        mvc.perform(get("/api/tasks").session(authenticated(user))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/tasks").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        user.setRole(User.Role.OPERATOR);users.flush();
        mvc.perform(post("/api/tasks/urgent").header("Authorization","Bearer "+token)
                .contentType("application/json").content("{\"title\":\"Нельзя оператору\",\"durationMinutes\":30}"))
                .andExpect(status().isBadRequest());
        user.setUsername("renamed_"+UUID.randomUUID());users.flush();
        mvc.perform(get("/api/tasks").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }

    @Test
    void navigationMatrixMatchesAllThreeRoles() throws Exception {
        for(User.Role role:User.Role.values()){
            User user=user(role);MockHttpSession session=authenticated(user);
            for(String route:List.of("/schedule","/my-tasks","/notifications","/notifications/settings")){
                mvc.perform(get(route).session(session)).andExpect(status().isOk());
            }
            mvc.perform(get("/admin/users").session(session)).andExpect(role==User.Role.ADMIN?status().isOk():status().isForbidden());
            mvc.perform(get("/my-shifts").session(session)).andExpect(role==User.Role.OPERATOR?status().isOk():status().isForbidden());
            for(String route:List.of("/performance","/schedule/calendar/week","/schedule/calendar/month")){
                mvc.perform(get(route).session(session)).andExpect(role==User.Role.USER?status().isForbidden():status().isOk());
            }
        }
    }

    private User user(User.Role role){return users.save(new User("security_"+UUID.randomUUID(),passwords.encode("secret123"),role));}
    private MvcResult login(User user,boolean remember)throws Exception{
        MockHttpSession session=new MockHttpSession();CsrfToken csrf=csrf(session,"/login");
        return mvc.perform(post("/login").session(session).param(csrf.getParameterName(),csrf.getToken())
                .param("username",user.getUsername()).param("password","secret123").param("remember-me",Boolean.toString(remember)))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/schedule")).andReturn();
    }
    private Cookie persistentCookie(MvcResult result){return Arrays.stream(result.getResponse().getCookies())
            .filter(c->c.getName().startsWith("login-")&&c.getMaxAge()>0).findFirst().orElseThrow();}
    private CsrfToken csrf(MockHttpSession session,String path)throws Exception{
        return (CsrfToken)mvc.perform(get(path).session(session)).andExpect(status().isOk()).andReturn().getRequest().getAttribute("_csrf");
    }
    private MockHttpSession authenticated(User user){
        var session=new MockHttpSession();session.setAttribute("SPRING_SECURITY_CONTEXT",new SecurityContextImpl(
                new UsernamePasswordAuthenticationToken(user.getUsername(),"",List.of(new SimpleGrantedAuthority("ROLE_"+user.getRole())))));
        return session;
    }
}
