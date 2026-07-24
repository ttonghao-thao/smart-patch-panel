package com.smartpatch.panel.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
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
            "broker_uri", required(properties.getBrokerUri(), "环境变量中的 Broker URI 不能为空"),
            "root_topic", required(properties.getRootTopic(), "环境变量中的根 Topic 不能为空"),
            "customer_id", required(properties.getDefaultCustomerId(), "环境变量中的租户 ID 不能为空"),
            "customer_type", 0,
            "enabled", properties.isEnabled()
        );
    }

    @PostMapping
    @Transactional
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> create(@Valid @RequestBody MqttConfigRequest request) {
        String clientId = required(properties.getClientId(), "环境变量中的客户端 ID 不能为空");
        Values values = values(request);
        assertUniqueClientId(clientId, null);
        assertTenantRules(values.customerId(), values.customerType(), null);
        try {
            return jdbcTemplate.queryForMap(
                """
                    insert into mqtt_client_configs(
                        config_name, broker_uri, client_id, username, password, root_topic, customer_id,
                        customer_type, qos, keep_alive_seconds, clean_session, tls_enabled, enabled, status, remark
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, 60, true, false, ?, ?, ?)
                    returning id, broker_uri, client_id, root_topic, customer_id, customer_type, enabled, created_at, updated_at
                    """,
                "MQTT-" + values.customerId(),
                values.brokerUri(),
                clientId,
                nullable(properties.getUsername()),
                nullable(properties.getPassword()),
                values.rootTopic(),
                values.customerId(),
                values.customerType(),
                properties.getQos(),
                values.enabled(),
                values.enabled() ? "ACTIVE" : "INACTIVE",
                "通过系统配置页面维护；客户端 ID 来自环境变量且不可修改"
            );
        } catch (DataIntegrityViolationException ex) {
            throw integrityConflict(ex);
        }
    }

    @PutMapping("/{id}")
    @Transactional
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody MqttConfigRequest request) {
        Map<String, Object> existing = requireConfig(id);
        Values values = values(request);
        assertTenantRules(values.customerId(), values.customerType(), id);
        try {
            jdbcTemplate.update(
                """
                    update mqtt_client_configs
                    set broker_uri = ?, root_topic = ?, customer_id = ?, customer_type = ?,
                        enabled = ?, status = ?, updated_at = now()
                    where id = ?
                    """,
                values.brokerUri(),
                values.rootTopic(),
                values.customerId(),
                values.customerType(),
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
        return Map.of("deleted", true, "id", id);
    }

    private Values values(MqttConfigRequest request) {
        int customerType = request.customerType() == null ? 1 : request.customerType();
        if (customerType != 0 && customerType != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "租户类型只能是系统默认或普通租户");
        }
        return new Values(
            required(request.brokerUri(), "Broker URI 不能为空"),
            required(request.rootTopic(), "根 Topic 不能为空"),
            required(request.customerId(), "租户 ID 不能为空"),
            customerType,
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

    private void assertTenantRules(String customerId, int customerType, Long excludedId) {
        Long customerCount = excludedId == null
            ? jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where customer_id = ?", Long.class, customerId)
            : jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where customer_id = ? and id <> ?", Long.class, customerId, excludedId);
        if (customerCount != null && customerCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "租户 ID 已存在");
        }
        if (customerType == 0) {
            Long defaultCount = excludedId == null
                ? jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where customer_type = 0", Long.class)
                : jdbcTemplate.queryForObject("select count(*) from mqtt_client_configs where customer_type = 0 and id <> ?", Long.class, excludedId);
            if (defaultCount != null && defaultCount > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "系统默认租户只能配置一条");
            }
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
        return "select id, broker_uri, client_id, root_topic, customer_id, customer_type, enabled, created_at, updated_at from mqtt_client_configs";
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

    private ResponseStatusException integrityConflict(DataIntegrityViolationException ex) {
        String message = String.valueOf(ex.getMostSpecificCause().getMessage()).toLowerCase(Locale.ROOT);
        if (message.contains("client_id")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "客户端 ID 已存在", ex);
        }
        if (message.contains("customer_id")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "租户 ID 已存在", ex);
        }
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "MQTT 客户端配置不满足约束", ex);
    }

    private record Values(String brokerUri, String rootTopic, String customerId, int customerType, boolean enabled) {
    }

    public record MqttConfigRequest(
        @JsonProperty("client_id") String clientId,
        @JsonProperty("broker_uri") @NotBlank @Size(max = 255) String brokerUri,
        @JsonProperty("root_topic") @NotBlank @Size(max = 128) String rootTopic,
        @JsonProperty("customer_id") @NotBlank @Size(max = 64) String customerId,
        @JsonProperty("customer_type") Integer customerType,
        Boolean enabled
    ) {
    }
}
