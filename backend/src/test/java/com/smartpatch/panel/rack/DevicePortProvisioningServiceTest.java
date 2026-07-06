package com.smartpatch.panel.rack;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.model.entity.Device;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DevicePortProvisioningServiceTest {

    @Test
    void createsMissingPhysicalPortsFromSelectedModel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);
        Device device = new Device();
        device.setId(11L);
        device.setModelId(3L);

        service.provisionMissingPorts(device);

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(3L), eq(11L));
    }

    @Test
    void skipsDevicesWithoutModel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);
        Device device = new Device();
        device.setId(11L);

        service.provisionMissingPorts(device);

        verify(jdbcTemplate, never()).update(contains("insert into ports"), org.mockito.ArgumentMatchers.any(Object[].class));
    }

    @Test
    void provisionsAllDevicesUsingTemplateAfterPortCoordinatesAreSaved() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList("select id from devices where model_id = ? order by id", Long.class, 3L))
            .thenReturn(List.of(11L, 12L));
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);

        service.provisionPortsForModel(3L);

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(3L), eq(11L));
        verify(jdbcTemplate).update(contains("insert into ports"), eq(12L), eq(3L), eq(12L));
    }
}
