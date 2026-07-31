package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttConnectivityTester;
import com.smartpatch.panel.mqtt.MqttProperties;
import com.smartpatch.panel.mqtt.MqttRuntimeConfig;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;

class SystemMqttConfigControllerTest {

    @Test
    void defaultsComeFromMqttEnvironmentProperties() {
        MqttProperties properties = properties();
        properties.setBrokerUri("mqtt://mqtt.example:8581");
        properties.setUsername("mqtt-user");
        SystemMqttConfigController controller = controller(mock(JdbcTemplate.class), properties);

        Map<String, Object> defaults = controller.defaults();

        assertThat(defaults).containsEntry("client_id", "smart-patch-panel-test")
            .containsEntry("broker_uri", "tcp://mqtt.example:8581")
            .containsEntry("username", "mqtt-user")
            .containsEntry("root_topic", "线架系统")
            .containsEntry("customer_id", "CUST_TEST")
            .containsEntry("enabled", true);
        assertThat(defaults).doesNotContainKeys("customer_type", "password");
    }

    @Test
    void defaultsAllowBlankCustomerId() {
        MqttProperties properties = properties();
        properties.setDefaultCustomerId(" ");
        SystemMqttConfigController controller = controller(mock(JdbcTemplate.class), properties);

        assertThat(controller.defaults()).containsEntry("customer_id", "");
    }

    @Test
    void createUsesImmutableEnvironmentClientIdAndRejectsConflict() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttProperties properties = properties();
        SystemMqttConfigController controller = controller(jdbcTemplate, properties);
        when(jdbcTemplate.queryForObject(
            "select count(*) from mqtt_client_configs where lower(client_id) = lower(?)",
            Long.class,
            "smart-patch-panel-test"
        )).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(
            new SystemMqttConfigController.MqttConfigRequest(
                "attempted-change",
                "tcp://other:1883",
                "mqtt-user",
                "mqtt-password",
                "root",
                "CUST_002",
                true
            )
        ));

        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getReason()).isEqualTo("客户端 ID 已存在");
    }

    @Test
    void testConnectionReturnsAndPersistsNormalStatus() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttClientConfigService configService = mock(MqttClientConfigService.class);
        MqttConnectivityTester connectivityTester = mock(MqttConnectivityTester.class);
        MqttRuntimeConfig runtimeConfig = new MqttRuntimeConfig(
            true,
            "tcp://mqtt.example:1883",
            "smart-patch-panel-test",
            "mqtt-user",
            "mqtt-password",
            "线架系统",
            "CUST_TEST",
            0,
            List.of("CUST_TEST"),
            1,
            60,
            true,
            false
        );
        when(configService.findById(7L)).thenReturn(Optional.of(runtimeConfig));
        when(connectivityTester.test(runtimeConfig)).thenReturn(new MqttConnectivityTester.Result(true, "MQTT 连接正常"));
        SystemMqttConfigController controller = new SystemMqttConfigController(
            jdbcTemplate,
            properties(),
            configService,
            connectivityTester,
            mock(ApplicationEventPublisher.class)
        );

        Map<String, Object> result = controller.testConnection(7L);

        assertThat(result).containsEntry("mqtt_status", "NORMAL")
            .containsEntry("message", "MQTT 连接正常");
    }

    @Test
    void updateAllowsBlankCustomerIdAndKeepsExistingPassword() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttClientConfigService configService = mock(MqttClientConfigService.class);
        SystemMqttConfigController controller = controller(jdbcTemplate, properties(), configService);
        Map<String, Object> existing = Map.of(
            "id", 7L,
            "client_id", "smart-patch-panel-test",
            "customer_id", "CUST_TEST"
        );
        Map<String, Object> updated = new java.util.HashMap<>();
        updated.put("id", 7L);
        updated.put("client_id", "smart-patch-panel-test");
        updated.put("customer_id", null);
        updated.put("broker_uri", "tcp://mqtt.example:1883");
        when(jdbcTemplate.queryForMap(anyString(), eq(7L))).thenReturn(existing, updated);

        Map<String, Object> result = controller.update(
            7L,
            new SystemMqttConfigController.MqttConfigRequest(
                "attempted-change",
                "mqtt://mqtt.example:1883",
                "mqtt-user",
                "",
                "线架系统",
                "",
                true
            )
        );

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(configService).deactivateOtherConfigs(7L);
        verify(jdbcTemplate).update(sql.capture(), arguments.capture());
        assertThat(sql.getValue()).contains("password = coalesce(?::varchar, password)");
        assertThat(arguments.getValue()).containsExactly(
            "tcp://mqtt.example:1883",
            "mqtt-user",
            null,
            "线架系统",
            null,
            true,
            "ACTIVE",
            7L
        );
        assertThat(result).isEqualTo(updated);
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
        assertThat(SystemMqttConfigController.class.getMethod(
            "testConnection", Long.class
        ).getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
    }

    private SystemMqttConfigController controller(JdbcTemplate jdbcTemplate, MqttProperties properties) {
        return controller(jdbcTemplate, properties, mock(MqttClientConfigService.class));
    }

    private SystemMqttConfigController controller(
        JdbcTemplate jdbcTemplate,
        MqttProperties properties,
        MqttClientConfigService configService
    ) {
        return new SystemMqttConfigController(
            jdbcTemplate,
            properties,
            configService,
            mock(MqttConnectivityTester.class),
            mock(ApplicationEventPublisher.class)
        );
    }

    private MqttProperties properties() {
        MqttProperties properties = new MqttProperties();
        properties.setClientId("smart-patch-panel-test");
        properties.setBrokerUri("tcp://mqtt.example:1883");
        properties.setRootTopic("线架系统");
        properties.setDefaultCustomerId("CUST_TEST");
        return properties;
    }
}
