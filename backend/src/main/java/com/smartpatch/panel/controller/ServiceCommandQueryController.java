package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.ServiceCommandQueryService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/service/commands")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
@RequiredArgsConstructor
public class ServiceCommandQueryController {

    private final ServiceCommandQueryService service;

    @GetMapping
    public Map<String, Object> query(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String targetKind,
        @RequestParam(required = false) String commandType,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) Long buildingId,
        @RequestParam(required = false) Long floorId,
        @RequestParam(required = false) Long roomId,
        @RequestParam(required = false) Long rackId,
        @RequestParam(defaultValue = "createdAt") String timeField,
        @RequestParam(required = false) String start,
        @RequestParam(required = false) String end
    ) {
        return service.query(new ServiceCommandQueryService.QueryRequest(
            current, size, keyword, targetKind, commandType, status,
            buildingId, floorId, roomId, rackId, timeField, start, end
        ));
    }

    @GetMapping("/options")
    public Map<String, Object> options() {
        return service.options();
    }
}
