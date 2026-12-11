package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsSnmpPollingService;
import com.smartpatch.panel.service.NmsVctService;
import com.smartpatch.panel.service.OperationsQuery;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.Date;
import java.util.Map;
import java.util.LinkedHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NmsSwitchPortalController {

    private final JdbcTemplate jdbcTemplate;
    private final NmsSnmpPollingService snmpPollingService;
    private final NmsVctService vctService;
    private final NmsOperationAuditService operationAuditService;

    private static final String SWITCH_FIELDS = """
        sw.id, sw.customer_id, coalesce(sw.switch_code, device.device_id) as switch_code,
        coalesce(sw.switch_name, device.device_id) as switch_name,
        coalesce(device.ip_address, sw.mgmt_ip) as mgmt_ip, coalesce(device.vendor, sw.vendor) as vendor,
        coalesce(device.model, sw.model) as model, sw.sys_name, sw.sys_descr, sw.sys_object_id,
        case when device.id is null then sw.snmp_version else device.snmp_version end as snmp_version,
        sw.snmp_profile_id, sw.mib_profile_id, coalesce(device.rack_id, sw.rack_id) as rack_id,
        coalesce(device.start_u, sw.u_position) as u_position, rack.code as rack_code, rack.name as rack_name,
        coalesce(sw.online_status, 'UNKNOWN') as online_status, sw.last_poll_time, sw.last_successful_poll_at,
        sw.polling_enabled, sw.remark, sw.created_at, sw.updated_at, device.id as device_id, device.device_id as device_code,
        model.panel_image_url, model.standard_width as panel_width, model.standard_height as panel_height,
        coalesce(device.status, 'ACTIVE') = 'ACTIVE'
            and nullif(btrim(coalesce(device.ip_address, sw.mgmt_ip)), '') is not null
            and lower(btrim(case when device.id is null then sw.snmp_version else device.snmp_version end)) in ('v1', 'v2c')
            and nullif(btrim(case when device.id is null then sw.snmp_community else device.snmp_community end), '') is not null as snmp_ready
        """;

    private static final String SWITCH_SOURCE = """
        from nms_switches sw left join devices device on device.id = sw.device_id
        left join device_models model on model.id = device.model_id
        left join racks rack on rack.id = coalesce(device.rack_id, sw.rack_id)
        """;

    private static final String ASSET_SOURCE = """
        from devices device left join nms_switches sw on sw.device_id = device.id
        left join device_models model on model.id = device.model_id
        left join racks rack on rack.id = coalesce(device.rack_id, sw.rack_id)
        """;

    @GetMapping("/api/switches")
    public Map<String, Object> switches(
        @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String keyword
    ) {
        return switchSearch(keyword).page(jdbcTemplate, SWITCH_FIELDS, SWITCH_SOURCE, "sw.id desc", current, size, 200);
    }

    @GetMapping("/api/switches/assets")
    public Map<String, Object> switchAssets(
        @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String keyword, @RequestParam(defaultValue = "false") boolean snmpOnly
    ) {
        var query = switchSearch(keyword).and("upper(device.device_type) = 'SWITCH' and device.status = 'ACTIVE'");
        if (snmpOnly) {
            query.and("""
                nullif(btrim(device.ip_address), '') is not null
                and lower(btrim(device.snmp_version)) in ('v1', 'v2c')
                and nullif(btrim(device.snmp_community), '') is not null
                and coalesce(sw.polling_enabled, true)
                """);
        }
        return query.page(jdbcTemplate, SWITCH_FIELDS, ASSET_SOURCE, "device.id desc", current, size, 200);
    }

    private OperationsQuery switchSearch(String keyword) {
        return new OperationsQuery().contains("""
            concat_ws(' ', sw.switch_code, sw.switch_name, sw.sys_name, device.device_id,
                           coalesce(device.ip_address, sw.mgmt_ip), coalesce(device.vendor, sw.vendor), coalesce(device.model, sw.model))
            """, keyword);
    }

    @GetMapping("/api/switches/{id}")
    public Map<String, Object> switchDetail(@PathVariable Long id) {
        return switchRecord(SWITCH_SOURCE, "where sw.id = ?", id);
    }

    @GetMapping("/api/switches/assets/{id}")
    public Map<String, Object> assetDetail(@PathVariable Long id) {
        return switchRecord(ASSET_SOURCE, "where device.id = ? and upper(device.device_type) = 'SWITCH'", id);
    }

    private Map<String, Object> switchRecord(String source, String where, Long id) {
        return jdbcTemplate.queryForList("select " + SWITCH_FIELDS + source + where, id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "交换机不存在"));
    }

    @PostMapping("/api/switches/{id}/discover")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> discover(@PathVariable Long id, Principal principal) {
        return pollAndAudit(id, "SWITCH_SNMP_DISCOVER", "交换机发现", principal);
    }

    @PostMapping("/api/switches/{id}/poll")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> poll(@PathVariable Long id, Principal principal) {
        return pollAndAudit(id, "SWITCH_SNMP_POLL", "交换机 SNMP 采集", principal);
    }

    @ExceptionHandler(NmsSnmpPollingService.CollectionFailure.class)
    public ResponseEntity<Map<String, Object>> collectionFailure(
        NmsSnmpPollingService.CollectionFailure failure, HttpServletRequest request
    ) {
        HttpStatus status = HttpStatus.BAD_GATEWAY;
        return ResponseEntity.status(status).body(Map.of(
            "timestamp", new Date(),
            "status", status.value(),
            "error", status.getReasonPhrase(),
            "path", request.getRequestURI(),
            "message", failure.getReason()
        ));
    }

    private static final String PORT_SOURCE = """
        from ports port join devices device on device.id = port.device_id
        left join nms_switches sw on sw.device_id = device.id
        left join nms_switch_ports observed on observed.switch_id = sw.id
            and observed.device_port_id = port.id and observed.status <> 'STALE'
        left join device_model_ports geometry on geometry.id = port.model_port_id and geometry.model_id = device.model_id
        """;
    private static final String PORT_FIELDS = """
        port.id, port.id as device_port_id, port.port_id, port.port_name,
        port.port_type as asset_port_type, port.status as asset_port_status,
        observed.id as nms_switch_port_id, observed.if_index, observed.if_name, observed.if_descr, observed.if_type, observed.port_no,
        observed.admin_status, observed.oper_status, observed.speed_mbps, observed.mac_count, observed.last_mac,
        observed.last_poll_time, observed.binding_method, observed.medium_type, observed.physical_interface,
        geometry.x_percent, geometry.y_percent, geometry.width_percent, geometry.height_percent,
        case when observed.id is null then 'UNCOLLECTED'
             when sw.online_status <> 'ONLINE' or sw.last_successful_poll_at is null
                or observed.last_poll_time is distinct from sw.last_successful_poll_at
                or sw.last_successful_poll_at <= now() - interval '30 minutes'
             then 'STALE' else 'BOUND' end as collection_status,
        (observed.id is not null and sw.online_status = 'ONLINE' and observed.physical_interface
          and observed.last_poll_time = sw.last_successful_poll_at and sw.last_successful_poll_at > now() - interval '30 minutes'
          and observed.medium_type = 'COPPER'
          and nullif(btrim(coalesce(observed.if_name, observed.port_no)), '') is not null) as vct_ready
        """;

    @GetMapping("/api/switches/{id}/ports")
    public Map<String, Object> ports(@PathVariable Long id) {
        return portList(switchDetail(id));
    }

    @GetMapping("/api/switches/assets/{id}/ports")
    public Map<String, Object> assetPorts(@PathVariable Long id) {
        return portList(assetDetail(id));
    }

    private Map<String, Object> portList(Map<String, Object> sw) {
        var ports = jdbcTemplate.queryForList("select " + PORT_FIELDS + PORT_SOURCE
            + " where device.id = ? order by port.port_id, port.id", sw.get("device_id"));
        var observed = jdbcTemplate.queryForMap("""
            select count(*) as total, count(*) filter (where device_port_id is null) as unmatched
            from nms_switch_ports where switch_id = ? and status <> 'STALE'
            """, sw.get("id"));
        return Map.of("records", ports, "configuredPortCount", ports.size(),
            "collectedInterfaceCount", observed.get("total"), "unmatchedInterfaceCount", observed.get("unmatched"),
            "boundPortCount", ports.stream().filter(row -> row.get("nms_switch_port_id") != null).count());
    }

    @GetMapping("/api/switches/device-ports/{id}/context")
    public Map<String, Object> portContext(@PathVariable Long id, @RequestParam(required = false) Long switchId) {
        var query = new OperationsQuery().equal("port.id", id).equal("sw.id", switchId)
            .and("upper(device.device_type) = 'SWITCH'");
        var context = jdbcTemplate.queryForList("""
            select port.id as device_port_id, port.port_name, device.id as device_id, device.device_id as device_code,
                   device.rack_id, rack.name as rack_name, sw.id as switch_id
            """ + PORT_SOURCE + " left join racks rack on rack.id = device.rack_id" + query.where(), query.arguments())
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "配置端口不存在或不属于该交换机"));
        var result = new LinkedHashMap<>(context);
        result.put("links", jdbcTemplate.queryForList("""
            select link.id, link.link_label, link.rack_id, link.info_point_id, point.code as info_point_code,
                   point.room_id, point.floor_id, link.port_b_id as panel_port_id
            from planned_port_links link left join info_points point on point.id = link.info_point_id
            where link.status = 'ACTIVE' and link.port_a_id = ? order by link.id
            """, id));
        return result;
    }

    @GetMapping("/api/switches/{id}/observed-ports")
    public Map<String, Object> observedPorts(@PathVariable Long id,
        @RequestParam(defaultValue = "false") boolean unmatchedOnly) {
        var query = new OperationsQuery().equal("switch_id", id).and("status <> 'STALE'");
        if (unmatchedOnly) {
            query.and("device_port_id is null");
        }
        return Map.of("records", jdbcTemplate.queryForList("""
            select id, customer_id, switch_id, device_port_id, if_index, if_name, if_descr, if_type, port_no,
                   port_type, admin_status, oper_status, speed_mbps, vlan_id, lldp_remote, mac_count, last_mac,
                   last_poll_time, status, remark, created_at, updated_at, binding_method, physical_interface, medium_type,
                   case when physical_interface is false then 'NON_PHYSICAL' else 'UNBOUND' end as unmatched_reason
            from nms_switch_ports
            """ + query.where() + " order by if_index nulls last, id", query.arguments()));
    }

    @GetMapping("/api/switches/{id}/mac-table")
    public Map<String, Object> macTable(@PathVariable Long id, @RequestParam(defaultValue = "100") int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 500);
        return Map.of("records", jdbcTemplate.queryForList("""
            select s.*, p.if_name, p.port_no from nms_mac_snapshots s
            left join nms_switch_ports p on p.id = s.switch_port_id
            where s.switch_id = ? order by s.snapshot_time desc, s.id desc limit ?
            """, id, safeLimit));
    }

    @GetMapping("/api/switches/{id}/mac-snapshot")
    public Map<String, Object> macSnapshot(@PathVariable Long id,
        @RequestParam(defaultValue = "1") int current, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String mac, @RequestParam(required = false) Integer vlan,
        @RequestParam(required = false) Long devicePortId, @RequestParam(required = false) Long switchPortId) {
        var sw = switchDetail(id);
        Object snapshot = sw.get("last_successful_poll_at");
        String source = """
            from nms_mac_snapshots snapshot
            left join nms_switch_ports observed on observed.id = snapshot.switch_port_id and observed.switch_id = snapshot.switch_id
            left join ports port on port.id = snapshot.device_port_id and port.device_id = (select device_id from nms_switches where id = snapshot.switch_id)
            """;
        var query = new OperationsQuery().equal("snapshot.switch_id", id)
            .equal("snapshot.snapshot_time", snapshot).equal("snapshot.vlan_id", vlan)
            .equal("port.id", devicePortId).equal("observed.id", switchPortId)
            .contains(OperationsQuery.macExpression("snapshot.mac_address"), OperationsQuery.normalizedMac(mac));
        if (snapshot == null) {
            return Map.of("records", java.util.List.of(), "total", 0, "current", current, "size", size, "collected", false);
        }
        var payload = new LinkedHashMap<>(query.page(jdbcTemplate, """
            snapshot.id, snapshot.mac_address, snapshot.vlan_id, snapshot.snapshot_time, snapshot.source, snapshot.scan_job_id,
            observed.id as switch_port_id, observed.if_name, port.id as device_port_id, port.port_name
            """, source,
            "snapshot.mac_address, snapshot.id", current, size, 200));
        payload.put("snapshotAt", snapshot);
        payload.put("collected", true);
        payload.put("summary", jdbcTemplate.queryForMap("""
            select count(distinct regexp_replace(upper(btrim(mac_address)), '[:.-]', '', 'g')) as mac_count,
                   count(distinct switch_port_id) as learned_interfaces
            from nms_mac_snapshots where switch_id = ? and snapshot_time = ?
            """, id, snapshot));
        return payload;
    }

    @GetMapping("/api/switch-ports/{id}")
    public Map<String, Object> switchPortDetail(@PathVariable Long id) {
        return jdbcTemplate.queryForMap(
            """
            select sp.*, sw.switch_code, sw.switch_name, sw.mgmt_ip
            from nms_switch_ports sp
            join nms_switches sw on sw.id = sp.switch_id
            where sp.id = ?
            """,
            id
        );
    }

    @PostMapping("/api/switch-ports/{id}/vct-test")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
    public Map<String, Object> vctTest(
        @PathVariable Long id,
        @RequestParam(defaultValue = "false") boolean impactConfirmed,
        Principal principal
    ) {
        return vctService.requestManualTest(
            id,
            "MANUAL",
            principal == null ? "system" : principal.getName(),
            impactConfirmed
        );
    }

    private Map<String, Object> pollAndAudit(Long id, String action, String actionName, Principal principal) {
        String operator = principal == null ? "system" : principal.getName();
        try {
            Map<String, Object> result = snmpPollingService.pollSwitch(id);
            operationAuditService.log(operator, action, "SWITCH", id, result, "SUCCESS", actionName + "完成");
            return result;
        } catch (RuntimeException error) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            operationAuditService.log(operator, action, "SWITCH", id, Map.of("switchId", id), "FAILED", message);
            throw error;
        }
    }

}
