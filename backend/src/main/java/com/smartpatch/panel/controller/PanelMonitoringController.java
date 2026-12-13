package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.PanelMonitoring;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/dtu-ports")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class PanelMonitoringController {
    private final JdbcTemplate jdbc;
    private final PanelMonitoring monitoring;

    @GetMapping
    public List<PanelMonitoring.Bus> ports(@RequestParam(required=false) Long dtuId) {
        return monitoring.load(dtuId);
    }

    public record Confirmation(Long panelRowId, Integer position) {}

    @PutMapping("/{id}/{port}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    @Transactional
    public void confirm(@PathVariable long id, @PathVariable int port, @RequestBody Confirmation input) {
        if (port < 1 || port > 128 || (input.position()!=null &&
            (input.position()<1 || input.position()>128 || input.panelRowId()==null))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"管理口及顺序需在 1 至 128 内");
        }
        if (jdbc.queryForList("select id from dtu_controllers where id=? and not archived for update",id).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.update("insert into dtu_management_ports values (?,?) on conflict do nothing",id,port);
        if (input.panelRowId()==null) return;
        int changed = jdbc.update("""
            update dtu_panels set management_port=?,confirmed_position=?,topology_updated_at=now()
            where id=? and dtu_id=? and active and not exists (
                select 1 from dtu_panels where dtu_id=? and management_port=? and confirmed_position=?
                and active and id<>?)
            """,port,input.position(),input.panelRowId(),id,id,port,input.position(),input.panelRowId());
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"归属已变更或顺序已占用");
    }
}
