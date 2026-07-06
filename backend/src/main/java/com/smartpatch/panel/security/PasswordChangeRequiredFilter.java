package com.smartpatch.panel.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    private static final int STATUS_PASSWORD_CHANGE_REQUIRED = 428;
    private static final Set<String> ALLOWED_PATHS = Set.of(
        "/api/auth/login",
        "/api/auth/me",
        "/api/auth/change-password",
        "/api/maps/upload",
        "/api/health"
    );

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        if (requiresPasswordChange(request)) {
            response.sendError(STATUS_PASSWORD_CHANGE_REQUIRED, "Password change required");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean requiresPasswordChange(HttpServletRequest request) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return false;
        }
        String path = request.getRequestURI();
        if (ALLOWED_PATHS.contains(path) || path.startsWith("/uploads/")) {
            return false;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Object principal = authentication == null ? null : authentication.getPrincipal();
        return principal instanceof UserPrincipal userPrincipal
            && Boolean.TRUE.equals(userPrincipal.getUser().getPasswordChangeRequired());
    }
}
