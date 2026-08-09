package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import org.mockito.ArgumentMatchers;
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
            .containsEntry("enabled", false);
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
    void createIgnoresRequestedClientIdAndAlwaysUsesEnvironmentValue() {
        // client_id 在本系统全局唯一，恒取自环境变量，请求体中的 client_id（含非空值）一律忽略
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttProperties properties = properties();
        MqttClientConfigService configService = mock(MqttClientConfigService.class);
        SystemMqttConfigController controller = controller(jdbcTemplate, properties, configService);
        when(jdbcTemplate.queryForObject(
            eq("select count(*) from mqtt_client_configs where lower(client_id) = lower(?) and broker_uri = ?"),
            eq(Long.class),
            eq("smart-patch-panel-test"),
            eq("tcp://other-broker:1883")
        )).thenReturn(0L);
        when(jdbcTemplate.queryForObject(
            ArgumentMatchers.contains("insert into mqtt_client_configs"),
            eq(Long.class),
            ArgumentMatchers.<Object[]>any()
        )).thenReturn(42L);
        Map<String, Object> created = new java.util.LinkedHashMap<>();
        created.put("id", 42L);
        created.put("client_id", "smart-patch-panel-test");
        created.put("broker_uri", "tcp://other-broker:1883");
        created.put("enabled", false);
        when(jdbcTemplate.queryForMap(anyString(), eq(42L))).thenReturn(created);

        controller.create(
            new SystemMqttConfigController.MqttConfigRequest(
                "attempted-override-client-id",   // 应被忽略
                "tcp://other-broker:1883",
                "mqtt-user",
                "mqtt-password",
                "线架系统",
                "CUST_002",
                null
            )
        );

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, org.mockito.Mockito.atLeastOnce()).queryForObject(sqlCaptor.capture(), eq(Long.class), argsCaptor.capture());
        // INSERT 参数的 client_id 必须是 env 值，而不是请求中的 "attempted-override-client-id"
        assertThat(argsCaptor.getAllValues())
            .anyMatch(args -> java.util.Arrays.asList(args).contains("smart-patch-panel-test")
                && !java.util.Arrays.asList(args).contains("attempted-override-client-id"));
        // 手动新增写入 customer_type=1
        assertThat(sqlCaptor.getAllValues())
            .anyMatch(sql -> sql.contains("insert into mqtt_client_configs") && sql.contains(", 1, ?, 60,"));
        // 新增默认不启用，不会触发停用其他配置
        verify(configService, never()).deactivateOtherConfigs(any());
    }

    @Test
    void createRejectsDuplicateBrokerForSameClientId() {
        // 同一 client_id + 同一 broker_uri 已存在 → 409
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttProperties properties = properties();
        SystemMqttConfigController controller = controller(jdbcTemplate, properties);
        when(jdbcTemplate.queryForObject(
            eq("select count(*) from mqtt_client_configs where lower(client_id) = lower(?) and broker_uri = ?"),
            eq(Long.class),
            eq("smart-patch-panel-test"),
            eq("tcp://mosquitto:1883")
        )).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(
            new SystemMqttConfigController.MqttConfigRequest(
                "ignored",
                "tcp://mosquitto:1883",
                "mqtt-user",
                "mqtt-password",
                "线架系统",
                "CUST_002",
                false
            )
        ));

        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getReason()).isEqualTo("该 Broker URI 已存在相同客户端 ID 的配置");
    }

    @Test
    void createAllowsDifferentBrokerForSameClientId() {
        // 同一 client_id + 不同 broker_uri → 通过唯一校验，进入 INSERT
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttProperties properties = properties();
        MqttClientConfigService configService = mock(MqttClientConfigService.class);
        SystemMqttConfigController controller = controller(jdbcTemplate, properties, configService);
        when(jdbcTemplate.queryForObject(
            eq("select count(*) from mqtt_client_configs where lower(client_id) = lower(?) and broker_uri = ?"),
            eq(Long.class),
            eq("smart-patch-panel-test"),
            eq("tcp://secondary-broker:1883")
        )).thenReturn(0L);
        when(jdbcTemplate.queryForObject(
            ArgumentMatchers.contains("insert into mqtt_client_configs"),
            eq(Long.class),
            ArgumentMatchers.<Object[]>any()
        )).thenReturn(7L);
        Map<String, Object> created = new java.util.LinkedHashMap<>();
        created.put("id", 7L);
        created.put("client_id", "smart-patch-panel-test");
        created.put("broker_uri", "tcp://secondary-broker:1883");
        when(jdbcTemplate.queryForMap(anyString(), eq(7L))).thenReturn(created);

        controller.create(
            new SystemMqttConfigController.MqttConfigRequest(
                null,
                "tcp://secondary-broker:1883",
                "mqtt-user",
                "mqtt-password",
                "线架系统",
                null,
                null
            )
        );

        // 验证 INSERT 参数包含 env client_id 与新 broker_uri（与默认 broker 不同）
        ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, org.mockito.Mockito.atLeastOnce())
            .queryForObject(ArgumentMatchers.contains("insert into mqtt_client_configs"), eq(Long.class), argsCaptor.capture());
        assertThat(argsCaptor.getAllValues())
            .anyMatch(args -> java.util.Arrays.asList(args).containsAll(
                java.util.Arrays.asList("smart-patch-panel-test", "tcp://secondary-broker:1883")));
    }

    @Test
    void createMapsSingleDefaultConflictToClearMessage() {
        // 即便主路径已写 customer_type=1，仍把 single_default 约束冲突映射为清晰 409，避免落到通用 400
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttProperties properties = properties();
        SystemMqttConfigController controller = controller(jdbcTemplate, properties);
        when(jdbcTemplate.queryForObject(
            eq("select count(*) from mqtt_client_configs where lower(client_id) = lower(?) and broker_uri = ?"),
            eq(Long.class),
            eq("smart-patch-panel-test"),
            eq("tcp://other:1883")
        )).thenReturn(0L);
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException(
            "duplicate key value violates unique constraint \"uk_mqtt_client_configs_single_default\""
        )).when(jdbcTemplate).queryForObject(
            ArgumentMatchers.contains("insert into mqtt_client_configs"),
            eq(Long.class),
            any(Object[].class)
        );

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(
            new SystemMqttConfigController.MqttConfigRequest(
                null,
                "tcp://other:1883",
                "mqtt-user",
                "mqtt-password",
                "线架系统",
                null,
                null
            )
        ));

        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getReason()).isEqualTo("环境默认配置已存在，不能重复创建默认类型配置");
    }

    @Test
    void createMapsBrokerUniqueConflictToClearMessage() {
        // 应用层 assertUniqueBroker 漏判后，DB 层 client_id_broker 联合唯一冲突也应映射为清晰 409
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MqttProperties properties = properties();
        SystemMqttConfigController controller = controller(jdbcTemplate, properties);
        when(jdbcTemplate.queryForObject(
            eq("select count(*) from mqtt_client_configs where lower(client_id) = lower(?) and broker_uri = ?"),
            eq(Long.class),
            eq("smart-patch-panel-test"),
            eq("tcp://dup:1883")
        )).thenReturn(0L);
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException(
            "duplicate key value violates unique constraint \"uk_mqtt_client_configs_client_id_broker\""
        )).when(jdbcTemplate).queryForObject(
            ArgumentMatchers.contains("insert into mqtt_client_configs"),
            eq(Long.class),
            any(Object[].class)
        );

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.create(
            new SystemMqttConfigController.MqttConfigRequest(
                null,
                "tcp://dup:1883",
                "mqtt-user",
                "mqtt-password",
                "线架系统",
                null,
                null
            )
        ));

        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getReason()).isEqualTo("该 Broker URI 已存在相同客户端 ID 的配置");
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
