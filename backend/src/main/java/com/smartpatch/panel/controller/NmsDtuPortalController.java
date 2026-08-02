package com.smartpatch.panel.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.service.DtuFirmwarePackageService;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import com.smartpatch.panel.service.NmsTopologyService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/dtus")
@RequiredArgsConstructor
public class NmsDtuPortalController {

    private final JdbcTemplate jdbcTemplate;
    private final NmsTopologyService topologyService;
    private final NmsCommandDispatchService commandDispatchService;
    private final MqttClientConfigService mqttClientConfigService;
    private final DtuFirmwarePackageService firmwarePackageService;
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
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        String code = requiredText(body, "code", "DTU 编码不能为空");
        String name = requiredText(body, "name", "DTU 名称不能为空");
        String customerId = requiredText(body, "customerId", "请选择租户 ID");
        requireActiveCustomer(customerId);
        try {
            Long id = jdbcTemplate.queryForObject(
                """
                insert into dtu_controllers(code, name, ip_address, customer_id, remark, record_source, online_status, alarm_status, mqtt_connected, created_at, updated_at)
                values (?, ?, ?, ?, ?, 'CUSTOM', 'UNKNOWN', 'NORMAL', false, now(), now())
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
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireCustomDtu(id);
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
                  and record_source = 'CUSTOM'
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
            requireCustomDtu(id);
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在");
        }
        return dtuDetail(id);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> delete(@PathVariable Long id) {
        requireCustomDtu(id);
        int deleted = jdbcTemplate.update("delete from dtu_controllers where id = ? and record_source = 'CUSTOM'", id);
        if (deleted == 0) {
            requireCustomDtu(id);
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在");
        }
        return Map.of("deleted", deleted);
    }

    @PostMapping("/{id}/location")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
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
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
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
        DtuIdentity identity = dtuIdentity(id);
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
              and customer_id = ?
            order by received_at desc
            limit ?
            """,
            identity.code(),
            "%/dtu/" + identity.code() + "/register",
            identity.customerId(),
            safeSize
        ));
    }

    @GetMapping("/{id}/status-records")
    public Map<String, Object> statusRecords(@PathVariable Long id, @RequestParam(defaultValue = "50") int size) {
        DtuIdentity identity = dtuIdentity(id);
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
                   payload #>> '{payload,ota_status}' as ota_status,
                   payload #>> '{payload,ota_progress}' as ota_progress,
                   payload #>> '{payload,firmware_version}' as firmware_version,
                   payload #>> '{payload,reason}' as reason,
                   received_at
            from mqtt_messages
            where dtu_code = ? and topic like ?
              and customer_id = ?
            order by received_at desc
            limit ?
            """,
            identity.code(),
            "%/dtu/" + identity.code() + "/status",
            identity.customerId(),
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
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> queryStatus(@PathVariable Long id) {
        return commandDispatchService.dispatchDtuCommand(id, "QUERY_DTU_STATUS", "dtu", objectMapper.createObjectNode(), "operator");
    }

    @PostMapping("/{id}/query-env-sensor")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> queryEnvSensor(@PathVariable Long id) {
        return commandDispatchService.dispatchDtuCommand(id, "QUERY_ENV_SENSOR", "all", objectMapper.createObjectNode(), "operator");
    }

    @PostMapping("/{id}/query-jumpers")
    @PreAuthorize("hasAnyRole('ADMIN','OPERATOR')")
    public Map<String, Object> queryJumpers(@PathVariable Long id) {
        return commandDispatchService.dispatchDtuCommand(id, "QUERY_JUMPER_STATUS", "all", objectMapper.createObjectNode(), "operator");
    }

    @PostMapping(value = "/firmware/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> uploadFirmware(
        @RequestParam("file") MultipartFile file,
        @RequestParam(required = false) String publicBaseUrl,
        HttpServletRequest request
    ) throws IOException {
        String baseUrl = StringUtils.hasText(publicBaseUrl) ? publicBaseUrl.trim() : requestBaseUrl(request);
        return firmwarePackageService.parseAndStore(file, baseUrl).toMap();
    }

    @PostMapping("/{id}/ota-upgrade")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> otaUpgrade(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String firmwareUrl = requiredAnyText(body, "固件下载地址不能为空", "firmwareUrl", "firmware_url");
        URI firmwareUri;
        try {
            firmwareUri = URI.create(firmwareUrl);
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件下载地址格式不合法", error);
        }
        if (!("http".equalsIgnoreCase(firmwareUri.getScheme()) || "https".equalsIgnoreCase(firmwareUri.getScheme()))
            || !StringUtils.hasText(firmwareUri.getHost())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件下载地址必须使用 HTTP 或 HTTPS");
        }
        long fileSize = requiredAnyLong(body, "固件文件大小不能为空", "fileSize", "file_size");
        if (fileSize <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件文件大小必须大于 0");
        }
        String checksumType = requiredAnyText(body, "固件校验算法不能为空", "checksumType", "checksum_type")
            .toUpperCase(Locale.ROOT)
            .replace("-", "");
        if (!"MD5".equals(checksumType) && !"SHA256".equals(checksumType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "固件校验算法仅支持 MD5 或 SHA256");
        }
        String checksum = requiredAnyText(body, "固件校验值不能为空", "checksum");
        int checksumLength = "SHA256".equals(checksumType) ? 64 : 32;
        if (checksum.length() != checksumLength || !checksum.matches("[0-9a-fA-F]+")) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "固件校验值必须是 " + checksumLength + " 位十六进制字符串"
            );
        }
        ObjectNode params = objectMapper.createObjectNode();
        params.put("firmware_url", firmwareUrl);
        params.put("firmware_version", requiredAnyText(body, "目标固件版本不能为空", "firmwareVersion", "firmware_version"));
        params.put("file_size", fileSize);
        params.put("checksum", checksum);
        params.put("checksum_type", checksumType);
        params.put("force_upgrade", booleanValue(body, false, "forceUpgrade", "force_upgrade"));
        return commandDispatchService.dispatchDtuCommand(id, "OTA_UPGRADE", "dtu", params, "operator");
    }

    @GetMapping("/{id}/ota-status")
    public Map<String, Object> otaStatus(@PathVariable Long id) {
        Map<String, Object> dtu = jdbcTemplate.queryForMap(
            "select id, code, customer_id, firmware_version, hardware_version, online_status, heartbeat_time from dtu_controllers where id = ?",
            id
        );
        String code = String.valueOf(dtu.get("code"));
        String customerId = String.valueOf(dtu.get("customer_id"));
        Map<String, Object> command = first(jdbcTemplate.queryForList(
            """
            select command_no,
                   mqtt_msg_id,
                   status,
                   payload::jsonb #>> '{params,firmware_version}' as target_firmware_version,
                   published_at
            from commands
            where command_type = 'OTA_UPGRADE'
              and target_type = 'DTU'
              and target_id = ?
            order by coalesce(published_at, created_at) desc, id desc
            limit 1
            """,
            id
        ));
        Object publishedAt = command.get("published_at");
        String commandTargetVersion = nullableString(command.get("target_firmware_version"));
        String commandMessageId = nullableString(command.get("mqtt_msg_id"));
        Map<String, Object> status = first(jdbcTemplate.queryForList(
            """
            select payload #>> '{payload,ota_status}' as ota_status,
                   payload #>> '{payload,ota_progress}' as ota_progress,
                   payload #>> '{payload,firmware_version}' as target_firmware_version,
                   received_at
            from mqtt_messages
            where dtu_code = ?
              and topic like ?
              and customer_id = ?
              and payload #>> '{payload,ota_status}' is not null
              and (?::timestamp is null or received_at >= ?::timestamp)
              and (?::varchar is null or payload #>> '{payload,firmware_version}' = ?::varchar)
            order by received_at desc
            limit 1
            """,
            code,
            "%/dtu/" + code + "/status",
            customerId,
            publishedAt,
            publishedAt,
            commandTargetVersion,
            commandTargetVersion
        ));
        Map<String, Object> response = first(jdbcTemplate.queryForList(
            """
            select payload #>> '{payload,original_msg_id}' as original_msg_id,
                   payload #>> '{payload,success}' as success,
                   payload #>> '{payload,result,ota_status}' as ota_status,
                   payload #>> '{payload,result,firmware_version}' as target_firmware_version,
                   payload #>> '{payload,error_code}' as error_code,
                   payload #>> '{payload,error_message}' as error_message,
                   received_at
            from mqtt_messages
            where dtu_code = ?
              and topic like ?
              and customer_id = ?
              and payload #>> '{payload,command}' = 'OTA_UPGRADE'
              and (?::varchar is null or payload #>> '{payload,original_msg_id}' = ?::varchar)
            order by received_at desc
            limit 1
            """,
            code,
            "%/dtu/" + code + "/response",
            customerId,
            commandMessageId,
            commandMessageId
        ));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dtuId", dtu.get("id"));
        result.put("deviceId", code);
        result.put("currentFirmwareVersion", dtu.get("firmware_version"));
        result.put("hardwareVersion", dtu.get("hardware_version"));
        result.put("onlineStatus", dtu.get("online_status"));
        result.put("heartbeatTime", dtu.get("heartbeat_time"));
        result.put("otaStatus", coalesce(status.get("ota_status"), response.get("ota_status")));
        result.put("otaProgress", numberOrNull(status.get("ota_progress")));
        result.put("targetFirmwareVersion", coalesce(commandTargetVersion, coalesce(status.get("target_firmware_version"), response.get("target_firmware_version"))));
        result.put("commandNo", command.get("command_no"));
        result.put("commandStatus", command.get("status"));
        result.put("publishedAt", publishedAt);
        result.put("lastStatusAt", status.get("received_at"));
        result.put("lastResponse", response);
        return result;
    }

    private Object[] likeArgs(String keyword) {
        String like = "%" + keyword.trim() + "%";
        return new Object[]{like, like, like, like, like, like, like, like, like, like, like};
    }

    private Object[] queryArgs(String keyword, int safeSize, int offset) {
        String like = "%" + keyword.trim() + "%";
        return new Object[]{like, like, like, like, like, like, like, like, like, like, like, safeSize, offset};
    }

    private DtuIdentity dtuIdentity(Long id) {
        Map<String, Object> row = jdbcTemplate.queryForMap("select code, customer_id from dtu_controllers where id = ?", id);
        return new DtuIdentity(String.valueOf(row.get("code")), String.valueOf(row.get("customer_id")));
    }

    private Map<String, Object> first(List<Map<String, Object>> rows) {
        return rows.isEmpty() ? new LinkedHashMap<>() : rows.get(0);
    }

    private void requireActiveCustomer(String customerId) {
        if (!mqttClientConfigService.isCustomerAllowed(customerId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "租户 ID 未在 MQTT 客户端配置中启用");
        }
    }

    private void requireCustomDtu(Long id) {
        try {
            String recordSource = jdbcTemplate.queryForObject(
                "select record_source from dtu_controllers where id = ?",
                String.class,
                id
            );
            if (!"CUSTOM".equalsIgnoreCase(recordSource)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "通过 7.14 同步的 DTU 不允许编辑或删除");
            }
        } catch (EmptyResultDataAccessException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "DTU 不存在", e);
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
                   (
                       select mm.payload #>> '{payload,ota_status}'
                       from mqtt_messages mm
                       where mm.dtu_code = d.code
                         and mm.customer_id = d.customer_id
                         and mm.topic like '%/dtu/' || d.code || '/status'
                         and mm.payload #>> '{payload,ota_status}' is not null
                       order by mm.received_at desc
                       limit 1
                   ) as ota_status,
                   (
                       select mm.payload #>> '{payload,ota_progress}'
                       from mqtt_messages mm
                       where mm.dtu_code = d.code
                         and mm.customer_id = d.customer_id
                         and mm.topic like '%/dtu/' || d.code || '/status'
                         and mm.payload #>> '{payload,ota_status}' is not null
                       order by mm.received_at desc
                       limit 1
                   ) as ota_progress,
                   (
                       select mm.payload #>> '{payload,firmware_version}'
                       from mqtt_messages mm
                       where mm.dtu_code = d.code
                         and mm.customer_id = d.customer_id
                         and mm.topic like '%/dtu/' || d.code || '/status'
                         and mm.payload #>> '{payload,ota_status}' is not null
                       order by mm.received_at desc
                       limit 1
                   ) as target_firmware_version,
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

    private String requiredAnyText(Map<String, Object> body, String message, String... keys) {
        String value = nullableText(body, keys);
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return value;
    }

    private long requiredAnyLong(Map<String, Object> body, String message, String... keys) {
        Object value = firstValue(body, keys);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message, e);
        }
    }

    private boolean booleanValue(Map<String, Object> body, boolean fallback, String... keys) {
        Object value = firstValue(body, keys);
        if (value == null || String.valueOf(value).isBlank()) {
            return fallback;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        return "true".equalsIgnoreCase(String.valueOf(value)) || "1".equals(String.valueOf(value));
    }

    private Object firstValue(Map<String, Object> body, String... keys) {
        Map<String, Object> safeBody = body == null ? new HashMap<>() : body;
        for (String key : keys) {
            if (safeBody.containsKey(key)) {
                return safeBody.get(key);
            }
        }
        return null;
    }

    private Object coalesce(Object primary, Object fallback) {
        return primary == null ? fallback : primary;
    }

    private String nullableString(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
    }

    private Long numberOrNull(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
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

    private String requestBaseUrl(HttpServletRequest request) {
        return ServletUriComponentsBuilder.fromRequestUri(request)
            .replacePath(null)
            .replaceQuery(null)
            .build()
            .toUriString();
    }

    private record DtuIdentity(String code, String customerId) {
    }
}
