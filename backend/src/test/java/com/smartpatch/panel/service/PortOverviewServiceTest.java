package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class PortOverviewServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NmsCommandDispatchService commandDispatchService = org.mockito.Mockito.mock(NmsCommandDispatchService.class);
    private final ControlInterfaceTestService controlInterfaceTestService = org.mockito.Mockito.mock(ControlInterfaceTestService.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final PortOverviewService service = new PortOverviewService(
        jdbcTemplate, objectMapper, commandDispatchService, controlInterfaceTestService, auditService
    );

    @Test
    void rackOptionsUsePostgresqlCompatibleGroupingForDisplayOrder() {
        service.options();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(6)).queryForList(sql.capture());
        assertThat(sql.getAllValues()).allMatch(query -> query.contains("<> 'DTU'"));
        String rackOptionsSql = sql.getAllValues().stream()
            .filter(value -> value.contains("from racks rack") && value.contains("rack.display_order"))
            .findFirst()
            .orElseThrow();
        assertThat(rackOptionsSql)
            .contains("group by rack.id, rack.room_id, rack.code, rack.name, rack.display_order")
            .contains("order by rack.room_id, rack.display_order, rack.id")
            .doesNotContain("select distinct rack.id");
    }

    @Test
    void aggregateUsesPlannedLinkVerificationWithoutInventingActualPeers() {
        assertThat(PortOverviewService.aggregateState(null, null, "SWITCH", "DOWN", false)).isEqualTo("IDLE");
        assertThat(PortOverviewService.aggregateState(2L, "CORRECT", "SWITCH", "UP", false)).isEqualTo("CORRECT");
        assertThat(PortOverviewService.aggregateState(2L, null, "SWITCH", "UNKNOWN", false)).isEqualTo("PENDING");
        assertThat(PortOverviewService.aggregateState(2L, "UNKNOWN", "SWITCH", "DOWN", false)).isEqualTo("UNKNOWN");
        assertThat(PortOverviewService.aggregateState(null, null, "ELECTRONIC_PATCH_PANEL", "CONNECTED", false)).isEqualTo("ERROR");
        assertThat(PortOverviewService.aggregateState(null, null, "SWITCH", "UP", false)).isEqualTo("UNKNOWN");
    }

    @Test
    void navigationOmitsHeavyPortArraysAndDeviceSnapshotFiltersByConcreteDevice() {
        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("id", 101L);
        row.put("businessPortId", 1);
        row.put("portName", "P1");
        row.put("deviceDbId", 9L);
        row.put("deviceId", "PANEL_01");
        row.put("deviceType", "ELECTRONIC_PATCH_PANEL");
        row.put("panelOnline", true);
        row.put("dtuOnlineStatus", "ONLINE");
        row.put("mqttStatus", "DISCONNECTED");
        row.put("rowNo", 1);
        row.put("colNo", 1);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(java.util.List.of(row));

        Map<String, Object> navigation = service.navigation(new PortOverviewService.OverviewFilter());
        Map<String, Object> snapshot = service.device(9L);

        @SuppressWarnings("unchecked")
        Map<String, Object> navigationDevice = ((java.util.List<Map<String, Object>>) navigation.get("devices")).get(0);
        assertThat(navigationDevice).containsEntry("deviceDbId", 9L).doesNotContainKey("ports");
        @SuppressWarnings("unchecked")
        Map<String, Object> device = (Map<String, Object>) snapshot.get("device");
        assertThat((java.util.List<?>) device.get("ports")).hasSize(1);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(2)).queryForList(sql.capture(), args.capture());
        assertThat(sql.getAllValues().get(1)).contains("and device.id = ?");
        assertThat(args.getAllValues().get(1)).containsExactly(9L);
    }

    @Test
    void switchNavigationAddsBatchedPlannedDtuRelationsWithoutClaimingOwnership() {
        Map<String, Object> switchPort = new java.util.LinkedHashMap<>();
        switchPort.put("id", 201L);
        switchPort.put("businessPortId", 1);
        switchPort.put("portName", "GE1");
        switchPort.put("deviceDbId", 21L);
        switchPort.put("deviceId", "SW-01");
        switchPort.put("deviceType", "SWITCH");
        switchPort.put("snmpOnlineStatus", "ONLINE");
        switchPort.put("operStatus", "DOWN");
        switchPort.put("rowNo", 1);
        switchPort.put("colNo", 1);
        Map<String, Object> relation = new java.util.LinkedHashMap<>();
        relation.put("switchDeviceId", 21L);
        relation.put("dtuControllerId", 8L);
        relation.put("dtuCode", "dtu_000");
        relation.put("customerId", "customer001");
        relation.put("panelDeviceCount", 2L);
        relation.put("activeLinkCount", 4L);
        relation.put("correctCount", 2L);
        relation.put("errorCount", 1L);
        relation.put("unknownCount", 0L);
        relation.put("pendingCount", 1L);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
            .thenReturn(java.util.List.of(switchPort), java.util.List.of(relation));

        Map<String, Object> navigation = service.navigation(new PortOverviewService.OverviewFilter());

        @SuppressWarnings("unchecked")
        Map<String, Object> navigationDevice = ((java.util.List<Map<String, Object>>) navigation.get("devices")).get(0);
        @SuppressWarnings("unchecked")
        Map<String, Object> dtuRelation = ((java.util.List<Map<String, Object>>) navigationDevice.get("plannedDtuRelations")).get(0);
        assertThat(dtuRelation)
            .containsEntry("dtuCode", "dtu_000")
            .containsEntry("customerId", "customer001")
            .containsEntry("activeLinkCount", 4L);
        assertThat(dtuRelation).doesNotContainKey("ownerDtuId");
        assertThat(dtuRelation.get("verificationSummary")).isEqualTo(Map.of(
            "correct", 2L,
            "error", 1L,
            "unknown", 0L,
            "pending", 1L
        ));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(2)).queryForList(sql.capture(), args.capture());
        assertThat(sql.getAllValues().get(1))
            .contains("link.status = 'ACTIVE'")
            .contains("join panel_asset_ownership panel")
            .contains("controller.archived = false")
            .doesNotContain("actual_port_links");
        assertThat(args.getAllValues().get(1)).containsExactly(21L);
    }

    @Test
    void ledUsesConcreteOnlinePanelAndAuthenticatedOperator() {
        when(jdbcTemplate.queryForMap(anyString(), eq(19L))).thenReturn(Map.of(
            "portId", 19L,
            "businessPortId", 6,
            "deviceId", "PANEL_01",
            "dtuId", 8L,
            "panelId", "PANEL_01",
            "panelOnline", true,
            "dtuOnlineStatus", "ONLINE"
        ));
        when(commandDispatchService.dispatchDtuCommand(eq(8L), eq("SET_PORT_LED"), eq("PANEL_01"), any(), eq("admin")))
            .thenReturn(Map.of("commandId", 31L, "commandNo", "NMS-31"));
        Principal principal = () -> "admin";

        Map<String, Object> result = service.setLed(19L, "blink_green", principal);

        ArgumentCaptor<ObjectNode> params = ArgumentCaptor.forClass(ObjectNode.class);
        verify(commandDispatchService).dispatchDtuCommand(
            eq(8L), eq("SET_PORT_LED"), eq("PANEL_01"), params.capture(), eq("admin")
        );
        assertThat(params.getValue().get("port_id").asInt()).isEqualTo(6);
        assertThat(params.getValue().get("led_mode").asText()).isEqualTo("BLINK_GREEN");
        assertThat(result.get("commandId")).isEqualTo(31L);
    }

    @Test
    void ledRejectsOfflinePanelBeforePublishing() {
        when(jdbcTemplate.queryForMap(anyString(), eq(20L))).thenReturn(Map.of(
            "portId", 20L,
            "businessPortId", 7,
            "deviceId", "PANEL_02",
            "dtuId", 8L,
            "panelId", "PANEL_02",
            "panelOnline", false,
            "dtuOnlineStatus", "ONLINE"
        ));

        assertThatThrownBy(() -> service.setLed(20L, "BLINK_BLUE", () -> "admin"))
            .isInstanceOf(ResponseStatusException.class)
            .extracting(error -> ((ResponseStatusException) error).getStatusCode())
            .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void ledRejectsModeOutsideProtocolDefinition() {
        assertThatThrownBy(() -> service.setLed(20L, "STEADY_RED", () -> "admin"))
            .isInstanceOf(ResponseStatusException.class)
            .extracting(error -> ((ResponseStatusException) error).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
