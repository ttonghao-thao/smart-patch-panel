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

    @GetMapping("/cascades")
    public List<PanelMonitoring.Cascade> cascades() {
        return monitoring.cascades();
    }

    @GetMapping("/{id}/cascade")
    public PanelMonitoring.Cascade cascade(@PathVariable long id) {
        return monitoring.cascade(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public record Placement(Integer port, Integer position) {}

    @PutMapping("/{id}/panels/{rowId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','OPERATOR')")
    @Transactional
    public void place(@PathVariable long id, @PathVariable long rowId, @RequestBody Placement input) {
        save(id,input.port(),new Confirmation(rowId,input.position()));
    }

    public record Confirmation(Long panelRowId, Integer position) {}

    @PutMapping("/{id}/{port}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    @Transactional
    public void confirm(@PathVariable long id, @PathVariable int port, @RequestBody Confirmation input) {
        save(id,port,input);
    }

    private void save(long id,Integer port,Confirmation input) {
        if ((port!=null && port != 1) || (input.position()!=null &&
            (input.position()<1 || input.position()>128 || input.panelRowId()==null))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"管理口仅支持 1，安装位置需在 1 至 128 内");
        }
        if (jdbc.queryForList("select id from dtu_controllers where id=? and not archived for update",id).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (port!=null) jdbc.update("insert into dtu_management_ports values (?,?) on conflict do nothing",id,port);
        if (input.panelRowId()==null) return;
        int changed = jdbc.update("""
            update dtu_panels set management_port=?,confirmed_position=?,topology_updated_at=now()
            where id=? and dtu_id=? and active and not exists (
                select 1 from dtu_panels where dtu_id=? and confirmed_position=?
                and active and id<>?)
            """,port,input.position(),input.panelRowId(),id,id,input.position(),input.panelRowId());
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"归属已变更或安装位置已占用");
    }
}
