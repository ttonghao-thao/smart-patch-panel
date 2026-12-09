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
    void cableManagerNeverCreatesInstancePorts() {
        org.springframework.jdbc.core.JdbcTemplate jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
        com.smartpatch.panel.model.entity.Device device = new com.smartpatch.panel.model.entity.Device();
        device.setId(7L);
        device.setModelId(3L);
        device.setDeviceType("CABLE_MANAGER");
        new DevicePortProvisioningService(jdbc).provisionMissingPorts(device);
        org.mockito.Mockito.verifyNoInteractions(jdbc);
    }

    @Test
    void createsMissingPhysicalPortsFromSelectedModel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);
        Device device = new Device();
        device.setId(11L);
        device.setModelId(3L);
        mockPorts(jdbcTemplate, 3L, List.<Object[]>of(templateRow(101L, "GE1", "RJ45")), List.of());

        service.provisionMissingPorts(device);

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(101L), eq(1), eq("GE1"), eq("RJ45"), eq("BUSINESS"));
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

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(101L), eq(1), eq("GE1"), eq("RJ45"), eq("BUSINESS"));
        verify(jdbcTemplate).update(contains("insert into ports"), eq(12L), eq(101L), eq(1), eq("GE1"), eq("RJ45"), eq("BUSINESS"));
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
            List.<Object[]>of(existingRow(501L, 1, "旧端口名", null))
        );

        service.provisionMissingPorts(device);

        verify(jdbcTemplate).update(
            contains("update ports set device_id"),
            eq(11L),
            eq(102L),
            eq(1),
            eq("GE2"),
            eq("RJ45"), eq("BUSINESS"),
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
                templateRow(101L, "GE1", "RJ45", 2)
            ),
            List.<Object[]>of(existingRow(501L, 2, "GE1", 101L))
        );

        service.provisionMissingPorts(device);

        verify(jdbcTemplate).update(contains("insert into ports"), eq(11L), eq(100L), eq(1), eq("NEW"), eq("RJ45"), eq("BUSINESS"));
        verify(jdbcTemplate).update(contains("update ports set device_id"), eq(11L), eq(101L), eq(2), eq("GE1"), eq("RJ45"), eq("BUSINESS"), eq(501L));
    }

    @Test
    void detachesChangingRowsBeforeSwappingBusinessPortOrder() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePortProvisioningService service = new DevicePortProvisioningService(jdbcTemplate);
        Device device = new Device();
        device.setId(11L);
        device.setModelId(3L);
        mockPorts(
            jdbcTemplate,
            3L,
            List.<Object[]>of(
                templateRow(101L, "GE1", "RJ45", 2),
                templateRow(102L, "GE2", "RJ45", 1)
            ),
            List.<Object[]>of(
                existingRow(501L, 1, "GE1", 101L),
                existingRow(502L, 2, "GE2", 102L)
            )
        );

        service.provisionMissingPorts(device);

        var inOrder = org.mockito.Mockito.inOrder(jdbcTemplate);
        inOrder.verify(jdbcTemplate).update("update ports set device_id = null where id = ?", 501L);
        inOrder.verify(jdbcTemplate).update("update ports set device_id = null where id = ?", 502L);
        inOrder.verify(jdbcTemplate).update(
            contains("update ports set device_id"),
            eq(11L), eq(101L), eq(2), eq("GE1"), eq("RJ45"), eq("BUSINESS"), eq(501L)
        );
        inOrder.verify(jdbcTemplate).update(
            contains("update ports set device_id"),
            eq(11L), eq(102L), eq(1), eq("GE2"), eq("RJ45"), eq("BUSINESS"), eq(502L)
        );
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
            if (row[3] instanceof Integer) {
                when(resultSet.getString("port_name")).thenReturn((String) row[1]);
                when(resultSet.getString("port_type")).thenReturn((String) row[2]);
                when(resultSet.getString("port_purpose")).thenReturn("BUSINESS");
                when(resultSet.getInt("port_order")).thenReturn((Integer) row[3]);
            } else {
                when(resultSet.getInt("port_id")).thenReturn((Integer) row[1]);
                when(resultSet.getString("port_name")).thenReturn((String) row[2]);
                when(resultSet.getObject("model_port_id", Long.class)).thenReturn((Long) row[3]);
            }
            values.add(mapper.mapRow(resultSet, index));
        }
        return values;
    }

    private static Object[] templateRow(Long id, String name, String type) {
        return templateRow(id, name, type, 1);
    }

    private static Object[] templateRow(Long id, String name, String type, int order) {
        return new Object[] {id, name, type, order};
    }

    private static Object[] existingRow(Long id, int portId, String name, Long modelPortId) {
        return new Object[] {id, portId, name, modelPortId};
    }
}
