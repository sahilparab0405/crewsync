package com.crewsync.auth;

import com.crewsync.shared.GlobalExceptionHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Set;

/**
 * Blocks all operational mutating API requests (POST, PUT, PATCH, DELETE) under /api/v1/
 * when running in read-only public demo mode.
 *
 * Registered inside SecurityFilterChain AFTER AuthorizationFilter so authentication (401)
 * and correlation ID headers are always applied first.
 */
public class DemoReadOnlyFilter extends OncePerRequestFilter {

    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final ObjectMapper objectMapper;

    public DemoReadOnlyFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String method = request.getMethod();
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }

        boolean isApiRoute = uri.startsWith("/api/v1/");
        boolean isAuthRoute = uri.equals("/api/v1/auth") || uri.startsWith("/api/v1/auth/");
        if (isApiRoute && !isAuthRoute && MUTATING_METHODS.contains(method)) {
            ProblemDetail pd = GlobalExceptionHandler.buildProblem(
                    HttpStatus.FORBIDDEN,
                    "DEMO_READ_ONLY",
                    "This public demo is read-only to preserve the seeded Harbour Hearth Bistro scenarios."
            );
            response.setStatus(HttpStatus.FORBIDDEN.value());
            response.setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write(objectMapper.writeValueAsString(pd));
            return;
        }

        filterChain.doFilter(request, response);
    }
}
