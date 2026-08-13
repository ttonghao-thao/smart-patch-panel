package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsCommandDispatchService;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Formal business entry for a relation's desired mapping, separate from protocol test tools. */
@RestController
@RequestMapping("/api/nms/port-relations")
@RequiredArgsConstructor
public class NmsMappingSyncController {

    private final NmsCommandDispatchService commandDispatchService;

    @PostMapping("/{relationId}/sync-to-dtu")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> sync(@PathVariable Long relationId, Principal principal) {
        return commandDispatchService.syncRelationToDtu(relationId, principal == null ? "system" : principal.getName());
    }
}
