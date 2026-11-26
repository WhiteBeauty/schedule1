package com.karyakina.config;

import com.karyakina.service.AppUserDetailsService;
import com.karyakina.service.JwtService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    /**
     * Отдельная цепочка для REST API: без сессий и кук, авторизация только по
     * JWT из заголовка Authorization. /api/auth/login открыт — туда идут за
     * токеном. CSRF здесь не нужна — она защищает от подделки запросов через
     * браузерную сессию/куки, а у stateless API их просто нет.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain apiFilterChain(HttpSecurity http, JwtService jwtService,
                                               AppUserDetailsService userDetailsService) throws Exception {
        http
                .securityMatcher("/api/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/login").permitAll()
                        .anyRequest().authenticated())
                // Без него Spring Security по умолчанию отвечает 403 на отсутствующий/просроченный
                // токен (через Http403ForbiddenEntryPoint) — а JS-фронту и любому клиенту API нужен
                // именно 401, чтобы отличить "не авторизован" от "авторизован, но не хватает прав".
                .exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(new JwtAuthenticationFilter(jwtService, userDetailsService),
                        UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * Веб-страницы (Thymeleaf) — как и раньше, логин формой, сессия в куке.
     * У UI и у API разная модель авторизации, это осознанно: формы живут в
     * браузере с сессией, API — для внешних клиентов и JS-фронта с токеном.
     */
    @Bean
    @Order(2)
    public SecurityFilterChain webFilterChain(HttpSecurity http, AppUserDetailsService users,
                                              org.springframework.jdbc.core.JdbcTemplate jdbc) throws Exception {
        var loginPersistence = new LoginPersistence(users, jdbc);
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/css/**", "/js/**", "/login", "/register", "/error",
                                "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .requestMatchers("/my-shifts").hasRole("OPERATOR")
                        .requestMatchers("/schedule/calendar/**").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers("/performance/**").hasAnyRole("OPERATOR", "ADMIN")
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .defaultSuccessUrl("/schedule", true)
                        .permitAll())
                .addFilterBefore(new org.springframework.web.filter.OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(jakarta.servlet.http.HttpServletRequest request,
                            jakarta.servlet.http.HttpServletResponse response, jakarta.servlet.FilterChain chain)
                            throws jakarta.servlet.ServletException, java.io.IOException {
                        var session = request.getSession(false);
                        if (session != null && session.getAttribute(LoginPersistence.EXPIRY) instanceof Long expiry
                                && System.currentTimeMillis() >= expiry) {
                            session.invalidate();
                            org.springframework.security.core.context.SecurityContextHolder.clearContext();
                        }
                        chain.doFilter(request, response);
                    }
                }, org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter.class)
                .rememberMe(remember -> remember.key(LoginPersistence.KEY).rememberMeServices(loginPersistence))
                .logout(logout -> logout
                        .addLogoutHandler(loginPersistence)
                        .logoutSuccessUrl("/login?logout")
                        .permitAll());

        return http.build();
    }
}
