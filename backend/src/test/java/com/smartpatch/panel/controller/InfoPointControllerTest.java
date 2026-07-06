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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class InfoPointControllerTest {

    @Test
    void createRequiresCodeAndMacAddress() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createPoint(Map.of(
            "code", "IP-001",
            "name", "信息点001"
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(mapper, never()).insert(any(InfoPoint.class));
    }

    @Test
    void createRejectsDuplicateCodeOrMac() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(mapper.selectCount(any(QueryWrapper.class))).thenReturn(0L);
        when(jdbcTemplate.queryForObject(contains("from info_point_profiles"), eq(Long.class), eq("aa:bb"))).thenReturn(1L);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.createPoint(Map.of(
            "code", "IP-001",
            "name", "信息点001",
            "macAddress", "aa:bb"
        )));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(mapper, never()).insert(any(InfoPoint.class));
    }

    @Test
    void updatePreservesCodeAndMacAddress() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        InfoPoint existing = new InfoPoint();
        existing.setId(9L);
        existing.setCode("IP-001");
        existing.setName("旧名称");
        when(mapper.selectById(9L)).thenReturn(existing);
        when(mapper.updateById(any(InfoPoint.class))).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("from info_points ip"), eq(9L)))
            .thenReturn(List.of(Map.of("id", 9L, "code", "IP-001", "macAddress", "AA-BB")));

        controller.updatePoint(9L, Map.of(
            "code", "IP-999",
            "name", "新名称",
            "macAddress", "CC-DD",
            "department", "研发部"
        ));

        verify(mapper).updateById(org.mockito.ArgumentMatchers.<InfoPoint>argThat(point ->
            Long.valueOf(9L).equals(point.getId())
                && "IP-001".equals(point.getCode())
                && "新名称".equals(point.getName())
        ));
        verify(jdbcTemplate).update(contains("insert into info_point_profiles"), eq(9L), any(), any(), eq("研发部"), any(), eq("AA-BB"), any());
    }

    @Test
    void roomInfoPointSummaryReturnsCountAndNames() {
        InfoPointMapper mapper = mock(InfoPointMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        InfoPointController controller = new InfoPointController(mapper, jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("where ip.floor_id = ?"), eq(1L), eq(2L)))
            .thenReturn(List.of(
                Map.of("id", 7L, "name", "信息点001"),
                Map.of("id", 8L, "name", "信息点002")
            ));

        Map<String, Object> summary = controller.roomSummary(1L, 2L);

        assertEquals(2, summary.get("count"));
        assertEquals(List.of("信息点001", "信息点002"), summary.get("names"));
    }

    @Test
    void operationDetailIncludesInfoPointTopologyLabels() {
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
        assertEquals("核心交换机", topology.get("switchName"));
        assertEquals("GE0/0/1", topology.get("switchPort"));
        assertEquals("一楼电子配线架", topology.get("patchPanelName"));
        assertEquals("P01", topology.get("patchPanelPort"));
        assertEquals("信息点001", topology.get("infoPointName"));
        assertEquals(false, topology.containsKey("dtuName"));
        assertEquals(false, topology.containsKey("hasDtu"));
        assertEquals(false, topology.containsKey("patchToDtuOk"));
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
        assertEquals("一楼电子配线架", topology.get("patchPanelName"));
        assertEquals(true, topology.get("hasPatchPanel"));
        assertEquals(true, topology.get("hasInfoPoint"));
    }

    @Test
    void operationDetailDoesNotInventTopologyFromStaticLinkNodesWhenPortRelationMissing() {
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
                )
            ));

        Map<String, Object> detail = controller.operationDetail(7L);

        @SuppressWarnings("unchecked")
        Map<String, Object> topology = (Map<String, Object>) detail.get("topology");
        assertEquals("", topology.get("switchName"));
        assertEquals("", topology.get("switchPort"));
        assertEquals("", topology.get("patchPanelName"));
        assertEquals("", topology.get("patchPanelPort"));
        assertEquals(false, topology.get("hasSwitch"));
        assertEquals(false, topology.get("hasPatchPanel"));
        assertEquals(false, topology.get("hasTopology"));
        assertEquals("信息点003", topology.get("infoPointName"));
    }
}
