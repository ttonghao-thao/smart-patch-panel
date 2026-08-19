package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.NmsSnmpPollingService;
import com.smartpatch.panel.service.NmsVctService;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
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

    @GetMapping("/api/switches")
    public Map<String, Object> switches(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String keyword
    ) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        String where = keyword == null || keyword.isBlank()
            ? ""
            : " where switch_code ilike ? or switch_name ilike ? or mgmt_ip ilike ? or vendor ilike ? or model ilike ?";
        Object[] countArgs = where.isEmpty() ? new Object[]{} : likeArgs(keyword, 5);
        Long total = jdbcTemplate.queryForObject("select count(*) from nms_switches" + where, Long.class, countArgs);
        Object[] queryArgs = where.isEmpty()
            ? new Object[]{safeSize, offset}
            : appendLimit(likeArgs(keyword, 5), safeSize, offset);
        return Map.of(
            "records",
            jdbcTemplate.queryForList("select * from nms_switches" + where + " order by id desc limit ? offset ?", queryArgs),
            "total",
            total == null ? 0 : total,
            "current",
            safeCurrent,
            "size",
            safeSize
        );
    }

    @GetMapping("/api/switches/{id}")
    public Map<String, Object> switchDetail(@PathVariable Long id) {
        return jdbcTemplate.queryForMap("select * from nms_switches where id = ?", id);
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

    @GetMapping("/api/switches/{id}/ports")
    public Map<String, Object> ports(@PathVariable Long id) {
        Map<String, Object> summary = jdbcTemplate.queryForMap(
            """
            select count(port.id) as configured_port_count,
                   count(observed.id) as bound_port_count,
                   (select count(*) from nms_switch_ports item
                    where item.switch_id = sw.id and item.status <> 'STALE') as collected_interface_count,
                   (select count(*) from nms_switch_ports item
                    where item.switch_id = sw.id and item.status <> 'STALE'
                      and item.device_port_id is null) as unmatched_interface_count
            from nms_switches sw
            left join ports port on port.device_id = sw.device_id
            left join nms_switch_ports observed
              on observed.switch_id = sw.id and observed.device_port_id = port.id and observed.status <> 'STALE'
            where sw.id = ?
            group by sw.id
            """,
            id
        );
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select port.id, port.id as device_port_id, port.port_id, port.port_name,
                       port.port_type as asset_port_type, port.status as asset_port_status,
                       observed.id as nms_switch_port_id, observed.if_index, observed.if_name,
                       observed.if_descr, observed.if_type, observed.port_no,
                       observed.admin_status, observed.oper_status, observed.speed_mbps,
                       observed.mac_count, observed.last_mac, observed.last_poll_time,
                       observed.binding_method, observed.medium_type, observed.physical_interface,
                       case when observed.id is null then 'UNCOLLECTED' else 'BOUND' end as collection_status,
                       (observed.id is not null and observed.physical_interface = true
                         and observed.medium_type = 'COPPER'
                         and nullif(trim(coalesce(observed.if_name, observed.port_no)), '') is not null) as vct_ready
                from nms_switches sw
                join ports port on port.device_id = sw.device_id
                left join nms_switch_ports observed
                  on observed.switch_id = sw.id and observed.device_port_id = port.id and observed.status <> 'STALE'
                where sw.id = ?
                order by port.port_id, port.id
                """,
                id
            ),
            "configuredPortCount", summary.get("configured_port_count"),
            "boundPortCount", summary.get("bound_port_count"),
            "collectedInterfaceCount", summary.get("collected_interface_count"),
            "unmatchedInterfaceCount", summary.get("unmatched_interface_count")
        );
    }

    @GetMapping("/api/switches/{id}/observed-ports")
    public Map<String, Object> observedPorts(@PathVariable Long id) {
        return Map.of("records", jdbcTemplate.queryForList(
            "select * from nms_switch_ports where switch_id = ? and status <> 'STALE' order by coalesce(if_index, 999999), id",
            id
        ));
    }

    @GetMapping("/api/switches/{id}/mac-table")
    public Map<String, Object> macTable(@PathVariable Long id, @RequestParam(defaultValue = "100") int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 500);
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                """
                select s.*, p.if_name, p.port_no
                from nms_mac_snapshots s
                left join nms_switch_ports p on p.id = s.switch_port_id
                where s.switch_id = ?
                order by s.snapshot_time desc
                limit ?
                """,
                id,
                safeLimit
            )
        );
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

    private Object[] likeArgs(String keyword, int count) {
        String like = "%" + keyword.trim() + "%";
        Object[] args = new Object[count];
        for (int i = 0; i < count; i++) {
            args[i] = like;
        }
        return args;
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

    private Object[] appendLimit(Object[] args, int size, int offset) {
        Object[] result = new Object[args.length + 2];
        System.arraycopy(args, 0, result, 0, args.length);
        result[args.length] = size;
        result[args.length + 1] = offset;
        return result;
    }
}
