package com.smartpatch.panel.mqtt;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class MqttClientConfigService {

    private final JdbcTemplate jdbcTemplate;
    private final MqttProperties properties;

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
            return fromRow(row, activeCustomerIds());
        } catch (DataAccessException ex) {
            return fromProperties(properties);
        }
    }

    private MqttRuntimeConfig fromRow(Map<String, Object> row, List<String> customerIds) {
        String customerId = text(row.get("customer_id"), properties.getDefaultCustomerId());
        return new MqttRuntimeConfig(
            bool(row.get("enabled"), true),
            text(row.get("broker_uri"), properties.getBrokerUri()),
            text(row.get("client_id"), properties.getClientId()),
            text(row.get("username"), properties.getUsername()),
            text(row.get("password"), properties.getPassword()),
            text(row.get("root_topic"), properties.getRootTopic()),
            customerId,
            integer(row.get("customer_type"), 1),
            customerIds.isEmpty() ? List.of(customerId) : customerIds,
            integer(row.get("qos"), properties.getQos()),
            integer(row.get("keep_alive_seconds"), 60),
            bool(row.get("clean_session"), true),
            bool(row.get("tls_enabled"), false)
        );
    }

    private List<String> activeCustomerIds() {
        return jdbcTemplate.queryForList(
                """
                select customer_id
                from mqtt_client_configs
                where enabled = true and status = 'ACTIVE'
                order by customer_type asc, id asc
                """,
                String.class
            )
            .stream()
            .map(String::trim)
            .filter(StringUtils::hasText)
            .distinct()
            .toList();
    }

    public static MqttRuntimeConfig fromProperties(MqttProperties properties) {
        return new MqttRuntimeConfig(
            properties.isEnabled(),
            properties.getBrokerUri(),
            properties.getClientId(),
            properties.getUsername(),
            properties.getPassword(),
            properties.getRootTopic(),
            properties.getDefaultCustomerId(),
            0,
            List.of(properties.getDefaultCustomerId()),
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

    public boolean isCustomerAllowed(String customerId) {
        String effectiveCustomerId = customerId == null ? "" : customerId.trim();
        if (!StringUtils.hasText(effectiveCustomerId)) {
            return false;
        }
        return current().customerIds().contains(effectiveCustomerId);
    }

    private int integer(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private boolean bool(Object value, boolean fallback) {
        return value instanceof Boolean bool ? bool : fallback;
    }
}
