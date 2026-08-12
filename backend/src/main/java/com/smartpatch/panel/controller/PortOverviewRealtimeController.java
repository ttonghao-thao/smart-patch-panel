package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.PortOverviewEventBroadcaster;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/port-overview/events")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PortOverviewRealtimeController {

    private final PortOverviewEventBroadcaster broadcaster;

    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(Principal principal) {
        SseEmitter emitter = broadcaster.connect(principal == null ? null : principal.getName());
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noCache())
            .header("X-Accel-Buffering", "no")
            .header("Content-Encoding", "identity")
            .body(emitter);
    }
}
