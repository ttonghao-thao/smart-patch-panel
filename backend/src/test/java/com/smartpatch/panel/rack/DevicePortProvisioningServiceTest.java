package com.smartpatch.panel.rack;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.model.entity.Device;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class DevicePortProvisioningServiceTest {

    @Test
    void createsMissingPhysicalPortsFromSelectedModel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);
        Device device = new Device();
        device.setId(11L);
        device.setModelId(3L);
        mockPorts(jdbcTemplate, 3L, List.<Object[]>of(templateRow(101L, "GE1", "RJ45")), List.of());

        service.provisionMissingPorts(device);

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(101L), eq("GE1"), eq("RJ45"));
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
        mockPorts(jdbcTemplate, 3L, List.<Object[]>of(templateRow(101L, "GE1", "RJ45")), List.of());
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);

        service.provisionPortsForModel(3L);

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(101L), eq("GE1"), eq("RJ45"));
        verify(jdbcTemplate).update(contains("insert into ports"), eq(12L), eq(101L), eq("GE1"), eq("RJ45"));
    }

    @Test
    void keepsInstancePortIdentityWhileSynchronizingTemplateNameAndCoordinatesKey() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);
        Device device = new Device();
        device.setId(11L);
        device.setModelId(3L);
        mockPorts(
            jdbcTemplate,
            3L,
            List.<Object[]>of(templateRow(102L, "GE2", "RJ45")),
            List.<Object[]>of(existingRow(501L, "旧端口名", null))
        );

        service.provisionMissingPorts(device);

        verify(jdbcTemplate).update(
            contains("update ports set model_port_id"),
            eq(102L),
            eq("GE2"),
            eq("RJ45"),
            eq(501L)
        );
    }

    @Test
    void insertsNewTemplatePortWithoutStealingAnExistingStableAssociation() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);
        Device device = new Device();
        device.setId(11L);
        device.setModelId(3L);
        mockPorts(
            jdbcTemplate,
            3L,
            List.<Object[]>of(
                templateRow(100L, "NEW", "RJ45"),
                templateRow(101L, "GE1", "RJ45")
            ),
            List.<Object[]>of(existingRow(501L, "GE1", 101L))
        );

        service.provisionMissingPorts(device);

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(100L), eq("NEW"), eq("RJ45"));
        verify(jdbcTemplate).update(contains("update ports set model_port_id"), eq(101L), eq("GE1"), eq("RJ45"), eq(501L));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void mockPorts(JdbcTemplate jdbcTemplate, Long modelId, List<Object[]> templates, List<Object[]> existing) {
        when(jdbcTemplate.query(contains("from device_model_ports"), any(RowMapper.class), eq(modelId)))
            .thenAnswer(invocation -> mapRows(invocation.getArgument(1), templates));
        when(jdbcTemplate.query(contains("from ports where device_id"), any(RowMapper.class), any(Long.class)))
            .thenAnswer(invocation -> mapRows(invocation.getArgument(1), existing));
    }

    private static List<Object> mapRows(RowMapper<?> mapper, List<Object[]> rows) throws Exception {
        java.sql.ResultSet resultSet = mock(java.sql.ResultSet.class);
        java.util.ArrayList<Object> values = new java.util.ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            Object[] row = rows.get(index);
            when(resultSet.getLong("id")).thenReturn((Long) row[0]);
            when(resultSet.getString(row.length == 3 && row[2] instanceof String ? "port_name" : "name")).thenReturn((String) row[1]);
            if (row.length == 3 && row[2] instanceof String) {
                when(resultSet.getString("port_type")).thenReturn((String) row[2]);
            } else {
                when(resultSet.getObject("model_port_id", Long.class)).thenReturn((Long) row[2]);
            }
            values.add(mapper.mapRow(resultSet, index));
        }
        return values;
    }

    private static Object[] templateRow(Long id, String name, String type) {
        return new Object[] {id, name, type};
    }

    private static Object[] existingRow(Long id, String name, Long modelPortId) {
        return new Object[] {id, name, modelPortId};
    }
}
