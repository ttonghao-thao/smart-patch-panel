package com.smartpatch.panel.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import com.smartpatch.panel.service.NmsTopologyService;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/dtus")
@RequiredArgsConstructor
public class NmsDtuPortalController {

    private final JdbcTemplate jdbcTemplate;
    private final NmsTopologyService topologyService;
    private final NmsCommandDispatchService commandDispatchService;
    private final MqttClientConfigService mqttClientConfigService;
    private final ObjectMapper objectMapper;

    @GetMapping
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String keyword
    ) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        String from = dtuLocationFromSql();
        String where = keyword == null || keyword.isBlank()
            ? ""
            : """
             where d.code ilike ?
                or d.name ilike ?
                or d.ip_address ilike ?
                or d.serial_no ilike ?
                or d.customer_id ilike ?
                or b.name ilike ?
                or f.name ilike ?
                or rm.code ilike ?
                or rm.name ilike ?
                or rk.code ilike ?
                or rk.name ilike ?
            """;
        Object[] countArgs = where.isEmpty() ? new Object[]{} : likeArgs(keyword);
        Long total = jdbcTemplate.queryForObject("select count(*) " + from + where, Long.class, countArgs);
        Object[] queryArgs = where.isEmpty()
            ? new Object[]{safeSize, offset}
            : queryArgs(keyword, safeSize, offset);
        return Map.of(
            "records",
            jdbcTemplate.queryForList(dtuLocationSelectSql() + where + " order by d.id desc limit ? offset ?", queryArgs),
            "total",
            total == null ? 0 : total,
            "current",
            safeCurrent,
            "size",
            safeSize
        );
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return dtuDetail(id);
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        String code = requiredText(body, "code", "DTU 编码不能为空");
        String name = requiredText(body, "name", "DTU 名称不能为空");
        String customerId = requiredText(body, "customerId", "请选择租户 ID");
        requireActiveCustomer(customerId);
        try {
            Long id = jdbcTemplate.queryForObject(
                """
                insert into dtu_controllers(code, name, ip_address, customer_id, remark, online_status, alarm_status, mqtt_connected, created_at, updated_at)
                values (?, ?, ?, ?, ?, 'UNKNOWN', 'NORMAL', false, now(), now())
                returning id
                """,
                Long.class,
                code,
                name,
                nullableText(body, "ipAddress", "ip_address"),
                customerId,
                nullableText(body, "remark")
            );
            return detail(id);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "同一 customer_id 下 DTU 编码已存在", e);
        }
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String name = requiredText(body, "name", "DTU 名称不能为空");
        String customerId = requiredText(body, "customerId", "请选择租户 ID");
        requireActiveCustomer(customerId);
        int updated;
        try {
            updated = jdbcTemplate.update(
                """
                update dtu_controllers
                set name = ?,
                    ip_address = ?,
                    customer_id = ?,
                    remark = ?,
                    updated_at = now()
                where id = ?
                """,
                name,
                nullableText(body, "ipAddress", "ip_address"),
                customerId,
                nullableText(body, "remark"),
                id
            );
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "同一 customer_id 下 DTU 编码已存在", e);
        }
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在");
        }
        return dtuDetail(id);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id) {
        int deleted = jdbcTemplate.update("delete from dtu_controllers where id = ?", id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在");
        }
        return Map.of("deleted", deleted);
    }

    @PostMapping("/{id}/location")
    public Map<String, Object> bindLocation(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Long rackId = requiredLong(body, "rackId", "请选择机柜");
        Integer uPosition = requiredInt(body, "uPosition", "请输入 U 位");
        Map<String, Object> rack = jdbcTemplate.queryForMap(
            """
            select rk.id as rack_id, rk.code as rack_code, rk.name as rack_name, rk.capacity_u
            from racks rk
            where rk.id = ?
            """,
            rackId
        );
        int capacityU = intValue(rack.get("capacity_u"), 42);
        if (uPosition < 1 || uPosition > capacityU) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "U 位必须在机柜容量范围内");
        }
        int updated = jdbcTemplate.update(
            "update dtu_controllers set rack_id = ?, u_position = ?, updated_at = now() where id = ?",
            rackId,
            uPosition,
            id
        );
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在");
        }
        return dtuDetail(id);
    }

    @DeleteMapping("/{id}/location")
    public Map<String, Object> clearLocation(@PathVariable Long id) {
        int updated = jdbcTemplate.update("update dtu_controllers set rack_id = null, u_position = null, updated_at = now() where id = ?", id);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在");
        }
        return dtuDetail(id);
    }

    @GetMapping("/{id}/rs485-chain")
    public Map<String, Object> rs485Chain(@PathVariable Long id) {
        return Map.of("records", topologyService.rs485Topology(id));
    }

    @GetMapping("/{id}/registers")
    public Map<String, Object> registers(@PathVariable Long id, @RequestParam(defaultValue = "50") int size) {
        String code = dtuCode(id);
        int safeSize = Math.min(Math.max(size, 1), 200);
        return Map.of("records", jdbcTemplate.queryForList(
            """
            select msg_id,
                   customer_id,
                   dtu_code,
                   payload #>> '{payload,firmware_version}' as firmware_version,
                   payload #>> '{payload,hardware_version}' as hardware_version,
                   payload #>> '{payload,panel_count}' as panel_count,
                   payload #>> '{payload,network_type}' as network_type,
                   payload #>> '{payload,signal_strength}' as signal_strength,
                   payload #>> '{payload,uptime}' as uptime,
                   received_at
            from mqtt_messages
            where dtu_code = ? and topic like ?
            order by received_at desc
            limit ?
            """,
            code,
            "%/dtu/" + code + "/register",
            safeSize
        ));
    }

    @GetMapping("/{id}/status-records")
    public Map<String, Object> statusRecords(@PathVariable Long id, @RequestParam(defaultValue = "50") int size) {
        String code = dtuCode(id);
        int safeSize = Math.min(Math.max(size, 1), 200);
        return Map.of("records", jdbcTemplate.queryForList(
            """
            select msg_id,
                   customer_id,
                   dtu_code,
                   payload #>> '{payload,network_status}' as network_status,
                   payload #>> '{payload,online}' as online,
                   payload #>> '{payload,mqtt_connected}' as mqtt_connected,
                   payload #>> '{payload,rs485_status}' as rs485_status,
                   payload #>> '{payload,panel_online}' as panel_online,
                   payload #>> '{payload,panel_offline}' as panel_offline,
                   payload #>> '{payload,reason}' as reason,
                   received_at
            from mqtt_messages
            where dtu_code = ? and topic like ?
            order by received_at desc
            limit ?
            """,
            code,
            "%/dtu/" + code + "/status",
            safeSize
        ));
    }

    @GetMapping("/{id}/env-readings")
    public Map<String, Object> envReadings(@PathVariable Long id, @RequestParam(defaultValue = "50") int size) {
        int safeSize = Math.min(Math.max(size, 1), 200);
        return Map.of("records", jdbcTemplate.queryForList(
            """
            select id, dtu_id, temperature, humidity, sensor_update_time, created_at
            from dtu_env_readings
            where dtu_id = ?
            order by coalesce(sensor_update_time, created_at) desc
            limit ?
            """,
            id,
            safeSize
        ));
    }

    @PostMapping("/{id}/query-status")
    public Map<String, Object> queryStatus(@PathVariable Long id) {
        return commandDispatchService.dispatchDtuCommand(id, "QUERY_DTU_STATUS", "dtu", objectMapper.createObjectNode(), "operator");
    }

    @PostMapping("/{id}/query-env-sensor")
    public Map<String, Object> queryEnvSensor(@PathVariable Long id) {
        return commandDispatchService.dispatchDtuCommand(id, "QUERY_ENV_SENSOR", "all", objectMapper.createObjectNode(), "operator");
    }

    @PostMapping("/{id}/query-jumpers")
    public Map<String, Object> queryJumpers(@PathVariable Long id) {
        return commandDispatchService.dispatchDtuCommand(id, "QUERY_JUMPER_STATUS", "all", objectMapper.createObjectNode(), "operator");
    }

    private Object[] likeArgs(String keyword) {
        String like = "%" + keyword.trim() + "%";
        return new Object[]{like, like, like, like, like, like, like, like, like, like, like};
    }

    private Object[] queryArgs(String keyword, int safeSize, int offset) {
        String like = "%" + keyword.trim() + "%";
        return new Object[]{like, like, like, like, like, like, like, like, like, like, like, safeSize, offset};
    }

    private String dtuCode(Long id) {
        return jdbcTemplate.queryForObject("select code from dtu_controllers where id = ?", String.class, id);
    }

    private void requireActiveCustomer(String customerId) {
        if (!mqttClientConfigService.isCustomerAllowed(customerId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "租户 ID 未在 MQTT 客户端配置中启用");
        }
    }

    private Map<String, Object> dtuDetail(Long id) {
        return jdbcTemplate.queryForMap(dtuLocationSelectSql() + " where d.id = ?", id);
    }

    private String dtuLocationSelectSql() {
        return """
            select d.*,
                   b.name as building_name,
                   f.name as floor_name,
                   f.floor_no,
                   rm.code as room_code,
                   rm.name as room_name,
                   rk.code as rack_code,
                   rk.name as rack_name,
                   concat_ws('｜',
                       nullif(b.name, ''),
                       nullif(f.name, ''),
                       nullif(concat_ws(' / ', nullif(rm.code, ''), nullif(rm.name, '')), ''),
                       nullif(concat_ws(' / ', nullif(rk.code, ''), nullif(rk.name, '')), ''),
                       case when d.u_position is null then null else 'U' || d.u_position end
                   ) as display_location
            """ + dtuLocationFromSql();
    }

    private String dtuLocationFromSql() {
        return """
            from dtu_controllers d
            left join racks rk on rk.id = d.rack_id
            left join rooms rm on rm.id = rk.room_id
            left join floors f on f.id = rm.floor_id
            left join buildings b on b.id = f.building_id
            """;
    }

    private String requiredText(Map<String, Object> body, String key, String message) {
        String value = nullableText(body, key);
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return value;
    }

    private Long requiredLong(Map<String, Object> body, String key, String message) {
        Object value = body == null ? null : body.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message, e);
        }
    }

    private Integer requiredInt(Map<String, Object> body, String key, String message) {
        Object value = body == null ? null : body.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message, e);
        }
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return fallback;
        }
        return Integer.parseInt(String.valueOf(value));
    }

    private String nullableText(Map<String, Object> body, String... keys) {
        Map<String, Object> safeBody = body == null ? new HashMap<>() : body;
        for (String key : keys) {
            Object value = safeBody.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value).trim();
            }
        }
        return null;
    }
}
