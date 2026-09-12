package com.smartpatch.panel.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.security.Principal;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class WebSocketTicketServiceTest {

    @Test
    void ticketIsShortLivedAndCanOnlyBeConsumedOnce() {
        WebSocketTicketService service = new WebSocketTicketService(Duration.ofSeconds(30));
        Principal principal = () -> "operator-one";

        WebSocketTicketService.IssuedTicket issued = service.issue(principal);

        assertEquals(30, issued.expiresInSeconds());
        assertNotNull(issued.ticket());
        assertEquals("operator-one", service.consume(issued.ticket()).getName());
        assertNull(service.consume(issued.ticket()));
    }

    @Test
    void missingTicketDoesNotCreateAPrincipal() {
        WebSocketTicketService service = new WebSocketTicketService(Duration.ofSeconds(30));

        assertNull(service.consume(null));
        assertNull(service.consume(""));
        assertNull(service.consume("not-issued"));
    }
}
