package com.smartpatch.panel.topology;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NetworkTopologyController {
    private final TopologyQueryService service;

    @GetMapping("/api/nms/topology/graph")
    public TopologyQueryService.Graph graph() {
        return service.graph();
    }
}
