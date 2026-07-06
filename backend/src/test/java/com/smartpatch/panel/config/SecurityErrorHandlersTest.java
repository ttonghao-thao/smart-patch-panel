package com.smartpatch.panel.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

class SecurityErrorHandlersTest {

    private final SecurityErrorHandlers handlers = new SecurityErrorHandlers();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void accessDeniedForAnonymousUserReturnsUnauthorizedSoFrontendCanRelogin() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
            "key",
            "anonymousUser",
            AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")
        ));
        MockHttpServletResponse response = new MockHttpServletResponse();

        handlers.accessDeniedHandler().handle(new MockHttpServletRequest(), response, new AccessDeniedException("denied"));

        assertEquals(401, response.getStatus());
    }

    @Test
    void accessDeniedForAuthenticatedUserKeepsForbidden() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            "admin",
            null,
            AuthorityUtils.createAuthorityList("ROLE_ADMIN")
        ));
        MockHttpServletResponse response = new MockHttpServletResponse();

        handlers.accessDeniedHandler().handle(new MockHttpServletRequest(), response, new AccessDeniedException("denied"));

        assertEquals(403, response.getStatus());
    }
}
