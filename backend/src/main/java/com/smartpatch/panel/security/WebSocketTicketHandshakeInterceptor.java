package com.smartpatch.panel.security;

import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

@Component
@RequiredArgsConstructor
public class WebSocketTicketHandshakeInterceptor implements HandshakeInterceptor {

    static final String PRINCIPAL_ATTRIBUTE = WebSocketTicketHandshakeInterceptor.class.getName() + ".principal";

    private final WebSocketTicketService ticketService;

    @Override
    public boolean beforeHandshake(
        ServerHttpRequest request,
        ServerHttpResponse response,
        WebSocketHandler wsHandler,
        Map<String, Object> attributes
    ) {
        String ticket = UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams().getFirst("ticket");
        Principal principal = ticketService.consume(ticket);
        if (principal instanceof org.springframework.security.core.Authentication authentication
            && authentication.getPrincipal() instanceof UserPrincipal account
            && !MenuAccess.allows(account.getUser(), "GET", request.getURI().getPath().endsWith("/alerts") ? "/alerts" : "/racks")) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        if (principal == null) {
            if (response instanceof ServletServerHttpResponse servletResponse) {
                servletResponse.getServletResponse().setStatus(HttpStatus.UNAUTHORIZED.value());
            }
            return false;
        }
        attributes.put(PRINCIPAL_ATTRIBUTE, principal);
        return true;
    }

    @Override
    public void afterHandshake(
        ServerHttpRequest request,
        ServerHttpResponse response,
        WebSocketHandler wsHandler,
        Exception exception
    ) {
    }
}
