package kz.edu.sdu.advisor.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import kz.edu.sdu.advisor.security.SessionSecurityAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.io.IOException;
import java.util.Set;

/**
 * Spring Security configuration with RBAC and CSRF protection (T-06).
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "TRACE", "OPTIONS");

    private final SessionSecurityAuthenticationFilter sessionSecurityAuthenticationFilter;

    @Value("${advisor.security.csrf.strict:true}")
    private boolean csrfStrict;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        CsrfTokenRequestAttributeHandler csrfRequestHandler = new CsrfTokenRequestAttributeHandler();
        csrfRequestHandler.setCsrfRequestAttributeName("_csrf");

        http
                .csrf(csrf -> csrf
                        .csrfTokenRequestHandler(csrfRequestHandler)
                        .requireCsrfProtectionMatcher(csrfProtectionMatcher())
                )
                .headers(headers -> headers
                        .frameOptions(frame -> frame.sameOrigin())
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/",
                                "/login",
                                "/register",
                                "/register/success",
                                "/logout",
                                "/forgot-password",
                                "/reset-password",
                                "/shared/**",
                                "/css/**",
                                "/js/**",
                                "/images/**",
                                "/favicon.ico",
                                "/error"
                        ).permitAll()
                        .requestMatchers("/advisor/**").hasAnyRole("ADVISOR", "ADMIN")
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll()
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint())
                        .accessDeniedHandler(accessDeniedHandler())
                )
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .addFilterBefore(sessionSecurityAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    private RequestMatcher csrfProtectionMatcher() {
        return request -> {
            if (!CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)) {
                return false;
            }
            if (SAFE_METHODS.contains(request.getMethod())) {
                return false;
            }
            if (isLogoutRequest(request)) {
                return false;
            }
            if (csrfStrict) {
                return true;
            }
            return "true".equalsIgnoreCase(request.getHeader("X-Enforce-Csrf"))
                    || request.getHeader("X-CSRF-TOKEN") != null
                    || request.getParameter("_csrf") != null;
        };
    }

    private AuthenticationEntryPoint authenticationEntryPoint() {
        return (request, response, authException) -> {
            if (isJsonRequest(request)) {
                writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED,
                        "Session expired. Please log in again.");
            } else {
                response.sendRedirect(request.getContextPath() + "/login");
            }
        };
    }

    private AccessDeniedHandler accessDeniedHandler() {
        return (request, response, accessDeniedException) -> {
            if (!isJsonRequest(request) && isLogoutRequest(request)) {
                SecurityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    try {
                        session.invalidate();
                    } catch (IllegalStateException ignored) {
                        // Already invalidated
                    }
                }
                response.sendRedirect(request.getContextPath() + "/login");
                return;
            }
            if (isJsonRequest(request)) {
                writeJsonError(response, HttpServletResponse.SC_FORBIDDEN,
                        "Access denied.");
            } else {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Access denied");
            }
        };
    }

    private boolean isLogoutRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }
        return "/logout".equals(uri);
    }

    private boolean isJsonRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String accept = request.getHeader("Accept");
        return uri.startsWith("/api/")
                || uri.startsWith("/dashboard/chat")
                || uri.startsWith("/planner/cart")
                || uri.startsWith("/planner/roadmap")
                || uri.startsWith("/planner/drafts")
                || uri.startsWith("/planner/courses")
                || uri.startsWith("/planner/catalog")
                || uri.startsWith("/planner/enrolled")
                || uri.startsWith("/planner/curriculum-graph")
                || uri.startsWith("/gpa/simulate")
                || uri.startsWith("/gpa/target")
                || uri.startsWith("/advisor/drafts")
                || (accept != null && accept.contains("application/json"));
    }

    private void writeJsonError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
