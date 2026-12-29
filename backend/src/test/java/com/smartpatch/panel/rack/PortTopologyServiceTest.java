package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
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
        RackEventPublisher eventPublisher = mock(RackEventPublisher.class);
        PlannedLinkVerificationService verificationService = mock(PlannedLinkVerificationService.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, eventPublisher, null, verificationService);
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(11L), eq(22L), eq(7L))).thenReturn(2);
        when(jdbcTemplate.queryForList(contains("coalesce(p.port_type"), eq(11L), eq(22L))).thenReturn(List.of(
            Map.of("id", 11L, "rack_id", 7L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "SWITCH"),
            Map.of("id", 22L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "ELECTRONIC_PATCH_PANEL")
        ));
        when(jdbcTemplate.queryForList(contains("select floor.building_id"), eq(Long.class), eq(7L), eq(22L))).thenReturn(List.of(5L));
        when(jdbcTemplate.queryForObject(contains("from info_points info_point"), eq(Integer.class), eq(33L), eq(5L), eq(null), eq(null))).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("select port_id"), eq(Long.class), eq(null), eq(null), eq(null), eq(null))).thenReturn(List.of());
        when(jdbcTemplate.queryForMap(contains("insert into planned_port_links"), eq(7L), eq(11L), eq(22L), eq(33L), eq("STATIC"), eq(44L), eq("IP-001 配线链路"), eq(null)))
            .thenReturn(Map.of("id", 55L, "rack_id", 7L));

        Map<String, Object> result = topologyService.createStaticPlannedLink(7L, 11L, 22L, 33L, 44L, "IP-001 配线链路");

        assertEquals(55L, result.get("id"));
        verify(eventPublisher).publishAfterCommit(eq(7L), eq("LINK_CHANGED"), any());
        verify(verificationService).request(55L, "PLAN_CREATED");
    }

    @Test
    void rejectsLinksWhenRackDeviceOrPortIsNotActiveAndUsable() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, null, null, null);
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(11L), eq(22L), eq(7L))).thenReturn(1);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
            topologyService.validatePlannedLink(7L, 11L, 22L, 33L)
        );

        assertEquals("请核对端口和设备已启用、已上架且资料完整，两端应在同一楼栋、客户一致并包含当前机柜", exception.getReason());
    }

    @Test
    void rejectsInactiveOrCrossBuildingInformationPoint() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, null, null, null);
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(11L), eq(22L), eq(7L))).thenReturn(2);
        when(jdbcTemplate.queryForList(contains("coalesce(p.port_type"), eq(11L), eq(22L))).thenReturn(List.of(
            Map.of("id", 11L, "rack_id", 7L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "SWITCH"),
            Map.of("id", 22L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "ELECTRONIC_PATCH_PANEL")
        ));
        when(jdbcTemplate.queryForList(contains("select floor.building_id"), eq(Long.class), eq(7L), eq(22L))).thenReturn(List.of(5L));
        when(jdbcTemplate.queryForObject(contains("from info_points info_point"), eq(Integer.class), eq(33L), eq(5L), eq(null), eq(null))).thenReturn(0);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
            topologyService.validatePlannedLink(7L, 11L, 22L, 33L)
        );

        assertEquals("信息点不存在、未启用、已被占用或不属于机柜所在楼栋", exception.getReason());
    }

    @Test
    void acceptsManualPlannedLinkWithoutInformationPoint() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, null, null, null);
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(11L), eq(22L), eq(7L))).thenReturn(2);
        when(jdbcTemplate.queryForList(contains("coalesce(p.port_type"), eq(11L), eq(22L))).thenReturn(List.of(
            Map.of("id", 11L, "rack_id", 7L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "SWITCH"),
            Map.of("id", 22L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "ELECTRONIC_PATCH_PANEL")
        ));
        when(jdbcTemplate.queryForList(contains("select port_id"), eq(Long.class), eq(null), eq(null), eq(null), eq(null))).thenReturn(List.of());

        PortTopologyService.EndpointPair pair = topologyService.validatePlannedLink(7L, 11L, 22L, null);

        assertEquals(11L, pair.switchPortId());
        assertEquals(22L, pair.panelPortId());
        verify(jdbcTemplate, never()).queryForObject(contains("from info_points info_point"), eq(Integer.class), any(), any(), any(), any());
    }

    @Test
    void filtersAvailableInformationPointsByOperationalKeywords() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, null, null, null);
        when(jdbcTemplate.queryForList(contains("select floor.building_id"), eq(Long.class), eq(7L), eq(22L)))
            .thenReturn(List.of(5L));
        when(jdbcTemplate.queryForList(
            contains("coalesce(profile.ip_address, '') ilike ?"),
            eq(5L),
            eq(null),
            eq(null),
            eq("%10.8.1%"),
            eq("%10.8.1%"),
            eq("%10.8.1%"),
            eq("%10.8.1%"),
            eq("%10.8.1%")
        )).thenReturn(List.of(Map.of("id", 33L, "infoPointId", "IP-001")));

        List<Map<String, Object>> result = topologyService.availableInfoPoints(7L, 22L, null, null, null, " 10.8.1 ");

        assertEquals(1, result.size());
        assertEquals("IP-001", result.get(0).get("infoPointId"));
    }

    @Test
    void rejectsStaticPlannedLinkWithoutInformationPoint() {
        PortTopologyService topologyService = new PortTopologyService(null, null, null, null);
        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
            topologyService.createStaticPlannedLink(7L, 11L, 22L, null, 44L, "静态链路")
        );
        assertEquals("静态链路必须绑定信息点", exception.getReason());
    }

    @Test
    void keepsImportedPlannedLinkReadOnlyDuringEndpointMove() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, null, null, null);
        when(jdbcTemplate.queryForList(contains("port_rack(port_b_id) as panel_rack_id from planned_port_links"), eq(55L), eq(7L))).thenReturn(List.of(
            Map.of("id", 55L, "rack_id", 7L, "source", "STATIC", "status", "ACTIVE", "version", 0L)
        ));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () ->
            topologyService.moveManualEndpoint(7L, 55L, "PANEL", 23L, 0L, "admin", "trace-1")
        );

        assertEquals("静态导入规划保持只读，请通过静态链路数据调整", exception.getReason());
    }

    @Test
    void movesOnlyTheSelectedManualEndpointAndKeepsInformationPoint() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RackEventPublisher eventPublisher = mock(RackEventPublisher.class);
        PlannedLinkVerificationService verificationService = mock(PlannedLinkVerificationService.class);
        PortTopologyService topologyService = new PortTopologyService(jdbcTemplate, eventPublisher, null, verificationService);
        when(jdbcTemplate.queryForList(contains("port_rack(port_b_id) as panel_rack_id from planned_port_links"), eq(55L), eq(7L))).thenReturn(List.of(
            Map.of(
                "id", 55L,
                "rack_id", 7L,
                "source", "MANUAL",
                "status", "ACTIVE",
                "version", 0L,
                "port_a_id", 11L,
                "port_b_id", 22L,
                "info_point_id", 33L
            )
        ));
        when(jdbcTemplate.queryForObject(contains("from ports p"), eq(Integer.class), eq(11L), eq(23L), eq(7L))).thenReturn(2);
        when(jdbcTemplate.queryForList(contains("coalesce(p.port_type"), eq(11L), eq(23L))).thenReturn(List.of(
            Map.of("id", 11L, "rack_id", 7L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "SWITCH"),
            Map.of("id", 23L, "port_type", "RJ45", "port_purpose", "BUSINESS", "media", "COPPER", "device_type", "ELECTRONIC_PATCH_PANEL")
        ));
        when(jdbcTemplate.queryForList(contains("select floor.building_id"), eq(Long.class), eq(7L), eq(23L))).thenReturn(List.of(5L));
        when(jdbcTemplate.queryForObject(contains("from info_points info_point"), eq(Integer.class), eq(33L), eq(5L), eq(55L), eq(55L))).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("select port_id"), eq(Long.class), eq(55L), eq(55L), eq(55L), eq(55L))).thenReturn(List.of());
        when(jdbcTemplate.queryForMap(contains("update planned_port_links"), eq(7L), eq(11L), eq(23L), eq(55L), eq(7L), eq(0L)))
            .thenReturn(Map.of("id", 55L, "rack_id", 7L));
        when(jdbcTemplate.queryForList(contains("from planned_port_links link"), eq(300000L), eq(7L))).thenReturn(List.of(
            Map.of("id", 55L, "rack_id", 7L, "port_a_id", 11L, "port_b_id", 23L, "info_point_id", 33L, "version", 1L)
        ));

        Map<String, Object> moved = topologyService.moveManualEndpoint(7L, 55L, "PANEL", 23L, 0L, "admin", "trace-1");

        assertEquals(11L, moved.get("port_a_id"));
        assertEquals(23L, moved.get("port_b_id"));
        assertEquals(33L, moved.get("info_point_id"));
        verify(eventPublisher).publishAfterCommit(eq(7L), eq("LINK_CHANGED"), any());
        verify(verificationService).request(55L, "PLAN_ENDPOINT_MOVED");
    }
}
