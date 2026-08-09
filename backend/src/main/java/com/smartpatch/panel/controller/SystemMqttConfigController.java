package com.smartpatch.panel.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.smartpatch.panel.mqtt.MqttBrokerUri;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttConfigChangedEvent;
import com.smartpatch.panel.mqtt.MqttConnectivityTester;
import com.smartpatch.panel.mqtt.MqttProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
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
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/system/mqtt-configs")
@RequiredArgsConstructor
public class SystemMqttConfigController {

    private final JdbcTemplate jdbcTemplate;
    private final MqttProperties properties;
    private final MqttClientConfigService configService;
    private final MqttConnectivityTester connectivityTester;
    private final ApplicationEventPublisher eventPublisher;

    @GetMapping
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "10") int size,
        @RequestParam(required = false) String keyword
    ) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        List<Object> params = new ArrayList<>();
        String where = "";
        if (StringUtils.hasText(keyword)) {
            where = " where client_id ilike ? or broker_uri ilike ? or root_topic ilike ? or customer_id ilike ?";
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }
        Long total = jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs" + where, Long.class, params.toArray());
        params.add(safeSize);
        params.add(offset);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            selectColumns() + where + " order by id desc limit ? offset ?",
            params.toArray()
        );
        return Map.of("records", records, "total", total == null ? 0 : total, "current", safeCurrent, "size", safeSize);
    }

    @GetMapping("/defaults")
    public Map<String, Object> defaults() {
        return Map.of(
            "client_id", required(properties.getClientId(), "环境变量中的客户端 ID 不能为空"),
            "broker_uri", normalizeBrokerUri(properties.getBrokerUri()),
            "username", nullable(properties.getUsername()) == null ? "" : nullable(properties.getUsername()),
            "root_topic", required(properties.getRootTopic(), "环境变量中的根 Topic 不能为空"),
            "customer_id", valueOrEmpty(properties.getDefaultCustomerId()),
            "enabled", false
        );
    }

    @PostMapping
    @Transactional
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> create(@Valid @RequestBody MqttConfigRequest request) {
        // client_id 默认取环境变量，但允许为不同 Broker/租户录入独立客户端 ID；
        // 唯一性由 uk_mqtt_client_configs_client_id_ci + assertUniqueClientId 双重校验。
        String envClientId = required(properties.getClientId(), "环境变量中的客户端 ID 不能为空");
        String clientId = StringUtils.hasText(request.clientId())
            ? request.clientId().trim()
            : envClientId;
        Values values = values(request, true);
        assertUniqueClientId(clientId, null);
        assertUniqueCustomerId(values.customerId(), null);
        try {
            if (values.enabled()) {
                configService.deactivateOtherConfigs(null);
            }
            Long id = jdbcTemplate.queryForObject(
                """
                    insert into mqtt_client_configs(
                        config_name, broker_uri, client_id, username, password, root_topic, customer_id,
                        customer_type, qos, keep_alive_seconds, clean_session, tls_enabled, enabled, status, remark
                    ) values (?, ?, ?, ?, ?, ?, ?, 1, ?, 60, true, false, ?, ?, ?)
                    returning id
                    """,
                Long.class,
                values.customerId() == null ? "MQTT-未绑定租户" : "MQTT-" + values.customerId(),
                values.brokerUri(),
                clientId,
                values.username(),
                values.password(),
                values.rootTopic(),
                values.customerId(),
                properties.getQos(),
                values.enabled(),
                values.enabled() ? "ACTIVE" : "INACTIVE",
                "通过系统配置页面维护；手动新增的用户配置（customer_type=1）"
            );
            Map<String, Object> created = requireConfig(id);
            eventPublisher.publishEvent(new MqttConfigChangedEvent(id, "CREATE"));
            return created;
        } catch (DataIntegrityViolationException ex) {
            throw integrityConflict(ex);
        }
    }

    @PutMapping("/{id}")
    @Transactional
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody MqttConfigRequest request) {
        Map<String, Object> existing = requireConfig(id);
        Values values = values(request, false);
        assertUniqueCustomerId(values.customerId(), id);
        try {
            if (values.enabled()) {
                configService.deactivateOtherConfigs(id);
            }
            jdbcTemplate.update(
                """
                    update mqtt_client_configs
                    set broker_uri = ?,
                        username = ?,
                        password = coalesce(?::varchar, password),
                        root_topic = ?,
                        customer_id = ?,
                        enabled = ?,
                        status = ?,
                        connection_status = 'UNKNOWN',
                        last_tested_at = null,
                        last_test_message = null,
                        updated_at = now()
                    where id = ?
                    """,
                values.brokerUri(),
                values.username(),
                values.password(),
                values.rootTopic(),
                values.customerId(),
                values.enabled(),
                values.enabled() ? "ACTIVE" : "INACTIVE",
                id
            );
        } catch (DataIntegrityViolationException ex) {
            throw integrityConflict(ex);
        }
        Map<String, Object> updated = requireConfig(id);
        if (!String.valueOf(existing.get("client_id")).equals(String.valueOf(updated.get("client_id")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "客户端 ID 不允许修改");
        }
        eventPublisher.publishEvent(new MqttConfigChangedEvent(id, "UPDATE"));
        return updated;
    }

    @DeleteMapping("/{id}")
    @Transactional
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> delete(@PathVariable Long id) {
        requireConfig(id);
        int deleted = jdbcTemplate.update("delete from mqtt_client_configs where id = ?", id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "MQTT 客户端配置不存在");
        }
        eventPublisher.publishEvent(new MqttConfigChangedEvent(id, "DELETE"));
        return Map.of("deleted", true, "id", id);
    }

    @PostMapping("/{id}/test")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> testConnection(@PathVariable Long id) {
        var config = configService.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "MQTT 客户端配置不存在"));
        MqttConnectivityTester.Result result = connectivityTester.test(config);
        String mqttStatus = result.normal() ? "NORMAL" : "ABNORMAL";
        jdbcTemplate.update(
            """
                update mqtt_client_configs
                set connection_status = ?, last_tested_at = now(), last_test_message = ?, updated_at = now()
                where id = ?
                """,
            mqttStatus,
            result.message(),
            id
        );
        return Map.of(
            "id", id,
            "mqtt_status", mqttStatus,
            "message", result.message()
        );
    }

    private Values values(MqttConfigRequest request, boolean creating) {
        String username = request.username() == null
            ? nullable(properties.getUsername())
            : nullable(request.username());
        String password = nullable(request.password());
        if (creating && password == null) {
            password = nullable(properties.getPassword());
        }
        return new Values(
            normalizeBrokerUri(request.brokerUri()),
            username,
            password,
            required(request.rootTopic(), "根 Topic 不能为空"),
            nullable(request.customerId()),
            Boolean.TRUE.equals(request.enabled())
        );
    }

    private void assertUniqueClientId(String clientId, Long excludedId) {
        Long count = excludedId == null
            ? jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where lower(client_id) = lower(?)", Long.class, clientId)
            : jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where lower(client_id) = lower(?) and id <> ?", Long.class, clientId, excludedId);
        if (count != null && count > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "客户端 ID 已存在");
        }
    }

    private void assertUniqueCustomerId(String customerId, Long excludedId) {
        if (!StringUtils.hasText(customerId)) {
            return;
        }
        Long customerCount = excludedId == null
            ? jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where customer_id = ?", Long.class, customerId)
            : jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where customer_id = ? and id <> ?", Long.class, customerId, excludedId);
        if (customerCount != null && customerCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "租户 ID 已存在");
        }
    }

    private Map<String, Object> requireConfig(Long id) {
        try {
            return jdbcTemplate.queryForMap(selectColumns() + " where id = ?", id);
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "MQTT 客户端配置不存在");
        }
    }

    private String selectColumns() {
        return """
            select id,
                   broker_uri,
                   client_id,
                   username,
                   case when password is null or password = '' then false else true end as password_configured,
                   root_topic,
                   customer_id,
                   enabled,
                   connection_status as mqtt_status,
                   last_tested_at,
                   last_test_message,
                   created_at,
                   updated_at
            from mqtt_client_configs
            """;
    }

    private String required(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return value.trim();
    }

    private String nullable(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String valueOrEmpty(String value) {
        String normalized = nullable(value);
        return normalized == null ? "" : normalized;
    }

    private String normalizeBrokerUri(String value) {
        try {
            return MqttBrokerUri.normalize(value);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    private ResponseStatusException integrityConflict(DataIntegrityViolationException ex) {
        String message = String.valueOf(ex.getMostSpecificCause().getMessage()).toLowerCase(Locale.ROOT);
        if (message.contains("single_active")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "同时只能启用一条 MQTT 客户端配置", ex);
        }
        if (message.contains("single_default")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "环境默认配置已存在，不能重复创建默认类型配置", ex);
        }
        if (message.contains("client_id")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "客户端 ID 已存在", ex);
        }
        if (message.contains("customer_id")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "租户 ID 已存在", ex);
        }
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "MQTT 客户端配置不满足约束", ex);
    }

    private record Values(
        String brokerUri,
        String username,
        String password,
        String rootTopic,
        String customerId,
        boolean enabled
    ) {
    }

    public record MqttConfigRequest(
        @JsonProperty("client_id") @Size(max = 128) String clientId,
        @JsonProperty("broker_uri") @NotBlank @Size(max = 255) String brokerUri,
        @Size(max = 128) String username,
        @Size(max = 255) String password,
        @JsonProperty("root_topic") @NotBlank @Size(max = 128) String rootTopic,
        @JsonProperty("customer_id") @Size(max = 64) String customerId,
        Boolean enabled
    ) {
    }
}
