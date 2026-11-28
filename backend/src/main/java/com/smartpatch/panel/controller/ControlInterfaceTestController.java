package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.ControlInterfaceTestService;
import com.smartpatch.panel.service.ControlInterfaceTestService.CommandRequest;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/system/control-interface-test")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
@RequiredArgsConstructor
public class ControlInterfaceTestController {

    private final ControlInterfaceTestService service;

    @GetMapping("/options")
    public Map<String, Object> options() {
        return service.options();
    }

    @GetMapping("/dtus/{dtuId}/topology")
    public Map<String, Object> topology(@PathVariable Long dtuId) {
        return service.topology(dtuId);
    }

    @PostMapping("/commands")
    public Map<String, Object> execute(@RequestBody CommandRequest request, Principal principal) {
        return service.execute(request, principal == null ? "system" : principal.getName());
    }

    @GetMapping("/commands/{commandId}")
    public Map<String, Object> commandStatus(@PathVariable Long commandId) {
        return service.commandStatusWithResponses(commandId);
    }
}
