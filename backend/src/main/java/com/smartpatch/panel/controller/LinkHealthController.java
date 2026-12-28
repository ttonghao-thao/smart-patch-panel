package com.smartpatch.panel.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/link-health")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class LinkHealthController {
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;

    @org.springframework.beans.factory.annotation.Value("${app.link-verification.panel-stale-after:5m}")
    private java.time.Duration panelAge = java.time.Duration.ofMinutes(5);

    @GetMapping
    public Map<String,Object> search(@RequestParam(required=false) Long linkId,
            @RequestParam(required=false) Long devicePortId, @RequestParam(required=false) Long pointId,
            @RequestParam(required=false) Long dtuId, @RequestParam(required=false) Long trapId,
            @RequestParam(required=false) Long macEventId, @RequestParam(required=false) Long alertId,
            @RequestParam(defaultValue="") String status, @RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="1") int current, @RequestParam(defaultValue="20") int size)
            throws JsonProcessingException {
        if (!List.of("","FAULT","WARNING","NORMAL","UNKNOWN").contains(status) || current<1 || size<1 || size>100 || q.length()>160)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请核对诊断状态、位置和分页参数");
        var params = new MapSqlParameterSource().addValue("size",size).addValue("offset",(current-1L)*size);
        String where = " where true";
        if (linkId!=null) { where+=" and l.planned_link_id=:link"; params.addValue("link",linkId); }
        if (pointId!=null) { where+=" and l.info_point_id=:point"; params.addValue("point",pointId); }
        if (devicePortId!=null) { where+=" and l.port_a_id=:port"; params.addValue("port",devicePortId); }
        if (dtuId!=null) { where+=" and l.dtu_id=:dtu"; params.addValue("dtu",dtuId); }
        if (!status.isEmpty()) { where+=" and coalesce(h.status,'UNKNOWN')=:status"; params.addValue("status",status); }
        if (!q.isBlank()) { where+=" and strpos(lower(l.location),lower(:q))>0"; params.addValue("q",q.trim()); }
        if (trapId!=null) {
            params.addValue("trap",trapId);
            where+=" and exists(select from link_event_correlations c where c.planned_link_id=l.planned_link_id"
                + " and c.plan_version=l.plan_version and c.trap_id=:trap)";
        }
        if (macEventId!=null) {
            params.addValue("event",macEventId);
            where+="""
                 and exists(select from nms_mac_events e where e.id=:event and e.event_time>=l.plan_version
                   and (e.detail_json->>'planned_link_id'=l.planned_link_id::text
                     or (e.detail_json->>'planned_link_id' is null and e.device_port_id=l.port_a_id)))
                """;
        }
        if (alertId!=null) {
            params.addValue("alert",alertId);
            where+="""
                 and exists(select from alerts a where a.id=:alert and a.first_seen_at>=l.plan_version and (
                    (a.source_type='PLANNED_LINK' and a.source_id=l.planned_link_id)
                    or (a.source_type='SWITCH_PORT' and a.source_id=l.switch_port_id)
                    or (a.source_type='PATCH_PANEL_PORT' and a.source_id=l.panel_source_id)
                    or (a.source_type='DTU' and a.source_id=l.dtu_id)
                    or (a.source_type='MAC_EVENT' and exists(select from nms_mac_events e where e.id=a.source_id
                        and e.detail_json->>'planned_link_id'=l.planned_link_id::text))))
                """;
        }
        var rows = jdbc.queryForList("""
            with matches as (
                select l.planned_link_id,l.info_point_id,l.location,l.rack_id,l.port_a_id,l.plan_version,
                    coalesce(h.status,'UNKNOWN') as status,h.computed_at,h.evidence
                from link_endpoints l left join link_health_states h on h.planned_link_id=l.planned_link_id
                    and h.plan_version=l.plan_version and h.computed_at>now()-interval '1 minute'
            """+where+"""
            ), page as (
                select * from matches order by case status when 'FAULT' then 1 when 'WARNING' then 2
                    when 'UNKNOWN' then 3 else 4 end,planned_link_id limit :size offset :offset
            )
            select p.planned_link_id,p.info_point_id,
                (select count(*) from access_tree t where t.link_id=p.planned_link_id) as registered_count,
                p.location,p.rack_id,p.port_a_id,p.status,p.computed_at,
                loc.panel_type,plan.wiring_confirmed_at,plan.wiring_confirmed_by,
                loc.panel_rack_id,loc.port_b_id,loc.cross_rack,loc.switch_path,loc.panel_path,loc.link_domain,loc.controlling_dtu_id,
                p.evidence::text as evidence,(select count(*) from matches) as total,
                (select json_agg(t)::text from (select c.*, trap.port_check_diagnostic from link_event_correlations c
                    left join switch_traps trap on trap.id=c.trap_id
                    where c.planned_link_id=p.planned_link_id and c.plan_version=p.plan_version
                    order by c.observed_at desc,c.id desc limit 10) t) as timeline
            from page p join planned_port_links plan on plan.id=p.planned_link_id
            left join rack_link_locations loc on loc.id=p.planned_link_id
            """,params);
        com.smartpatch.panel.rack.PortLinkStatusService.attachRfid(jdbc.getJdbcTemplate(), rows, panelAge);
        for (var row : rows) {
            row.put("evidence",mapper.readTree(row.get("evidence")==null ? "{}" : (String)row.get("evidence")));
            row.put("timeline",mapper.readTree(row.get("timeline")==null ? "[]" : row.get("timeline").toString()));
        }
        var related = alertId==null ? List.of() : jdbc.queryForList("""
            select a.id,a.title,a.lifecycle_status,a.recovered_at,a.parent_alert_id,a.first_seen_at
            from alerts selected join alerts a on a.id=coalesce(selected.parent_alert_id,selected.id)
                or a.parent_alert_id=coalesce(selected.parent_alert_id,selected.id)
            where selected.id=:alert order by a.parent_alert_id nulls first,a.id
            """,params);
        var history = trapId==null && macEventId==null ? List.of() : jdbc.queryForList("""
            select c.planned_link_id,c.plan_version,c.location,c.diagnosis,c.observed_at,c.port_check,trap.port_check_diagnostic,
                c.fact_id,c.trap_id,c.mac_event_id,c.uid,c.mac
            from link_event_correlations c left join switch_traps trap on trap.id=c.trap_id where
            """+(trapId!=null ? "c.trap_id=:trap" : "c.mac_event_id=:event")+" order by c.observed_at desc limit 10",params);
        return Map.of("rows",rows,"total",rows.isEmpty()?0:rows.get(0).get("total"),"alerts",related,"history",history);
    }
}
