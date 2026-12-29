package com.smartpatch.panel.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import java.sql.Timestamp;
import java.time.Instant;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ops-monitor")
@RequiredArgsConstructor
public class OpsMonitorController {

    private final JdbcTemplate jdbcTemplate;
    private final NmsCommandDispatchService commandDispatchService;
    private final ObjectMapper objectMapper;

    @DeleteMapping("/dtus/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public void removeFromMonitor(@PathVariable long id) {
        int changed = jdbcTemplate.update("""
            update dtu_controllers set monitor_hidden=true
            where id=? and not archived and not monitor_hidden and online_status = 'OFFLINE'
            """,id);
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"DTU 已上线或已移出监控列表，请刷新");
    }

    @GetMapping("/customer-options")
    public Map<String, Object> customerOptions() {
        return Map.of("records", jdbcTemplate.queryForList("""
            select distinct customer_id, enabled, status from mqtt_client_configs
            where enabled and customer_id is not null order by customer_id
            """));
    }

    @GetMapping(value = "/dtus", params = "view=monitor")
    public Map<String, Object> monitorDtus() {
        return Map.of("records", jdbcTemplate.queryForList("""
            select id, code, customer_id, online_status, monitor_hidden
            from dtu_controllers
            where archived = false and not monitor_hidden
            order by coalesce(heartbeat_time, last_register_at, updated_at, created_at) desc, id desc
            """));
    }

    @GetMapping("/dtus")
    public Map<String, Object> dtus() {
        return Map.of("records", jdbcTemplate.queryForList(
            """
            select id,
                   code,
                   name,
                   ip_address,
                   customer_id,
                   remark,
                   record_source,
                   discovery_request_id,
                   discovered_at,
                   firmware_version,
                   hardware_version,
                   network_type,
                   signal_strength,
                   online_status, monitor_hidden,
                   heartbeat_time,
                   panel_count,
                   panel_online,
                   panel_offline,
                   rs485_status,
                   coalesce(ota_state.ota_status, ota_response.ota_status) as ota_status,
                   ota_state.ota_progress,
                   coalesce(ota_command.target_firmware_version, ota_state.target_firmware_version, ota_response.target_firmware_version) as target_firmware_version,
                   ota_command.command_no as ota_command_no,
                   ota_command.command_status as ota_command_status,
                   ota_command.published_at as ota_published_at,
                   ota_state.received_at as ota_status_at,
                   ota_response.original_msg_id as ota_original_msg_id,
                   ota_response.success as ota_response_success,
                   ota_response.error_code as ota_error_code,
                   ota_response.error_message as ota_error_message,
                   ota_response.restart_required as ota_restart_required,
                   ota_response.received_at as ota_response_at
            from dtu_controllers d
            left join lateral (
                select c.command_no,
                       c.mqtt_msg_id,
                       c.status as command_status,
                       c.payload::jsonb #>> '{params,firmware_version}' as target_firmware_version,
                       c.published_at
                from commands c
                where c.command_type = 'OTA_UPGRADE'
                  and c.target_type = 'DTU'
                  and c.target_id = d.id
                order by coalesce(c.published_at, c.created_at) desc, c.id desc
                limit 1
            ) ota_command on true
            left join lateral (
                select mm.payload #>> '{payload,ota_status}' as ota_status,
                       mm.payload #>> '{payload,ota_progress}' as ota_progress,
                       mm.payload #>> '{payload,firmware_version}' as target_firmware_version,
                       mm.received_at
                from mqtt_messages mm
                where mm.dtu_code = d.code
                  and mm.customer_id = d.customer_id
                  and mm.topic like '%/dtu/' || d.code || '/status'
                  and mm.payload #>> '{payload,ota_status}' is not null
                  and (ota_command.published_at is null or mm.received_at >= ota_command.published_at)
                  and (
                      ota_command.target_firmware_version is null
                      or mm.payload #>> '{payload,firmware_version}' = ota_command.target_firmware_version
                  )
                order by mm.received_at desc
                limit 1
            ) ota_state on true
            left join lateral (
                select mm.payload #>> '{payload,original_msg_id}' as original_msg_id,
                       mm.payload #>> '{payload,success}' as success,
                       mm.payload #>> '{payload,result,ota_status}' as ota_status,
                       mm.payload #>> '{payload,result,firmware_version}' as target_firmware_version,
                       mm.payload #>> '{payload,result,restart_required}' as restart_required,
                       mm.payload #>> '{payload,error_code}' as error_code,
                       mm.payload #>> '{payload,error_message}' as error_message,
                       mm.received_at
                from mqtt_messages mm
                where mm.dtu_code = d.code
                  and mm.customer_id = d.customer_id
                  and mm.topic like '%/dtu/' || d.code || '/response'
                  and mm.payload #>> '{payload,command}' = 'OTA_UPGRADE'
                  and (
                      ota_command.mqtt_msg_id is null
                      or mm.payload #>> '{payload,original_msg_id}' = ota_command.mqtt_msg_id
                  )
                order by mm.received_at desc
                limit 1
            ) ota_response on true
            where d.archived = false
            order by coalesce(heartbeat_time, last_register_at, updated_at, created_at) desc, id desc
            """
        ));
    }

    @GetMapping("/dtus/{id}/snapshot")
    public Map<String, Object> snapshot(@PathVariable Long id) {
        Map<String, Object> dtu = jdbcTemplate.queryForMap(
            """
            select id,
                   code,
                   name,
                   customer_id,
                   record_source,
                   discovery_request_id,
                   discovered_at,
                   firmware_version,
                   hardware_version,
                   network_type,
                   signal_strength,
                   online_status,
                   heartbeat_time,
                   totals.registered as panel_count,
                   totals.connected as panel_online,
                   totals.disconnected as panel_offline,
                   rs485_status,
                   uptime_ms,
                   last_register_at,
                   offline_reason
            from dtu_controllers d
            cross join lateral (
                select count(*)::integer as registered,
                       count(*) filter(where communication='ONLINE')::integer as connected,
                       count(*) filter(where communication='OFFLINE')::integer as disconnected
                from dtu_monitor_panels where dtu_id=d.id
            ) totals
            where id = ? and archived = false
            """,
            id
        );
        Map<String, Object> status = first(jdbcTemplate.queryForList(
            """
            select cpu_usage,
                   memory_usage,
                   hardware_temperature,
                   network_status,
                   mqtt_connected,
                   rs485_status,
                   panel_online,
                   panel_offline,
                   sample_time
            from dtu_status_metric_readings
            where dtu_id = ?
            order by sample_time desc
            limit ?
            """,
            id,
            1
        ));
        Map<String, Object> env = first(jdbcTemplate.queryForList(
            """
            select temperature as environment_temperature,
                   humidity,
                   coalesce(sensor_update_time, created_at) as sample_time
            from dtu_env_readings
            where dtu_id = ?
            order by coalesce(sensor_update_time, created_at) desc
            limit ?
            """,
            id,
            1
        ));
        Map<String, Object> device = ordered();
        device.put("id", dtu.get("id"));
        device.put("deviceId", dtu.get("code"));
        device.put("customerId", dtu.get("customer_id"));
        device.put("firmwareVersion", dtu.get("firmware_version"));
        device.put("hardwareVersion", dtu.get("hardware_version"));
        device.put("networkType", dtu.get("network_type"));
        device.put("signalStrength", dtu.get("signal_strength"));
        device.put("onlineStatus", dtu.get("online_status"));
        device.put("heartbeatTime", iso(dtu.get("heartbeat_time")));
        device.put("panelCount", dtu.get("panel_count"));
        int panelCount = number(dtu.get("panel_count"));
        boolean online = "ONLINE".equalsIgnoreCase(String.valueOf(dtu.get("online_status")));
        int panelOnline = online ? Math.min(panelCount, Math.max(0, number(dtu.get("panel_online")))) : 0;
        device.put("panelOnline", panelOnline);
        int offline = online ? number(dtu.get("panel_offline")) : 0;
        device.put("panelOffline", offline);
        device.put("panelUnknown", panelCount - panelOnline - offline);
        device.put("rs485Status", dtu.get("rs485_status"));
        device.put("uptimeMs", currentUptime(dtu, online));
        device.put("uptimeInvalid", numberLong(dtu.get("uptime_ms")) >= 1_000_000_000_000L);
        device.put("offlineReason", dtu.get("offline_reason"));

        Map<String, Object> latest = ordered();
        latest.put("cpuUsage", status.get("cpu_usage"));
        latest.put("memoryUsage", status.get("memory_usage"));
        latest.put("hardwareTemperature", status.get("hardware_temperature"));
        latest.put("networkStatus", status.get("network_status"));
        latest.put("mqttConnected", status.get("mqtt_connected"));
        latest.put("statusSampleTime", iso(status.get("sample_time")));
        latest.put("environmentTemperature", env.get("environment_temperature"));
        latest.put("humidity", env.get("humidity"));
        latest.put("envSampleTime", iso(env.get("sample_time")));

        Map<String, Object> result = ordered();
        result.put("device", device);
        result.put("latest", latest);
        return result;
    }

    @GetMapping("/dtus/{id}/trend")
    public Map<String, Object> trend(
        @PathVariable Long id,
        @RequestParam(defaultValue = "1h") String range,
        @RequestParam(required = false) Long end
    ) {
        RangeSpec spec = RangeSpec.of(range, end);
        List<Map<String, Object>> hardware = jdbcTemplate.queryForList(
            """
            with buckets as (
                select generate_series(%s, %s, %s) as sample_time
            ), aggregated as (
                select %s as sample_time,
                       round(avg(cpu_usage)::numeric, 2) as cpu_usage,
                       round(avg(memory_usage)::numeric, 2) as memory_usage,
                       round(avg(hardware_temperature)::numeric, 2) as hardware_temperature
                from dtu_status_metric_readings
                where dtu_id = ? and sample_time >= %s and sample_time < %s
                group by 1
            )
            select buckets.sample_time, aggregated.cpu_usage, aggregated.memory_usage, aggregated.hardware_temperature
            from buckets left join aggregated using (sample_time)
            order by buckets.sample_time
            """.formatted(spec.startSql(), spec.endSql(), spec.stepSql(), spec.bucketSql(), spec.lowerBoundSql(), spec.endSql()),
            id
        );
        List<Map<String, Object>> environment = jdbcTemplate.queryForList(
            """
            with buckets as (
                select generate_series(%s, %s, %s) as sample_time
            ), aggregated as (
                select %s as sample_time,
                       round(avg(temperature)::numeric, 2) as environment_temperature,
                       round(avg(humidity)::numeric, 2) as humidity
                from dtu_env_readings
                where dtu_id = ? and coalesce(sensor_update_time, created_at) >= %s and coalesce(sensor_update_time, created_at) < %s
                group by 1
            )
            select buckets.sample_time, aggregated.environment_temperature, aggregated.humidity
            from buckets left join aggregated using (sample_time)
            order by buckets.sample_time
            """.formatted(spec.startSql(), spec.endSql(), spec.stepSql(), spec.envBucketSql(), spec.lowerBoundSql(), spec.endSql()),
            id
        );
        Map<String, Object> result = ordered();
        result.put("range", spec.range());
        result.put("hardware", hardware);
        result.put("environment", environment);
        return result;
    }

    @PostMapping("/dtus/{id}/refresh")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> refresh(@PathVariable Long id, Principal principal) {
        String operator = principal == null ? "system" : principal.getName();
        Map<String, Object> statusCommand = commandDispatchService.dispatchDtuCommand(
            id,
            "QUERY_DTU_STATUS",
            "dtu",
            objectMapper.createObjectNode(),
            operator
        );
        Map<String, Object> envCommand = commandDispatchService.dispatchDtuCommand(
            id,
            "QUERY_ENV_SENSOR",
            "all",
            objectMapper.createObjectNode(),
            operator
        );
        return Map.of("statusCommand", statusCommand, "envCommand", envCommand);
    }

    private Map<String, Object> first(List<Map<String, Object>> rows) {
        return rows.isEmpty() ? ordered() : rows.get(0);
    }

    private Map<String, Object> ordered() {
        return new LinkedHashMap<>();
    }

    private Object coalesce(Object primary, Object fallback) {
        return primary == null ? fallback : primary;
    }

    private int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private long numberLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private long currentUptime(Map<String, Object> dtu, boolean online) {
        long baseline = numberLong(dtu.get("uptime_ms"));
        if (!online || baseline <= 0 || baseline >= 1_000_000_000_000L) {
            return baseline;
        }
        Object registered = dtu.get("last_register_at");
        if (registered instanceof Timestamp timestamp) {
            return baseline + Math.max(0, System.currentTimeMillis() - timestamp.getTime());
        }
        return baseline;
    }

    private String iso(Object value) {
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().toString();
        }
        if (value instanceof Instant instant) {
            return instant.toString();
        }
        return value == null ? null : String.valueOf(value);
    }

    private record RangeSpec(
        String range,
        String windowSql,
        String startSql,
        String endSql,
        String stepSql,
        String bucketSql,
        String envBucketSql,
        String lowerBoundSql
    ) {
        static RangeSpec of(String range, Long endEpochMillis) {
            return switch (range == null ? "" : range) {
                case "24h" -> hourly("24h", "interval '24 hours'", "hour", endEpochMillis);
                case "7d" -> hourly("7d", "interval '7 days'", "hour", endEpochMillis);
                default -> minute("1h", "interval '1 hour'", endEpochMillis);
            };
        }

        private static RangeSpec minute(String range, String window, Long endEpochMillis) {
            if (endEpochMillis == null) {
                return new RangeSpec(range, window,
                    "date_trunc('minute', now() - " + window + ") + interval '1 minute'",
                    "date_trunc('minute', now())",
                    "interval '1 minute'",
                    "date_trunc('minute', sample_time)",
                    "date_trunc('minute', coalesce(sensor_update_time, created_at))",
                    "now() - " + window
                );
            }
            String endExpr = "date_trunc('minute', to_timestamp(" + endEpochMillis + " / 1000.0))";
            return new RangeSpec(range, window,
                endExpr + " - " + window + " + interval '1 minute'",
                endExpr,
                "interval '1 minute'",
                "date_trunc('minute', sample_time)",
                "date_trunc('minute', coalesce(sensor_update_time, created_at))",
                endExpr + " - " + window
            );
        }

        private static RangeSpec hourly(String range, String window, String trunc, Long endEpochMillis) {
            if (endEpochMillis == null) {
                return new RangeSpec(range, window,
                    "date_trunc('" + trunc + "', now() - " + window + ") + interval '1 hour'",
                    "date_trunc('" + trunc + "', now())",
                    "interval '1 hour'",
                    "date_trunc('" + trunc + "', sample_time)",
                    "date_trunc('" + trunc + "', coalesce(sensor_update_time, created_at))",
                    "now() - " + window
                );
            }
            String endExpr = "date_trunc('" + trunc + "', to_timestamp(" + endEpochMillis + " / 1000.0))";
            return new RangeSpec(range, window,
                endExpr + " - " + window + " + interval '1 hour'",
                endExpr,
                "interval '1 hour'",
                "date_trunc('" + trunc + "', sample_time)",
                "date_trunc('" + trunc + "', coalesce(sensor_update_time, created_at))",
                endExpr + " - " + window
            );
        }
    }
}
