package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.rack.DevicePortProvisioningService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class DeviceManagementServiceTest {

    @Test
    void cableManagerHasSeparateInventoryAndNoRuntimeOnlineStatus() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of(
            "id", 8L, "deviceId", "CABLE-01", "deviceType", "CABLE_MANAGER", "profileStatus", "READY", "portCount", 0)));
        Map<String, Object> overview = new DeviceManagementService(jdbc, mock(DevicePortProvisioningService.class))
            .overview(null, null, null, null, null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cables = (List<Map<String, Object>>) overview.get("cableManagers");
        assertThat(cables).hasSize(1);
        assertThat(cables.get(0)).containsEntry("runtimeStatus", null).containsEntry("locationLabel", "未上架");
        assertThat((List<?>) overview.get("switches")).isEmpty();
        assertThat(((Map<?, ?>) overview.get("summary")).get("cableManagers")).isEqualTo(1L);
    }

    @Test
    void overviewReturnsThePersistedSwitchSnmpCommunityForEditing() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of(
            "id", 7L,
            "deviceId", "SW-01",
            "deviceType", "SWITCH",
            "snmpCommunity", "public"
        )));
        DeviceManagementService service = new DeviceManagementService(jdbcTemplate, mock(DevicePortProvisioningService.class));

        Map<String, Object> overview = service.overview(null, null, null, null, null);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> assets = (List<Map<String, Object>>) overview.get("assets");
        assertThat(assets).hasSize(1);
        assertThat(assets.get(0)).containsEntry("snmpCommunity", "public");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains("d.snmp_community as \"snmpCommunity\"");
    }

    @Test
    void overviewAndOfflineFilterUseAddressedBindingForTheSameControllerAssetAndPanel() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        DeviceManagementService service = new DeviceManagementService(jdbcTemplate, mock(DevicePortProvisioningService.class));

        service.overview(null, null, null, null, "OFFLINE");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains(
            "where panel.active and (panel.address is not null or not exists (",
            "offline_panel.communication='OFFLINE'", "panel.communication='OFFLINE'",
            "addressed.dtu_id = panel.dtu_id and addressed.device_id = panel.device_id",
            "addressed.panel_id = panel.panel_id and addressed.address is not null",
            "left join overview_panels panel on panel.device_id = d.id",
            "from overview_panels offline_panel"
        );
    }
}
