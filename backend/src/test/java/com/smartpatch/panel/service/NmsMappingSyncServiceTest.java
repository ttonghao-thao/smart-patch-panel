package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.MqttStatusCommandTracker;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class NmsMappingSyncServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsCommandDispatchService dispatchService = org.mockito.Mockito.mock(NmsCommandDispatchService.class);
    private final MqttStatusCommandTracker tracker = org.mockito.Mockito.mock(MqttStatusCommandTracker.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final NmsMappingSyncService service = new NmsMappingSyncService(
        jdbcTemplate,
        new ObjectMapper(),
        dispatchService,
        tracker,
        auditService
    );

    @Test
    void currentModeUsesObservedUidAndDelegatesToStandardCommandPublisher() {
        when(jdbcTemplate.queryForMap(contains("from planned_port_links"), eq(11L), eq(7L))).thenReturn(Map.of(
            "dtu_id", 8L,
            "dtu_panel_id", "PANEL_01",
            "panel_port_id", 6,
            "mapping_actual_jumper_uid", "65C3CFB88E295301"
        ));
        when(jdbcTemplate.queryForObject(contains("from nms_patch_panel_ports"), eq(Integer.class), eq(8L), eq("PANEL_01"), eq(6)))
            .thenReturn(1);
        when(dispatchService.dispatchDtuCommand(eq(8L), eq("SYNC_PORT_MAPPING"), eq("PANEL_01"), any(ObjectNode.class), eq("admin")))
            .thenReturn(Map.of("commandId", 19L, "commandNo", "NMS-001"));

        Map<String, Object> result = service.syncPlannedLink(7L, 11L, "CURRENT", null, "admin");

        assertThat(result).containsEntry("commandId", 19L).containsEntry("expectedJumperUid", "65C3CFB88E295301");
        verify(dispatchService).dispatchDtuCommand(eq(8L), eq("SYNC_PORT_MAPPING"), eq("PANEL_01"), any(ObjectNode.class), eq("admin"));
    }

    @Test
    void currentModeRejectsMissingRfidInsteadOfCreatingAFalseExpectedMapping() {
        when(jdbcTemplate.queryForMap(contains("from planned_port_links"), eq(11L), eq(7L))).thenReturn(Map.of(
            "dtu_id", 8L,
            "dtu_panel_id", "PANEL_01",
            "panel_port_id", 6,
            "mapping_actual_jumper_uid", ""
        ));

        assertThatThrownBy(() -> service.syncPlannedLink(7L, 11L, "CURRENT", null, "admin"))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        verify(dispatchService, never()).dispatchDtuCommand(any(), any(), any(), any(), any());
    }

    @Test
    void allModeUsesSavedExpectedValuesForEveryRealDtuPort() {
        when(jdbcTemplate.queryForObject(contains("from planned_port_links"), eq(Integer.class), eq(7L), eq(8L))).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("from nms_patch_panel_ports"), eq(8L))).thenReturn(List.of(
            Map.of("panel_id", "PANEL_01", "port_no", 6, "expected_jumper_uid", "65C3CFB88E295301"),
            Map.of("panel_id", "PANEL_01", "port_no", 7, "expected_jumper_uid", "")
        ));
        when(dispatchService.dispatchDtuCommand(eq(8L), eq("SYNC_ALL_MAPPING"), eq("all"), any(ObjectNode.class), eq("admin")))
            .thenReturn(Map.of("commandId", 21L));

        Map<String, Object> result = service.syncAllForRackDtu(7L, 8L, "admin");

        assertThat(result).containsEntry("mappingCount", 2).containsEntry("commandId", 21L);
        verify(dispatchService).dispatchDtuCommand(eq(8L), eq("SYNC_ALL_MAPPING"), eq("all"), any(ObjectNode.class), eq("admin"));
    }

    @Test
    void previewShowsFullDtuScopeBeforePublishing() {
        when(jdbcTemplate.queryForObject(contains("from planned_port_links"), eq(Integer.class), eq(7L), eq(8L))).thenReturn(1);
        when(jdbcTemplate.queryForList(contains("from nms_patch_panel_ports"), eq(8L))).thenReturn(List.of(
            Map.of("panel_id", "PANEL_01", "port_no", 6, "expected_jumper_uid", "65C3CFB88E295301", "rack_id", 7L),
            Map.of("panel_id", "PANEL_01", "port_no", 7, "expected_jumper_uid", "", "rack_id", 7L),
            Map.of("panel_id", "PANEL_02", "port_no", 1, "expected_jumper_uid", "1122334455667788", "rack_id", 9L)
        ));
        when(jdbcTemplate.queryForMap(contains("from dtu_controllers"), eq(8L))).thenReturn(Map.of(
            "code", "DTU_01",
            "online_status", "ONLINE"
        ));

        Map<String, Object> preview = service.previewAllForRackDtu(7L, 8L);

        assertThat(preview)
            .containsEntry("dtuCode", "DTU_01")
            .containsEntry("onlineStatus", "ONLINE")
            .containsEntry("panelCount", 2)
            .containsEntry("mappingCount", 3)
            .containsEntry("expectedMappingCount", 2)
            .containsEntry("clearMappingCount", 1)
            .containsEntry("outsideCurrentRackPortCount", 1)
            .containsEntry("hasOutsideCurrentRackPorts", true);
        assertThat((List<?>) preview.get("panels")).hasSize(2);
        verify(dispatchService, never()).dispatchDtuCommand(any(), any(), any(), any(), any());
    }
}
