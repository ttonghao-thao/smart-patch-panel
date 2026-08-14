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
        return Map.of(
            "records",
            jdbcTemplate.queryForList(
                "select * from nms_switch_ports where switch_id = ? order by coalesce(if_index, 999999), id",
                id
            )
        );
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
