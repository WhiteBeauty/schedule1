package com.karyakina.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.RememberMeAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Роль берётся из текущей учётной записи, а не из устаревшей веб-сессии. */
final class CurrentWebUserFilter extends OncePerRequestFilter {
    private final UserDetailsService users;

    CurrentWebUserFilter(UserDetailsService users) { this.users = users; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var session = request.getSession(false);
        if (session != null && session.getAttribute(LoginPersistence.EXPIRY) instanceof Long expiry
                && System.currentTimeMillis() >= expiry) {
            session.invalidate();
            SecurityContextHolder.clearContext();
        }
        var context = SecurityContextHolder.getContext();
        var authentication = context.getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            try {
                var current = users.loadUserByUsername(authentication.getName());
                var refreshed = authentication instanceof RememberMeAuthenticationToken
                        ? new RememberMeAuthenticationToken(LoginPersistence.KEY, current, current.getAuthorities())
                        : new UsernamePasswordAuthenticationToken(current, null, current.getAuthorities());
                refreshed.setDetails(authentication.getDetails());
                context.setAuthentication(refreshed);
            } catch (UsernameNotFoundException exception) {
                if (request.getSession(false) != null) request.getSession(false).invalidate();
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }
}
