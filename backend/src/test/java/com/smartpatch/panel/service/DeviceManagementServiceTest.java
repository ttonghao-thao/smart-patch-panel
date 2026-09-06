package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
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
        org.mockito.Mockito.verify(jdbcTemplate).queryForList(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains("d.snmp_community as \"snmpCommunity\"");
    }
}
