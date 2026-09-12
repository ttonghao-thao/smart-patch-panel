package com.smartpatch.panel.controller;

import com.smartpatch.panel.security.WebSocketTicketService;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/realtime")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class RealtimeTicketController {

    private final WebSocketTicketService ticketService;

    @PostMapping("/tickets")
    public Map<String, Object> ticket(Principal principal) {
        WebSocketTicketService.IssuedTicket issued = ticketService.issue(principal);
        return Map.of("ticket", issued.ticket(), "expiresInSeconds", issued.expiresInSeconds());
    }
}
