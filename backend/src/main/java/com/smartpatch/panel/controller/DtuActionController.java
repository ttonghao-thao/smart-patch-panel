package com.smartpatch.panel.controller;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/dtus")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
public class DtuActionController {

    @PostMapping("/{id}/heartbeat")
    public Map<String, Object> heartbeat(
        @PathVariable Long id,
        @RequestParam(defaultValue = "ONLINE") String onlineStatus,
        @RequestParam(defaultValue = "heartbeat ok") String message
    ) {
        throw new ResponseStatusException(
            HttpStatus.GONE,
            "HTTP 心跳写入入口已停用，DTU在线状态只接受经过校验的MQTT上报"
        );
    }
}
