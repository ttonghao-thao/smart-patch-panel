package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsTopologyService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/nms-topology")
@RequiredArgsConstructor
public class NmsTopologyController {

    private final NmsTopologyService topologyService;

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        return topologyService.overview();
    }

    @GetMapping("/relation-status")
    public Map<String, Object> relationStatus(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String status
    ) {
        return topologyService.relationStatus(current, size, keyword, status);
    }

    @GetMapping("/rs485-topology")
    public List<Map<String, Object>> rs485Topology(@RequestParam(required = false) Long dtuId) {
        return topologyService.rs485Topology(dtuId);
    }
}
