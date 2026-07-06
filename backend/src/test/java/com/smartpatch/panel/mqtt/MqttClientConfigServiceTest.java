package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class MqttClientConfigServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final MqttProperties properties = new MqttProperties();
    private final MqttClientConfigService service = new MqttClientConfigService(jdbcTemplate, properties);

    @Test
    void currentUsesDefaultCustomerRowAndCollectsAllActiveCustomers() {
        when(jdbcTemplate.queryForMap(anyString())).thenReturn(Map.of(
            "enabled", true,
            "broker_uri", "tcp://mosquitto:1883",
            "client_id", "smart-patch-panel-nms",
            "root_topic", "线架系统",
            "customer_id", "CUST_001",
            "customer_type", 0,
            "qos", 1,
            "keep_alive_seconds", 60,
            "clean_session", true,
            "tls_enabled", false
        ));
        when(jdbcTemplate.queryForList(anyString(), eq(String.class))).thenReturn(List.of("CUST_001", "TENANT_A", "TENANT_B"));

        MqttRuntimeConfig config = service.current();

        assertThat(config.customerId()).isEqualTo("CUST_001");
        assertThat(config.customerType()).isZero();
        assertThat(config.customerIds()).containsExactly("CUST_001", "TENANT_A", "TENANT_B");
        assertThat(service.isCustomerAllowed("TENANT_A")).isTrue();
        assertThat(service.isCustomerAllowed("UNKNOWN")).isFalse();
    }
}
