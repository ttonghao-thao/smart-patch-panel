package com.smartpatch.panel.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class GenericCrudServiceDeviceModelTest {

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
    void updateAllowsMultipleActiveMqttClientConfigsForDifferentCustomers() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());
        when(jdbcTemplate.update(
            org.mockito.ArgumentMatchers.startsWith("update mqtt_client_configs"),
            org.mockito.ArgumentMatchers.any(Object[].class)
        )).thenReturn(1);
        when(jdbcTemplate.queryForMap("select * from mqtt_client_configs where id = ?", 2L)).thenReturn(java.util.Map.of(
            "id", 2L,
            "customer_id", "CUST_002",
            "customer_type", 1
        ));

        java.util.Map<String, Object> result = service.update("mqtt-configs", 2L, java.util.Map.of(
            "customer_id", "CUST_002",
            "customer_type", 1,
            "enabled", true,
            "status", "ACTIVE"
        ));

        assertEquals("CUST_002", result.get("customer_id"));
        verify(jdbcTemplate).update(
            org.mockito.ArgumentMatchers.startsWith("update mqtt_client_configs"),
            org.mockito.ArgumentMatchers.any(Object[].class)
        );
    }

    @Test
    void updateRejectsSecondSystemDefaultMqttCustomer() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GenericCrudService service = new GenericCrudService(jdbcTemplate, new ResourceRegistry());
        when(jdbcTemplate.queryForObject(
            "select count(*) from mqtt_client_configs where customer_type = 0 and id <> ?",
            Long.class,
            2L
        )).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> service.update("mqtt-configs", 2L, java.util.Map.of(
            "customer_id", "CUST_002",
            "customer_type", 0,
            "enabled", true,
            "status", "ACTIVE"
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(jdbcTemplate, never()).update(
            org.mockito.ArgumentMatchers.startsWith("update mqtt_client_configs"),
            org.mockito.ArgumentMatchers.any(Object[].class)
        );
    }
}
