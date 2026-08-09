package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class PortTopologyServiceTest {

    private final PortTopologyService service = new PortTopologyService(null, null, null, null);

    @Test
    void acceptsTwoDifferentUnusedEndpoints() {
        assertDoesNotThrow(() -> service.validateEndpointPair(1L, 2L, Set.of()));
    }

    @Test
    void rejectsSelfLink() {
        assertThrows(ResponseStatusException.class, () ->
            service.validateEndpointPair(1L, 1L, Set.of())
        );
    }

    @Test
    void rejectsEndpointAlreadyUsedByAnotherPlannedLink() {
        assertThrows(ResponseStatusException.class, () ->
            service.validateEndpointPair(1L, 2L, Set.of(2L))
        );
    }

    @Test
    void rejectsDtuInPlannedLinks() {
        assertThrows(ResponseStatusException.class, () ->
            service.validateLinkTypePair("DTU_SWITCH", "DTU", "SWITCH")
        );
        assertThrows(ResponseStatusException.class, () ->
            service.validateLinkTypePair("DTU_SWITCH", "DTU", "ELECTRONIC_PATCH_PANEL")
        );
    }

    @Test
    void validatesSwitchPatchLinkType() {
        assertDoesNotThrow(() -> service.validateLinkTypePair("SWITCH_PATCH", "SWITCH", "ELECTRONIC_PATCH_PANEL"));
        assertThrows(ResponseStatusException.class, () ->
            service.validateLinkTypePair("SWITCH_PATCH", "DTU", "ELECTRONIC_PATCH_PANEL")
        );
    }

    @Test
    void createsImportedPlanThroughTheSameActiveResourceValidation() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortLinkStatusService statusService = mock(PortLinkStatusService.class);
        RackEventPublisher eventPublisher = mock(RackEventPublisher.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, statusService, eventPublisher, null);
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(7L), eq(11L), eq(22L))).thenReturn(2);
        when(jdbcTemplate.queryForList(contains("coalesce(p.port_type"), eq(11L), eq(22L))).thenReturn(List.of(
            Map.of("id", 11L, "port_type", "RJ45", "device_type", "SWITCH"),
            Map.of("id", 22L, "port_type", "RJ45", "device_type", "ELECTRONIC_PATCH_PANEL")
        ));
        when(jdbcTemplate.queryForList(contains("select floor.building_id"), eq(Long.class), eq(7L), eq(22L))).thenReturn(List.of(5L));
        when(jdbcTemplate.queryForObject(contains("from info_points info_point"), eq(Integer.class), eq(33L), eq(5L))).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("select port_id"), eq(Long.class))).thenReturn(List.of());
        when(jdbcTemplate.queryForMap(contains("insert into planned_port_links"), eq(7L), eq(11L), eq(22L), eq(33L), eq("STATIC"), eq(44L), eq("IP-001 配线链路")))
            .thenReturn(Map.of("id", 55L, "rack_id", 7L));
        when(statusService.statusesForRack(7L)).thenReturn(List.of());

        Map<String, Object> result = topologyService.createStaticPlannedLink(7L, 11L, 22L, 33L, 44L, "IP-001 配线链路");

        assertEquals(55L, result.get("id"));
        verify(eventPublisher).publish(eq(7L), eq("LINK_CHANGED"), any());
    }

    @Test
    void rejectsLinksWhenRackDeviceOrPortIsNotActiveAndUsable() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, null, null, null);
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(7L), eq(11L), eq(22L))).thenReturn(1);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
            topologyService.validatePlannedLink(7L, 11L, 22L, 33L)
        );

        assertEquals("端口、设备、机柜或所属位置不存在、未启用或不属于当前机柜", exception.getReason());
    }

    @Test
    void rejectsInactiveOrCrossBuildingInformationPoint() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, null, null, null);
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(7L), eq(11L), eq(22L))).thenReturn(2);
        when(jdbcTemplate.queryForList(contains("coalesce(p.port_type"), eq(11L), eq(22L))).thenReturn(List.of(
            Map.of("id", 11L, "port_type", "RJ45", "device_type", "SWITCH"),
            Map.of("id", 22L, "port_type", "RJ45", "device_type", "ELECTRONIC_PATCH_PANEL")
        ));
        when(jdbcTemplate.queryForList(contains("select floor.building_id"), eq(Long.class), eq(7L), eq(22L))).thenReturn(List.of(5L));
        when(jdbcTemplate.queryForObject(contains("from info_points info_point"), eq(Integer.class), eq(33L), eq(5L))).thenReturn(0);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
            topologyService.validatePlannedLink(7L, 11L, 22L, 33L)
        );

        assertEquals("信息点不存在、未启用、已被占用或不属于配线架所在楼栋", exception.getReason());
    }
}
