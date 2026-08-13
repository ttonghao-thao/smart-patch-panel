package com.smartpatch.panel.controller;

import com.smartpatch.panel.phase2.AlertService;
import com.smartpatch.panel.phase2.CsvResponse;
import com.smartpatch.panel.nms.NmsAlertLifecycleService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alerts")
@RequiredArgsConstructor
public class AlertCenterController {

    private final JdbcTemplate jdbcTemplate;
    private final AlertService alertService;
    private final NmsAlertLifecycleService lifecycleService;

    @GetMapping
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) Integer limit,
        @RequestParam(required = false) String status
    ) {
        int safeCurrent = Math.max(current, 1);
        int requestedSize = limit == null ? size : limit;
        int safeSize = Math.min(Math.max(requestedSize, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        String where = status == null || status.isBlank()
            ? ""
            : " where status = ? or lifecycle_status = ?";
        Long total = where.isEmpty()
            ? jdbcTemplate.queryForObject("select count(*) from alerts", Long.class)
            : jdbcTemplate.queryForObject("select count(*) from alerts" + where, Long.class, status, status);
        Object[] args = where.isEmpty() ? new Object[]{safeSize, offset} : new Object[]{status, status, safeSize, offset};
        return Map.of(
            "records",
            jdbcTemplate.queryForList("select * from alerts" + where + " order by coalesce(last_seen_at, created_at) desc, id desc limit ? offset ?", args),
            "total",
            total == null ? 0 : total,
            "current",
            safeCurrent,
            "size",
            safeSize
        );
    }

    @PostMapping("/{id}/ack")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> ack(@PathVariable Long id, @RequestParam(defaultValue = "system") String operator) {
        return alertService.transition(id, "acknowledged", "ACK", operator, "告警已确认");
    }

    @PostMapping("/{id}/ignore")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> ignore(@PathVariable Long id, @RequestParam(defaultValue = "system") String operator) {
        return alertService.transition(id, "ignored", "IGNORE", operator, "告警已忽略");
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> resolve(@PathVariable Long id, @RequestParam(defaultValue = "system") String operator) {
        return alertService.transition(id, "resolved", "RESOLVE", operator, "告警已处理");
    }

    @PostMapping("/{id}/process")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> process(@PathVariable Long id, @RequestParam(defaultValue = "system") String operator) {
        return lifecycleService.transition(id, "process", operator, "告警处理中");
    }

    @PostMapping("/{id}/recover")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> recover(@PathVariable Long id, @RequestParam(defaultValue = "system") String operator) {
        return lifecycleService.transition(id, "recover", operator, "告警已恢复");
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> close(@PathVariable Long id, @RequestParam(defaultValue = "system") String operator) {
        return lifecycleService.transition(id, "close", operator, "告警已关闭");
    }

    @GetMapping("/{id}/detail")
    public Map<String, Object> detail(@PathVariable Long id) {
        Map<String, Object> result = new LinkedHashMap<>(lifecycleService.detail(id));
        String sourceType = String.valueOf(result.get("source_type"));
        Object sourceId = result.get("source_id");
        if ("PATCH_PANEL_PORT".equals(sourceType) && sourceId instanceof Number number) {
            List<Map<String, Object>> location = jdbcTemplate.queryForList(
                """
                select port.id as "portId", port.port_id as "businessPortId", port.port_name as "portName",
                       device.id as "deviceId", device.device_id as "deviceCode", panel.panel_id as "panelId",
                       controller.code as "dtuCode", building.name as "buildingName", floor.name as "floorName",
                       room.name as "roomName", rack.name as "rackName"
                from nms_patch_panel_ports nms
                left join nms_patch_panels nms_panel on nms_panel.id = nms.patch_panel_id
                left join devices device on device.id = nms_panel.device_id
                left join ports port on port.device_id = device.id and port.port_id = nms.port_no
                left join dtu_panels panel on panel.device_id = device.id and panel.active = true
                left join dtu_controllers controller on controller.id = nms.dtu_id
                left join racks rack on rack.id = device.rack_id
                left join rooms room on room.id = rack.room_id
                left join floors floor on floor.id = room.floor_id
                left join buildings building on building.id = floor.building_id
                where nms.id = ?
                """, number.longValue());
            if (!location.isEmpty()) result.put("location", location.get(0));
        }
        result.put("ruleHits", jdbcTemplate.queryForList(
            "select rule_code, participant_port_ids, window_started_at, window_ended_at, evidence, created_at from nms_alert_rule_hits where alert_id = ? order by created_at desc", id));
        result.put("relatedEvents", jdbcTemplate.queryForList(
            """
            select fact.event_id, fact.event_type, fact.jumper_uid, fact.previous_jumper_uid, fact.payload_timestamp, fact.received_at
            from nms_patch_panel_event_facts fact
            join nms_alert_rule_hits hit on hit.source_event_fact_id = fact.id
            where hit.alert_id = ? order by fact.payload_timestamp desc nulls last, fact.id desc
            """, id));
        result.put("workOrders", jdbcTemplate.queryForList(
            "select id, order_no, status, assignee, priority, close_result, updated_at from work_orders where alert_id = ? order by id desc", id));
        return result;
    }

    @GetMapping("/{id}/actions")
    public Map<String, Object> actions(@PathVariable Long id) {
        return Map.of("records", lifecycleService.actions(id));
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        return Map.of(
            "unhandled", count("coalesce(lifecycle_status, 'ACTIVE') in ('ACTIVE', 'ACKED', 'PROCESSING')"),
            "acknowledged", count("coalesce(lifecycle_status, '') = 'ACKED'"),
            "critical", count("severity = 'critical' and coalesce(lifecycle_status, 'ACTIVE') not in ('IGNORED', 'RECOVERED', 'CLOSED')"),
            "total", count("1 = 1")
        );
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export() {
        StringBuilder csv = new StringBuilder("alert_no,alert_type,severity,title,status,last_seen_at\n");
        jdbcTemplate.queryForList("select alert_no, alert_type, severity, title, status, last_seen_at from alerts order by id desc")
            .forEach(row -> csv.append(row.get("alert_no")).append(",")
                .append(row.get("alert_type")).append(",")
                .append(row.get("severity")).append(",")
                .append(row.get("title")).append(",")
                .append(row.get("status")).append(",")
                .append(row.get("last_seen_at")).append("\n"));
        return CsvResponse.download("alerts-export.csv", csv.toString());
    }

    private Long count(String where) {
        return jdbcTemplate.queryForObject("select count(*) from alerts where " + where, Long.class);
    }
}
