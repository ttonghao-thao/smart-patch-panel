package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.model.entity.Device;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class DevicePlacementServiceTest {

    private final DevicePlacementService service = new DevicePlacementService(null);

    @Test
    void cableManagerUsesModelHeightWithoutNetworkConfigurationAndChecksOverlap() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        DevicePlacementService placement = new DevicePlacementService(jdbc);
        Device device = new Device();
        device.setDeviceId("CABLE-01");
        device.setModelId(3L);
        device.setRackId(9L);
        device.setStartU(41);
        device.setUHeight(1);
        device.setIpAddress("192.0.2.1");
        when(jdbc.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(1L);
        when(jdbc.queryForObject("select capacity_u from racks where id = ? for update", Integer.class, 9L)).thenReturn(42);
        when(jdbc.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "CABLE-2U", "deviceCategory", "CABLE_MANAGER", "uHeight", 2));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            ArgumentMatchers.<Object[]>any())).thenReturn(List.of());
        placement.validate(device, null);
        assertEquals("CABLE_MANAGER", device.getDeviceType());
        assertEquals(2, device.getUHeight());
        org.junit.jupiter.api.Assertions.assertNull(device.getSnmpVersion());
        org.junit.jupiter.api.Assertions.assertNull(device.getIpAddress());
        device.setStartU(42);
        assertThrows(ResponseStatusException.class, () -> placement.validate(device, null));
        device.setStartU(41);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            ArgumentMatchers.<Object[]>any())).thenReturn(List.of(new DevicePlacementService.OccupiedRange(42, 1)));
        assertThrows(ResponseStatusException.class, () -> placement.validate(device, null));
    }

    @Test
    void acceptsPlacementInsideRackWithoutOverlap() {
        assertDoesNotThrow(() -> service.validatePlacement(42, 10, 2, List.of(
            new DevicePlacementService.OccupiedRange(20, 2)
        )));
    }

    @Test
    void rejectsPlacementOutsideRackCapacity() {
        assertThrows(ResponseStatusException.class, () ->
            service.validatePlacement(42, 42, 2, List.of())
        );
    }

    @Test
    void rejectsNonPositiveHeight() {
        assertThrows(ResponseStatusException.class, () ->
            service.validatePlacement(42, 1, 0, List.of())
        );
    }

    @Test
    void rejectsPlacementOverlappingExistingDevice() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () ->
            service.validatePlacement(42, 10, 3, List.of(
                new DevicePlacementService.OccupiedRange(12, 2)
            ))
        );

        assertEquals("安装失败：U12 已被其他设备占用", error.getReason());
    }

    @Test
    void threeUnitDeviceReportsTheExactOccupiedConflict() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () ->
            service.validatePlacement(42, 2, 3, List.of(
                new DevicePlacementService.OccupiedRange(4, 1)
            ))
        );

        assertEquals("安装失败：U4 已被其他设备占用", error.getReason());
    }

    @Test
    void validateCreateDeviceUsesPostgresFriendlyOccupiedQueryWithoutNullTypeProbe() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId("SW-001");
        device.setRackId(9L);
        device.setModelId(3L);
        device.setStartU(1);
        device.setStartU(12);
        device.setUHeight(1);
        device.setSnmpVersion("v2c");
        device.setSnmpCommunity("public");
        when(jdbcTemplate.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(1L);
        when(jdbcTemplate.queryForObject("select capacity_u from racks where id = ? for update", Integer.class, 9L)).thenReturn(42);
        when(jdbcTemplate.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "SW-24", "deviceCategory", "SWITCH", "uHeight", 1));
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            ArgumentMatchers.<Object[]>any()
        )).thenReturn(List.of());

        placementService.validate(device, null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(
            sql.capture(),
            ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            eq(9L)
        );
        assertFalse(sql.getValue().contains("? is null"));
    }

    @Test
    void validateUsesTemplateUHeightInsteadOfEditableDeviceHeight() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId("PP-001");
        device.setRackId(9L);
        device.setModelId(3L);
        device.setStartU(41);
        device.setUHeight(1);
        when(jdbcTemplate.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(1L);
        when(jdbcTemplate.queryForObject("select capacity_u from racks where id = ? for update", Integer.class, 9L)).thenReturn(42);
        when(jdbcTemplate.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "PP-24", "deviceCategory", "ELECTRONIC_PATCH_PANEL", "uHeight", 2));
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            ArgumentMatchers.<Object[]>any()
        )).thenReturn(List.of());

        placementService.validate(device, null);

        assertEquals(2, device.getUHeight());
    }

    @Test
    void validateExistingOccupancyUsesTemplateUHeightJoin() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId("DTU-001");
        device.setRackId(9L);
        device.setModelId(3L);
        device.setStartU(10);
        device.setUHeight(1);
        when(jdbcTemplate.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(1L);
        when(jdbcTemplate.queryForObject("select capacity_u from racks where id = ? for update", Integer.class, 9L)).thenReturn(42);
        when(jdbcTemplate.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "DTU-4", "deviceCategory", "DTU", "uHeight", 1));
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            ArgumentMatchers.<Object[]>any()
        )).thenReturn(List.of());

        placementService.validate(device, 5L);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(
            sql.capture(),
            ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            eq(9L),
            eq(5L)
        );
        assertTrue(sql.getValue().contains("coalesce(dm.u_height, d.u_height)"));
        assertTrue(sql.getValue().contains("left join device_models dm"));
    }

    @Test
    void validateRejectsRackOutsideWiringRoom() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId("SW-OUTSIDE");
        device.setRackId(9L);
        device.setModelId(3L);
        device.setStartU(1);
        when(jdbcTemplate.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(0L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> placementService.validate(device, null));

        assertTrue(error.getReason().contains("配线间"));
    }

    @Test
    void validateRejectsRackPlacementWhenDeviceTypeDoesNotSupportIt() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId("OTHER-001");
        device.setRackId(9L);
        device.setModelId(3L);
        device.setStartU(1);
        when(jdbcTemplate.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(1L);
        when(jdbcTemplate.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "OTHER", "deviceCategory", "OTHER", "uHeight", 1));
        when(jdbcTemplate.queryForMap(contains("from device_types"), eq("OTHER")))
            .thenReturn(Map.of("enabled", true, "supports_rack", false, "supports_ip", true));

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> placementService.validate(device, null));

        assertTrue(error.getReason().contains("不支持机柜安装"));
    }

    @Test
    void patchPanelKeepsOptionalDisplayIpAndClearsSnmp() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId(" PP-001 ");
        device.setRackId(9L);
        device.setModelId(3L);
        device.setIpAddress("192.168.1.20");
        device.setSnmpVersion("v2c");
        device.setSnmpCommunity("public");
        device.setStartU(1);
        when(jdbcTemplate.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(1L);
        when(jdbcTemplate.queryForObject("select capacity_u from racks where id = ? for update", Integer.class, 9L)).thenReturn(42);
        when(jdbcTemplate.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "PP-24", "deviceCategory", "ELECTRONIC_PATCH_PANEL", "uHeight", 1));
        when(jdbcTemplate.query(
            anyString(),
            ArgumentMatchers.<RowMapper<DevicePlacementService.OccupiedRange>>any(),
            ArgumentMatchers.<Object[]>any()
        )).thenReturn(List.of());

        placementService.validate(device, null);

        assertEquals("PP-001", device.getDeviceId());
        assertEquals("PP-24", device.getModel());
        assertEquals("192.168.1.20", device.getIpAddress());
        assertEquals(null, device.getSnmpVersion());
        assertEquals(null, device.getSnmpCommunity());
    }

    @ParameterizedTest
    @CsvSource({", , ,", "' ', ' ', ,", "' V2C ', , v2c,", ", ' site-ro ', , site-ro"})
    void switchAcceptsOptionalSnmpFields(String version, String community, String expectedVersion, String expectedCommunity) {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId("SW-ASSET");
        device.setModelId(3L);
        device.setSnmpVersion(version);
        device.setSnmpCommunity(community);
        when(jdbcTemplate.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "SW-24", "deviceCategory", "SWITCH", "uHeight", 1));

        placementService.validate(device, null);

        assertEquals("READY", device.getProfileStatus());
        assertEquals(expectedVersion, device.getSnmpVersion());
        assertEquals(expectedCommunity, device.getSnmpCommunity());
    }

    @Test
    void switchRejectsSnmpV3BecauseCollectorHasNoV3CredentialsPath() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DevicePlacementService placementService = new DevicePlacementService(jdbcTemplate);
        Device device = new Device();
        device.setDeviceId("SW-V3");
        device.setRackId(9L);
        device.setModelId(3L);
        device.setStartU(1);
        device.setSnmpVersion("v3");
        device.setSnmpCommunity("legacy");
        when(jdbcTemplate.queryForObject(contains("join rooms"), eq(Long.class), eq(9L))).thenReturn(1L);
        when(jdbcTemplate.queryForMap(contains("from device_models"), eq(3L)))
            .thenReturn(Map.of("modelCode", "SW-24", "deviceCategory", "SWITCH", "uHeight", 1));

        ResponseStatusException error = assertThrows(
            ResponseStatusException.class,
            () -> placementService.validate(device, null)
        );

        assertTrue(error.getReason().contains("仅支持 SNMP v1 或 v2c"));
    }
}
