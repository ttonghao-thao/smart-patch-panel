package com.smartpatch.panel.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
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
    void createRequestsOnlyTheIdGeneratedColumn() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString(), aryEq(new String[] {"id"}))).thenReturn(statement);
        when(jdbcTemplate.update(any(PreparedStatementCreator.class), any(KeyHolder.class))).thenAnswer(invocation -> {
            PreparedStatementCreator creator = invocation.getArgument(0);
            creator.createPreparedStatement(connection);
            KeyHolder keyHolder = invocation.getArgument(1);
            keyHolder.getKeyList().add(Map.of("id", 4L));
            return 1;
        });
        when(jdbcTemplate.queryForMap("select * from device_models where id = ?", 4L)).thenReturn(Map.of(
            "id", 4L,
            "model_code", "WL-12233",
            "name", "switch123"
        ));
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());

        Map<String, Object> created = service.create("device-models", Map.of(
            "brand_id", 2L,
            "model_code", "wl-12233",
            "name", "switch123",
            "device_category", "SWITCH"
        ));

        assertEquals(4L, created.get("id"));
        verify(connection).prepareStatement(contains("insert into device_models"), aryEq(new String[] {"id"}));
    }

    @Test
    void deleteRejectsSystemDefaultDeviceModel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());
        when(jdbcTemplate.queryForObject(
            "select count(*) from device_models where id = ? and system_default = true",
            Long.class,
            9L
        )).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> service.delete("device-models", 9L));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void deleteAllowsCustomDeviceModel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());
        when(jdbcTemplate.queryForObject(
            "select count(*) from device_models where id = ? and system_default = true",
            Long.class,
            9L
        )).thenReturn(0L);
        when(jdbcTemplate.update("delete from device_models where id = ?", 9L)).thenReturn(1);

        service.delete("device-models", 9L);

        verify(jdbcTemplate).update("delete from device_models where id = ?", 9L);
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
