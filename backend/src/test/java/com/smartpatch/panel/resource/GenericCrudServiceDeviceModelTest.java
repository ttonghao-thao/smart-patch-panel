package com.smartpatch.panel.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.AdditionalMatchers.aryEq;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.server.ResponseStatusException;

class GenericCrudServiceDeviceModelTest {

    @Test
    void readOnlyProtocolFactsRejectGenericMutation() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
            () -> service.create("commands", Map.of("command_no", "forged")));

        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, exception.getStatusCode());
        verify(jdbcTemplate, never()).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
    }

    @Test
    void mqttPasswordIsRemovedFromGenericDetail() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());
        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("id", 2L);
        row.put("password", "broker-secret");
        when(jdbcTemplate.queryForMap(contains("mqtt_client_configs"), any(Long.class))).thenReturn(row);

        Map<String, Object> result = service.findById("mqtt-configs", 2L);

        assertEquals(false, result.containsKey("password"));
        assertEquals(true, result.get("password_configured"));
    }

    @Test
    void placeholderNotificationPasswordUpdatePreservesStoredSecret() {
        for (Object placeholder : java.util.Arrays.asList("", "********", null)) {
            JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
            GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());
            when(jdbcTemplate.queryForMap(contains("notification_configs"), any(Long.class)))
                .thenReturn(new java.util.LinkedHashMap<>(Map.of("id", 4L, "smtp_password", "mail-secret")));
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("smtp_password", placeholder);

            Map<String, Object> result = service.update("notification-configs", 4L, payload);

            verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
            assertEquals(false, result.containsKey("smtp_password"));
            assertEquals(true, result.get("smtp_password_configured"));
        }
    }

    @Test
    void createRejectsDeviceModelGenericMutation() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> service.create(
            "device-models", Map.of("brand_id", 2L, "model_code", "wl-12233", "device_category", "SWITCH")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("请通过设备型号管理完成型号与端口配置", exception.getReason());
    }

    @Test
    void updateRejectsDeviceModelGenericMutation() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
            () -> service.update("device-models", 9L, Map.of("model_code", "SW-2")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("请通过设备型号管理完成型号与端口配置", exception.getReason());
    }

    @Test
    void deleteRejectsDeviceModelGenericMutation() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
            () -> service.delete("device-models", 9L));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("请通过设备型号管理完成型号与端口配置", exception.getReason());
    }

    @Test
    void createRejectsLegacyMqttMutationEndpoint() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
            () -> service.create("mqtt-configs", java.util.Map.of("client_id", "legacy")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("请通过系统配置页面维护 MQTT 客户端配置", exception.getReason());
    }

    @Test
    void updateRejectsLegacyMqttMutationEndpoint() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
            () -> service.update("mqtt-configs", 2L, java.util.Map.of("client_id", "legacy")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("请通过系统配置页面维护 MQTT 客户端配置", exception.getReason());
    }

    @Test
    void deleteRejectsLegacyMqttMutationEndpoint() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
            () -> service.delete("mqtt-configs", 2L));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("请通过系统配置页面维护 MQTT 客户端配置", exception.getReason());
    }
}
