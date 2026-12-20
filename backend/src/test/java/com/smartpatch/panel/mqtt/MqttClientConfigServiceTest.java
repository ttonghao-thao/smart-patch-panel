package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

class MqttClientConfigServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final MqttProperties properties = new MqttProperties();
    private final MqttClientConfigService service = new MqttClientConfigService(jdbcTemplate, properties);

    @BeforeEach
    void setUpProperties() {
        properties.setBrokerUri("tcp://mosquitto:1883");
        properties.setClientId("smart-patch-panel-nms");
        properties.setUsername("");
        properties.setPassword("");
        properties.setRootTopic("线架系统");
        properties.setDefaultCustomerId("CUST_001");
        properties.setQos(1);
    }

    @Test
    void runtimeStatusTargetsOnlyTheActiveBrokerSharingTheClientId() {
        service.recordConnectionStatus("client", "tcp://selected:1883", true, "ok");
        verify(jdbcTemplate).update(contains("and broker_uri = ? and enabled and status = 'ACTIVE'"),
            eq("NORMAL"), eq("ok"), eq("client"), eq("tcp://selected:1883"));
    }

    @Test
    void currentUsesOnlySelectedConfigurationCustomer() {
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
        assertThat(config.customerIds()).containsExactly("CUST_001");
        assertThat(service.isCustomerAllowed("TENANT_A")).isFalse();
        assertThat(service.isCustomerAllowed("CUST_001")).isTrue();
        assertThat(service.isCustomerAllowed("UNKNOWN")).isFalse();
    }

    @Test
    void currentKeepsNullCustomerUnscopedInsteadOfFallingBackToEnvironment() {
        Map<String, Object> row = new HashMap<>(Map.of(
            "enabled", true,
            "broker_uri", "tcp://mosquitto:1883",
            "client_id", "smart-patch-panel-nms",
            "root_topic", "线架系统",
            "customer_type", 0,
            "qos", 1,
            "keep_alive_seconds", 60,
            "clean_session", true,
            "tls_enabled", false
        ));
        row.put("customer_id", null);
        when(jdbcTemplate.queryForMap(anyString())).thenReturn(row);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class))).thenReturn(List.of());

        MqttRuntimeConfig config = service.current();

        assertThat(config.customerId()).isEmpty();
        assertThat(config.customerIds()).isEmpty();
        assertThat(service.isCustomerAllowed("TENANT_A")).isTrue();
    }

    @Test
    void currentIsDisabledWhenDatabaseHasNoActiveConfiguration() {
        when(jdbcTemplate.queryForMap(anyString())).thenThrow(new EmptyResultDataAccessException(1));

        MqttRuntimeConfig config = service.current();

        assertThat(config.enabled()).isFalse();
        assertThat(service.isCustomerAllowed("CUST_001")).isFalse();
    }

    @Test
    void deactivatingOtherConfigurationsExcludesSelectedConfiguration() {
        service.deactivateOtherConfigs(9L);

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(contains("where id <> ?"), arguments.capture());
        assertThat(arguments.getValue()).containsExactly(9L);
    }

    @Test
    void startupSynchronizesBrokerCredentialsAndTopicsFromEnvironment() {
        properties.setBrokerUri("mqtt://mqtt.example:8581");
        properties.setUsername("mqtt-user");
        properties.setPassword("mqtt-password");
        // 匹配现有配置行的条件：(config_name='默认 MQTT 客户端') or (client_id=env and broker_uri=env)
        // broker 经 MqttBrokerUri.normalize 规范化：mqtt:// → tcp://
        when(jdbcTemplate.queryForList(
            contains("config_name = '默认 MQTT 客户端'"),
            eq(Long.class),
            eq("smart-patch-panel-nms"),
            eq("tcp://mqtt.example:8581")
        )).thenReturn(List.of(9L));

        service.synchronizeEnvironmentConfig();

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(contains("set config_name = '默认 MQTT 客户端'"), arguments.capture());
        assertThat(arguments.getValue())
            .contains("tcp://mqtt.example:8581", "mqtt-user", "mqtt-password", "线架系统", "CUST_001", true, "ACTIVE", 9L);
    }

    @Test
    void startupSynchronizationAllowsBlankEnvironmentCustomerId() {
        properties.setDefaultCustomerId(" ");
        when(jdbcTemplate.queryForList(
            contains("config_name = '默认 MQTT 客户端'"),
            eq(Long.class),
            eq("smart-patch-panel-nms"),
            eq("tcp://mosquitto:1883")
        )).thenReturn(List.of(9L));

        service.synchronizeEnvironmentConfig();

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(contains("set config_name = '默认 MQTT 客户端'"), arguments.capture());
        assertThat(arguments.getValue()[5]).isNull();
    }
}
