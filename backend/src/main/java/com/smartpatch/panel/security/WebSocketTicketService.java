package com.smartpatch.panel.security;

import org.springframework.context.event.EventListener;
import java.security.Principal;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class WebSocketTicketService {

    private final ConcurrentMap<String, Ticket> tickets = new ConcurrentHashMap<>();
    private final long ttlNanos;

    public WebSocketTicketService(@Value("${app.security.websocket-ticket-ttl:30s}") Duration ttl) {
        this.ttlNanos = Math.max(Duration.ofSeconds(5).toNanos(), ttl.toNanos());
    }

    public IssuedTicket issue(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new IllegalArgumentException("Authenticated principal is required");
        }
        long now = System.nanoTime();
        tickets.entrySet().removeIf(entry -> entry.getValue().expiresAtNanos() - now <= 0);
        String value = UUID.randomUUID().toString();
        tickets.put(value, new Ticket(principal, now + ttlNanos));
        return new IssuedTicket(value, Duration.ofNanos(ttlNanos).toSeconds());
    }

    public Principal consume(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Ticket ticket = tickets.remove(value);
        if (ticket == null || ticket.expiresAtNanos() - System.nanoTime() <= 0) {
            return null;
        }
        return ticket.principal();
    }

    public record IssuedTicket(String ticket, long expiresInSeconds) {
    }

    private record Ticket(Principal principal, long expiresAtNanos) {
    }

    @EventListener
    public void revoke(AccountChanged change) {
        tickets.values().removeIf(ticket -> change.username().equals(ticket.principal().getName()));
    }
}
