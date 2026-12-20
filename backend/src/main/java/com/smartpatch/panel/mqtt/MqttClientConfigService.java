package com.smartpatch.panel.mqtt;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class MqttClientConfigService {

    private final JdbcTemplate jdbcTemplate;
    private final MqttProperties properties;
    private volatile boolean environmentSynchronized;

    @Transactional
    public synchronized void synchronizeEnvironmentConfig() {
        if (environmentSynchronized) {
            return;
        }
        String clientId = required(properties.getClientId(), "APP_MQTT_CLIENT_ID 不能为空");
        String customerId = nullable(properties.getDefaultCustomerId());
        String brokerUri = MqttBrokerUri.normalize(properties.getBrokerUri());
        String rootTopic = MqttRootTopic.normalize(required(properties.getRootTopic(), "APP_MQTT_ROOT_TOPIC 不能为空"));
        List<Long> matchingIds = jdbcTemplate.queryForList(
            """
                select id
                from mqtt_client_configs
                where config_name = '默认 MQTT 客户端'
                   or (lower(client_id) = lower(?) and broker_uri = ?)
                order by customer_type asc, id asc
                limit 1
                """,
            Long.class,
            clientId,
            brokerUri
        );
        Long configId;
        if (matchingIds.isEmpty()) {
            deactivateOtherConfigs(null);
            jdbcTemplate.update("update mqtt_client_configs set customer_type = 1 where customer_type = 0");
            configId = jdbcTemplate.queryForObject(
                """
                    insert into mqtt_client_configs(
                        config_name, broker_uri, client_id, username, password, root_topic, customer_id,
                        customer_type, qos, keep_alive_seconds, clean_session, tls_enabled, enabled, status,
                        connection_status, remark
                    ) values ('默认 MQTT 客户端', ?, ?, ?, ?, ?, ?, 0, ?, 60, true, false, ?, ?, 'UNKNOWN', ?)
                    returning id
                    """,
                Long.class,
                brokerUri,
                clientId,
                nullable(properties.getUsername()),
                nullable(properties.getPassword()),
                rootTopic,
                customerId,
                properties.getQos(),
                true,
                "ACTIVE",
                "由 APP_MQTT_* 环境变量在后端启动时同步"
            );
        } else {
            configId = matchingIds.get(0);
            deactivateOtherConfigs(configId);
            jdbcTemplate.update("update mqtt_client_configs set customer_type = 1 where customer_type = 0 and id <> ?", configId);
            jdbcTemplate.update(
                """
                    update mqtt_client_configs
                    set config_name = '默认 MQTT 客户端',
                        broker_uri = ?,
                        client_id = ?,
                        username = ?,
                        password = ?,
                        root_topic = ?,
                        customer_id = ?,
                        customer_type = 0,
                        qos = ?,
                        enabled = ?,
                        status = ?,
                        connection_status = 'UNKNOWN',
                        last_tested_at = null,
                        last_test_message = null,
                        remark = ?,
                        updated_at = now()
                    where id = ?
                    """,
                brokerUri,
                clientId,
                nullable(properties.getUsername()),
                nullable(properties.getPassword()),
                rootTopic,
                customerId,
                properties.getQos(),
                true,
                "ACTIVE",
                "由 APP_MQTT_* 环境变量在后端启动时同步",
                configId
            );
        }
        environmentSynchronized = true;
    }

    public MqttRuntimeConfig current() {
        try {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                """
                    select *
                    from mqtt_client_configs
                    where enabled = true and status = 'ACTIVE'
                    order by customer_type asc, updated_at desc, id desc
                    limit 1
                    """
            );
            return fromRow(row);
        } catch (EmptyResultDataAccessException ex) {
            return fromProperties(properties, false);
        } catch (DataAccessException ex) {
            return fromProperties(properties);
        }
    }

    public Optional<MqttRuntimeConfig> findById(Long id) {
        try {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                "select * from mqtt_client_configs where id = ?",
                id
            );
            return Optional.of(fromRow(row));
        } catch (EmptyResultDataAccessException ex) {
            return Optional.empty();
        }
    }

    public void recordConnectionStatus(String clientId, String brokerUri, boolean normal, String message) {
        if (!StringUtils.hasText(clientId)) {
            return;
        }
        jdbcTemplate.update(
            """
                update mqtt_client_configs
                set connection_status = ?,
                    last_tested_at = now(),
                    last_test_message = ?,
                    updated_at = now()
                where lower(client_id) = lower(?) and broker_uri = ? and enabled and status = 'ACTIVE'
                """,
            normal ? "NORMAL" : "ABNORMAL",
            message,
            clientId.trim(), brokerUri
        );
    }

    private MqttRuntimeConfig fromRow(Map<String, Object> row) {
        String customerId = valueOrEmpty(row.get("customer_id"));
        return new MqttRuntimeConfig(
            bool(row.get("enabled"), true),
            MqttBrokerUri.normalize(text(row.get("broker_uri"), properties.getBrokerUri())),
            text(row.get("client_id"), properties.getClientId()),
            credential(row, "username", properties.getUsername()),
            credential(row, "password", properties.getPassword()),
            MqttRootTopic.normalize(text(row.get("root_topic"), properties.getRootTopic())),
            customerId,
            integer(row.get("customer_type"), 1),
            StringUtils.hasText(customerId) ? List.of(customerId) : List.of(),
            integer(row.get("qos"), properties.getQos()),
            integer(row.get("keep_alive_seconds"), 60),
            bool(row.get("clean_session"), true),
            bool(row.get("tls_enabled"), false)
        );
    }

    public static MqttRuntimeConfig fromProperties(MqttProperties properties) {
        return fromProperties(properties, true);
    }

    private static MqttRuntimeConfig fromProperties(MqttProperties properties, boolean enabled) {
        String customerId = valueOrEmpty(properties.getDefaultCustomerId());
        return new MqttRuntimeConfig(
            enabled,
            MqttBrokerUri.normalize(properties.getBrokerUri()),
            properties.getClientId(),
            valueOrEmpty(properties.getUsername()),
            valueOrEmpty(properties.getPassword()),
            MqttRootTopic.normalize(properties.getRootTopic()),
            customerId,
            0,
            StringUtils.hasText(customerId) ? List.of(customerId) : List.of(),
            properties.getQos(),
            60,
            true,
            false
        );
    }

    private String text(Object value, String fallback) {
        String text = value == null ? "" : String.valueOf(value).trim();
        return StringUtils.hasText(text) ? text : fallback;
    }

    private String credential(Map<String, Object> row, String key, String fallback) {
        if (!row.containsKey(key)) {
            return valueOrEmpty(fallback);
        }
        return valueOrEmpty(row.get(key));
    }

    private static String valueOrEmpty(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    public boolean isCustomerAllowed(String customerId) {
        String effectiveCustomerId = customerId == null ? "" : customerId.trim();
        if (!StringUtils.hasText(effectiveCustomerId)) {
            return false;
        }
        MqttRuntimeConfig config = current();
        return config.enabled()
            && (!StringUtils.hasText(config.customerId()) || config.customerId().equals(effectiveCustomerId));
    }

    @Transactional
    public void deactivateOtherConfigs(Long selectedId) {
        if (selectedId == null) {
            jdbcTemplate.update(
                """
                    update mqtt_client_configs
                    set enabled = false, status = 'INACTIVE', updated_at = now()
                    where enabled = true or status = 'ACTIVE'
                    """
            );
            return;
        }
        jdbcTemplate.update(
            """
                update mqtt_client_configs
                set enabled = false, status = 'INACTIVE', updated_at = now()
                where id <> ? and (enabled = true or status = 'ACTIVE')
                """,
            selectedId
        );
    }

    private int integer(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private boolean bool(Object value, boolean fallback) {
        return value instanceof Boolean bool ? bool : fallback;
    }

    private String required(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException(message);
        }
        return value.trim();
    }

    private String nullable(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
