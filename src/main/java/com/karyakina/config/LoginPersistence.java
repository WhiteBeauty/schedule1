package com.karyakina.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.rememberme.PersistentTokenBasedRememberMeServices;
import org.springframework.security.web.authentication.rememberme.PersistentRememberMeToken;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Date;

import java.time.Duration;
import java.util.Arrays;

final class LoginPersistence implements RememberMeServices, LogoutHandler {
    static final String EXPIRY = LoginPersistence.class.getName() + ".expiry";
    static final String KEY = "web-persistent-login";
    private static final String SHORT_COOKIE = "login-10-days";
    private static final String LONG_COOKIE = "login-365-days";

    private final PersistentTokenBasedRememberMeServices shortLogin;
    private final PersistentTokenBasedRememberMeServices longLogin;

    LoginPersistence(UserDetailsService users, JdbcTemplate jdbc) {
        shortLogin = service(users, jdbc, SHORT_COOKIE, 10);
        longLogin = service(users, jdbc, LONG_COOKIE, 365);
    }

    private PersistentTokenBasedRememberMeServices service(UserDetailsService users, JdbcTemplate jdbc,
                                                           String cookieName, int days) {
        var repository = new org.springframework.security.web.authentication.rememberme.JdbcTokenRepositoryImpl() {
            @Override
            public void updateToken(String series, String token, Date now) {
                jdbc.update("update persistent_logins set token = ? where series = ?", token, series);
            }

            @Override
            public PersistentRememberMeToken getTokenForSeries(String series) {
                return series.startsWith(cookieName + ".") ? super.getTokenForSeries(series) : null;
            }
        };
        repository.setJdbcTemplate(jdbc);
        var service = new PersistentTokenBasedRememberMeServices(KEY, users, repository) {
            @Override
            protected org.springframework.security.core.userdetails.UserDetails processAutoLoginCookie(
                    String[] cookieTokens, HttpServletRequest request, HttpServletResponse response) {
                var token = cookieTokens.length == 2 ? repository.getTokenForSeries(cookieTokens[0]) : null;
                var user = super.processAutoLoginCookie(cookieTokens, request, response);
                if (token != null) {
                    request.getSession().setAttribute(EXPIRY,
                            token.getDate().getTime() + Duration.ofDays(days).toMillis());
                }
                return user;
            }

            @Override
            protected String generateSeriesData() {
                return cookieName + "." + super.generateSeriesData();
            }

            @Override
            protected void setCookie(String[] values, int maxAge, HttpServletRequest request, HttpServletResponse response) {
                var cookie = new jakarta.servlet.http.Cookie(cookieName, encodeCookie(values));
                cookie.setMaxAge(maxAge);
                cookie.setHttpOnly(true);
                cookie.setSecure(request.isSecure());
                cookie.setPath(request.getContextPath().isEmpty() ? "/" : request.getContextPath());
                cookie.setAttribute("SameSite", "Lax");
                response.addCookie(cookie);
            }
        };
        service.setAlwaysRemember(true);
        service.setCookieName(cookieName);
        service.setTokenValiditySeconds(Math.toIntExact(Duration.ofDays(days).toSeconds()));
        return service;
    }

    @Override
    public Authentication autoLogin(HttpServletRequest request, HttpServletResponse response) {
        boolean remembered = request.getCookies() != null && Arrays.stream(request.getCookies())
                .anyMatch(cookie -> LONG_COOKIE.equals(cookie.getName()));
        return (remembered ? longLogin : shortLogin).autoLogin(request, response);
    }

    @Override
    public void loginFail(HttpServletRequest request, HttpServletResponse response) {
        shortLogin.loginFail(request, response);
        longLogin.loginFail(request, response);
    }

    @Override
    public void loginSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        boolean remembered = "true".equals(request.getParameter("remember-me"));
        (remembered ? shortLogin : longLogin).loginFail(request, response);
        (remembered ? longLogin : shortLogin).loginSuccess(request, response, authentication);
        request.getSession().setAttribute(EXPIRY, System.currentTimeMillis()
                + Duration.ofDays(remembered ? 365 : 10).toMillis());
    }

    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        shortLogin.logout(request, response, authentication);
        longLogin.logout(request, response, authentication);
    }
}
