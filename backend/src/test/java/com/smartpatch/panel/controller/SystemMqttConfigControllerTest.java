package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mqtt.MqttProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;

class SystemMqttConfigControllerTest {

    @Test
    void defaultsComeFromMqttEnvironmentProperties() {
        MqttProperties properties = properties();
        SystemMqttConfigController controller = new SystemMqttConfigController(mock(JdbcTemplate.class), properties);

        Map<String, Object> defaults = controller.defaults();

        assertThat(defaults).containsEntry("client_id", "smart-patch-panel-test")
            .containsEntry("broker_uri", "tcp://mqtt.example:1883")
            .containsEntry("root_topic", "线架系统")
            .containsEntry("customer_id", "CUST_TEST")
            .containsEntry("customer_type", 0)
            .containsEntry("enabled", true);
    }

    @Test
    void createUsesImmutableEnvironmentClientIdAndRejectsConflict() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttProperties properties = properties();
        SystemMqttConfigController controller = new SystemMqttConfigController(jdbcTemplate, properties);
        when(jdbcTemplate.queryForObject(
            "select count(*) from mqtt_client_configs where lower(client_id) = lower(?)",
            Long.class,
            "smart-patch-panel-test"
        )).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(
            new SystemMqttConfigController.MqttConfigRequest(
                "attempted-change",
                "tcp://other:1883",
                "root",
                "CUST_002",
                1,
                true
            )
        ));

        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getReason()).isEqualTo("客户端 ID 已存在");
    }

    @Test
    void mutationsRequireAdministratorRole() throws Exception {
        assertThat(SystemMqttConfigController.class.getMethod(
            "create", SystemMqttConfigController.MqttConfigRequest.class
        ).getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        assertThat(SystemMqttConfigController.class.getMethod(
            "update", Long.class, SystemMqttConfigController.MqttConfigRequest.class
        ).getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        assertThat(SystemMqttConfigController.class.getMethod(
            "delete", Long.class
        ).getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
    }

    private MqttProperties properties() {
        MqttProperties properties = new MqttProperties();
        properties.setClientId("smart-patch-panel-test");
        properties.setBrokerUri("tcp://mqtt.example:1883");
        properties.setRootTopic("线架系统");
        properties.setDefaultCustomerId("CUST_TEST");
        properties.setEnabled(true);
        return properties;
    }
}
