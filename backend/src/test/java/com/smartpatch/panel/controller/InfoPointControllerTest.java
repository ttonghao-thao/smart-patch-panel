package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.smartpatch.panel.mapper.InfoPointMapper;
import com.smartpatch.panel.model.entity.InfoPoint;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class InfoPointControllerTest {

    @Test
    void createRejectsInformationPointIdOutsideAllowedCharacters() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createPoint(Map.of(
            "code", "IP_001",
            "floorId", 1L,
            "roomId", 2L
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(mapper, never()).insert(any(InfoPoint.class));
    }

    @Test
    void createRequiresLocationEvenWhenOptionalPropertiesAreBlank() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createPoint(Map.of(
            "code", "IP-001"
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(mapper, never()).insert(any(InfoPoint.class));
    }

    @Test
    void updateAllowsCodeHostNameAndOptionalMacAddressChanges() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        InfoPoint existing = new InfoPoint();
        existing.setId(9L);
        existing.setCode("IP-001");
        existing.setName("旧名称");
        existing.setFloorId(1L);
        existing.setRoomId(2L);
        when(mapper.selectById(9L)).thenReturn(existing);
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(mapper.updateById(any(InfoPoint.class))).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("from rooms r"), eq(2L), eq(1L)))
            .thenReturn(List.of(Map.of(
                "buildingName", "一号楼", "floorName", "一层", "floorNo", 1,
                "roomName", "101", "roomCode", "101", "roomType", "NORMAL"
            )));
        when(jdbcTemplate.queryForObject(contains("from info_point_profiles"), eq(Long.class), eq("CC-DD"), eq(9L))).thenReturn(0L);
        when(jdbcTemplate.queryForList(contains("from info_points ip"), eq(9L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "IP-001", "macAddress", "AA-BB")));

        controller.updatePoint(9L, Map.of(
            "floorId", 1L,
            "roomId", 2L,
            "code", "IP-999",
            "hostName", "新主机",
            "macAddress", "CC-DD",
            "serviceType", "AP",
            "department", "研发部"
        ));

        verify(mapper).updateById(org.mockito.ArgumentMatchers.<InfoPoint>argThat(point ->
            Long.valueOf(9L).equals(point.getId())
                && "IP-999".equals(point.getCode())
                && "新主机".equals(point.getName())
                && "AP".equals(point.getServiceType())
        ));
        verify(jdbcTemplate).update(contains("insert into info_point_profiles"), eq(9L), any(), any(), eq("研发部"), any(), eq("CC-DD"), any());
    }

    @Test
    void updateRejectsUnsupportedInformationPointServiceType() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        InfoPoint existing = new InfoPoint();
        existing.setId(9L);
        existing.setCode("IP-001");
        existing.setFloorId(1L);
        existing.setRoomId(2L);
        when(mapper.selectById(9L)).thenReturn(existing);
        when(jdbcTemplate.queryForList(contains("from rooms r"), eq(2L), eq(1L)))
            .thenReturn(List.of(Map.of(
                "buildingName", "一号楼", "floorName", "一层", "floorNo", 1,
                "roomName", "101", "roomCode", "101", "roomType", "NORMAL"
            )));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.updatePoint(9L, Map.of(
            "floorId", 1L,
            "roomId", 2L,
            "code", "IP-001",
            "hostName", "主机",
            "serviceType", "UNKNOWN"
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(mapper, never()).updateById(any(InfoPoint.class));
    }

    @Test
    void roomInfoPointSummaryReturnsCountAndNames() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("where ip.floor_id = ?"), eq(1L), eq(2L)))
            .thenReturn(List.of(
                Map.of("id", 7L, "code", "IP-001"),
                Map.of("id", 8L, "code", "IP-002")
            ));

        Map<String, Object> summary = controller.roomSummary(1L, 2L);

        assertEquals(2, summary.get("count"));
        assertEquals(List.of("IP-001", "IP-002"), summary.get("names"));
    }

    @Test
    void updatePositionPersistsDraggedInfoPointCoordinates() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        InfoPoint point = new InfoPoint();
        point.setId(5L);
        point.setFloorId(1L);
        when(mapper.selectById(5L)).thenReturn(point);
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(7L), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.update(
            contains("update info_points set map_asset_id"),
            eq(7L),
            eq(new BigDecimal("25.5")),
            eq(new BigDecimal("48.75")),
            eq(5L)
        )).thenReturn(1);

        Map<String, Object> result = controller.updatePosition(5L, Map.of(
            "floorId", 1L,
            "mapAssetId", 7L,
            "xPercent", 25.5,
            "yPercent", 48.75
        ));

        assertEquals(new BigDecimal("25.5"), result.get("xPercent"));
        assertEquals(new BigDecimal("48.75"), result.get("yPercent"));
        verify(jdbcTemplate).update(
            contains("update info_points set map_asset_id"),
            eq(7L),
            eq(new BigDecimal("25.5")),
            eq(new BigDecimal("48.75")),
            eq(5L)
        );
    }

    @Test
    void createMapMarkerPersistsCoordinatesBeforeReturningSuccess() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(7L), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.queryForList(contains("from rooms r"), eq(2L), eq(1L)))
            .thenReturn(List.of(Map.of(
                "buildingName", "一号楼", "floorName", "一层", "floorNo", 1,
                "roomName", "弱电间 101", "roomCode", "101", "roomType", "NORMAL"
            )));
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(mapper.insert(any(InfoPoint.class))).thenAnswer(invocation -> {
            invocation.<InfoPoint>getArgument(0).setId(12L);
            return 1;
        });
        when(jdbcTemplate.update(
            contains("update info_points set map_asset_id"),
            eq(7L),
            eq(new BigDecimal("25.5")),
            eq(new BigDecimal("48.75")),
            eq(12L)
        )).thenReturn(1);

        InfoPoint result = controller.createMapMarker(Map.of(
            "floorId", 1L,
            "roomId", 2L,
            "mapAssetId", 7L,
            "code", "PPP-001",
            "xPercent", 25.5,
            "yPercent", 48.75,
            "status", "ACTIVE"
        ));

        assertEquals(12L, result.getId());
        assertEquals(7L, result.getMapAssetId());
        assertEquals(new BigDecimal("25.5"), result.getXPercent());
        assertEquals(new BigDecimal("48.75"), result.getYPercent());
        verify(mapper).insert(org.mockito.ArgumentMatchers.<InfoPoint>argThat(point ->
            "PPP-001".equals(point.getCode())
                && Long.valueOf(1L).equals(point.getFloorId())
                && Long.valueOf(2L).equals(point.getRoomId())
        ));
    }

    @Test
    void createMapMarkerRetryPositionsExistingUnplacedPointInSameRoom() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        InfoPoint existing = new InfoPoint();
        existing.setId(13L);
        existing.setFloorId(1L);
        existing.setRoomId(2L);
        existing.setCode("PPP-001");
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);
        when(jdbcTemplate.queryForObject(contains("from map_assets"), eq(Long.class), eq(7L), eq(1L))).thenReturn(1L);
        when(jdbcTemplate.update(
            contains("update info_points set map_asset_id"),
            eq(7L),
            eq(new BigDecimal("30")),
            eq(new BigDecimal("40")),
            eq(13L)
        )).thenReturn(1);

        InfoPoint result = controller.createMapMarker(Map.of(
            "floorId", 1L,
            "roomId", 2L,
            "mapAssetId", 7L,
            "code", "PPP-001",
            "xPercent", 30,
            "yPercent", 40
        ));

        assertEquals(13L, result.getId());
        assertEquals(new BigDecimal("30"), result.getXPercent());
        assertEquals(new BigDecimal("40"), result.getYPercent());
        verify(mapper, never()).insert(any(InfoPoint.class));
    }

    @Test
    void mapMarkersReturnsExplicitPersistedCoordinatesForFloorPlanRendering() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("ip.map_asset_id as \"mapAssetId\""), eq(1L)))
            .thenReturn(List.of(Map.of(
                "id", 15L,
                "floorId", 1L,
                "roomId", 2L,
                "mapAssetId", 7L,
                "code", "PP-0000",
                "xPercent", new BigDecimal("30.25"),
                "yPercent", new BigDecimal("40.75")
            )));

        List<Map<String, Object>> result = controller.mapMarkers(1L);

        assertEquals(1, result.size());
        assertEquals(7L, result.get(0).get("mapAssetId"));
        assertEquals(new BigDecimal("30.25"), result.get(0).get("xPercent"));
        assertEquals(new BigDecimal("40.75"), result.get(0).get("yPercent"));
    }

    @Test
    void operationDetailDoesNotExposeDynamicRelationAsStaticTopology() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("from info_points ip"), eq(5L)))
            .thenReturn(List.of(Map.of(
                "id", 5L,
                "code", "IP-001",
                "name", "信息点001",
                "macAddress", "AA-BB",
                "ipAddress", "192.168.1.10"
            )));
        when(jdbcTemplate.queryForList(contains("from nms_port_relations"), eq(5L)))
            .thenReturn(List.of(Map.of(
                "relationId", 11L,
                "switchName", "核心交换机",
                "switchPort", "GE0/0/1",
                "patchPanelName", "一楼电子配线架",
                "patchPanelPort", "P01",
                "dtuName", "DTU-001",
                "relationStatus", "NORMAL"
            )));
        when(jdbcTemplate.queryForList(contains("from static_links sl"), eq(5L)))
            .thenReturn(List.of());

        Map<String, Object> detail = controller.operationDetail(5L);

        @SuppressWarnings("unchecked")
        Map<String, Object> topology = (Map<String, Object>) detail.get("topology");
        assertEquals("", topology.get("switchName"));
        assertEquals("", topology.get("switchPort"));
        assertEquals("", topology.get("patchPanelName"));
        assertEquals("", topology.get("patchPanelPort"));
        assertEquals("", topology.get("infoPointName"));
        assertEquals(false, topology.get("hasTopology"));
    }

    @Test
    void operationDetailMarksMissingSwitchForAbnormalTopology() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("from info_points ip"), eq(6L)))
            .thenReturn(List.of(Map.of(
                "id", 6L,
                "code", "IP-002",
                "name", "信息点002"
            )));
        when(jdbcTemplate.queryForList(contains("from nms_port_relations"), eq(6L)))
            .thenReturn(List.of(Map.of(
                "relationId", 12L,
                "patchPanelName", "一楼电子配线架",
                "patchPanelPort", "P02",
                "relationStatus", "ABNORMAL"
            )));
        when(jdbcTemplate.queryForList(contains("from static_links sl"), eq(6L)))
            .thenReturn(List.of());

        Map<String, Object> detail = controller.operationDetail(6L);

        @SuppressWarnings("unchecked")
        Map<String, Object> topology = (Map<String, Object>) detail.get("topology");
        assertEquals("", topology.get("switchName"));
        assertEquals(false, topology.get("hasSwitch"));
        assertEquals("", topology.get("patchPanelName"));
        assertEquals(false, topology.get("hasPatchPanel"));
        assertEquals(false, topology.get("hasInfoPoint"));
    }

    @Test
    void operationDetailUsesStaticLinkNodesWhenPortRelationMissing() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("from info_points ip"), eq(7L)))
            .thenReturn(List.of(Map.of(
                "id", 7L,
                "code", "IP-003",
                "name", "信息点003"
            )));
        when(jdbcTemplate.queryForList(contains("from nms_port_relations"), eq(7L)))
            .thenReturn(List.of());
        when(jdbcTemplate.queryForList(contains("from static_links sl"), eq(7L)))
            .thenReturn(List.of(
                Map.of(
                    "staticLinkId", 31L,
                    "staticLinkCode", "SL-003",
                    "staticLinkName", "静态链路 003",
                    "nodeType", "SWITCH_PORT",
                    "label", "GE0/0/3"
                ),
                Map.of(
                    "staticLinkId", 31L,
                    "staticLinkCode", "SL-003",
                    "staticLinkName", "静态链路 003",
                    "nodeType", "IDF_PATCH_PORT",
                    "label", "P03"
                ),
                Map.of(
                    "staticLinkId", 31L,
                    "staticLinkCode", "SL-003",
                    "staticLinkName", "静态链路 003",
                    "nodeType", "INFO_POINT",
                    "label", "信息点 IP-003"
                )
            ));

        Map<String, Object> detail = controller.operationDetail(7L);

        @SuppressWarnings("unchecked")
        Map<String, Object> topology = (Map<String, Object>) detail.get("topology");
        assertEquals("GE0/0/3", topology.get("switchName"));
        assertEquals("", topology.get("switchPort"));
        assertEquals("P03", topology.get("patchPanelName"));
        assertEquals("", topology.get("patchPanelPort"));
        assertEquals(true, topology.get("hasSwitch"));
        assertEquals(true, topology.get("hasPatchPanel"));
        assertEquals(true, topology.get("hasTopology"));
        assertEquals("信息点 IP-003", topology.get("infoPointName"));
    }

    @Test
    void operationDetailMarksGreenOnlyWhenCombinedVerificationPasses() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("from info_points ip"), eq(8L)))
            .thenReturn(List.of(Map.of("id", 8L, "code", "IP-008", "name", "主机008")));
        when(jdbcTemplate.queryForList(contains("from static_links sl"), eq(8L)))
            .thenReturn(List.of(
                Map.of("staticLinkId", 38L, "staticLinkCode", "SL-008", "staticLinkName", "静态链路008", "nodeType", "SWITCH_PORT", "label", "SW-001 GE48", "refId", 11L, "deviceId", "SW-001", "portName", "GE48"),
                Map.of("staticLinkId", 38L, "staticLinkCode", "SL-008", "staticLinkName", "静态链路008", "nodeType", "PATCH_PANEL_PORT", "label", "PP-001 P06", "refId", 22L, "deviceId", "PP-001", "portName", "P06"),
                Map.of("staticLinkId", 38L, "staticLinkCode", "SL-008", "staticLinkName", "静态链路008", "nodeType", "INFO_POINT", "label", "信息点 IP-008", "refId", 8L)
            ));
        when(jdbcTemplate.queryForList(contains("from planned_port_links link"), eq(11L), eq(22L), eq(11L), eq(22L)))
            .thenReturn(List.of(Map.of(
                "plannedLinkId", 91L,
                "state", "CORRECT",
                "reasonCode", "DUAL_SIGNAL_ACTIVE",
                "verificationLevel", "DUAL_SIGNAL"
            )));

        Map<String, Object> detail = controller.operationDetail(8L);
        @SuppressWarnings("unchecked")
        Map<String, Object> topology = (Map<String, Object>) detail.get("topology");

        assertEquals("MATCHED", topology.get("comparisonStatus"));
        assertEquals(true, topology.get("switchToPatchOk"));
        assertEquals(true, topology.get("patchToInfoPointOk"));
        assertEquals("SW-001", topology.get("switchName"));
        assertEquals("GE48", topology.get("switchPort"));
        assertEquals("PP-001", topology.get("patchPanelName"));
        assertEquals("P06", topology.get("patchPanelPort"));
    }
}
