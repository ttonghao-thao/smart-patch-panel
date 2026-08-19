package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsSwitchPortBindingServiceTest {

    @Test
    void recognizesOnlyEthernetPhysicalInterfaces() {
        assertThat(NmsSwitchPortBindingService.isPhysicalInterface(6, "GE0/0/8", "GigabitEthernet0/0/8")).isTrue();
        assertThat(NmsSwitchPortBindingService.isPhysicalInterface(6, "XGigabitEthernet0/0/25", null)).isTrue();
        assertThat(NmsSwitchPortBindingService.isPhysicalInterface(6, "Ten-GigabitEthernet1/0/48", null)).isTrue();
        assertThat(NmsSwitchPortBindingService.isPhysicalInterface(6, "Vlanif10", "VLAN interface")).isFalse();
        assertThat(NmsSwitchPortBindingService.isPhysicalInterface(6, "Port-Channel1", "aggregate")).isFalse();
        assertThat(NmsSwitchPortBindingService.isPhysicalInterface(24, "Loopback0", "loopback")).isFalse();
    }

    @Test
    void bindsAUniquePhysicalPortNumberWithoutUsingIfIndex() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        NmsSwitchPortBindingService service = new NmsSwitchPortBindingService(jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("from nms_switch_ports"), eq(7L))).thenReturn(List.of(Map.of(
            "id", 81L, "if_index", 1008, "if_name", "GE0/0/8", "if_descr", "GigabitEthernet0/0/8",
            "if_type", 6, "physical_interface", true
        )));
        when(jdbcTemplate.queryForList(contains("join ports port"), eq(7L))).thenReturn(List.of(Map.of(
            "id", 108L, "port_id", 8, "port_name", "GE8", "port_type", "RJ45"
        )));
        when(jdbcTemplate.update(
            contains("where id = ? and switch_id = ?"),
            eq(108L), eq("PHYSICAL_PORT_NUMBER_UNIQUE"), eq("COPPER"), eq("RJ45"), eq(81L), eq(7L)
        )).thenReturn(1);

        assertThat(service.rebuildBindings(7L)).isEqualTo(1);

        verify(jdbcTemplate).update(
            contains("where id = ? and switch_id = ?"),
            eq(108L), eq("PHYSICAL_PORT_NUMBER_UNIQUE"), eq("COPPER"), eq("RJ45"), eq(81L), eq(7L)
        );
    }

    @Test
    void leavesDuplicateStackPortNumbersUnbound() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        NmsSwitchPortBindingService service = new NmsSwitchPortBindingService(jdbcTemplate);
        when(jdbcTemplate.queryForList(contains("from nms_switch_ports"), eq(7L))).thenReturn(List.of(
            Map.of("id", 81L, "if_name", "GE1/0/1", "if_descr", "GE1/0/1", "physical_interface", true),
            Map.of("id", 82L, "if_name", "GE2/0/1", "if_descr", "GE2/0/1", "physical_interface", true)
        ));
        when(jdbcTemplate.queryForList(contains("join ports port"), eq(7L))).thenReturn(List.of(Map.of(
            "id", 101L, "port_id", 1, "port_name", "GE1", "port_type", "RJ45"
        )));

        assertThat(service.rebuildBindings(7L)).isZero();

        verify(jdbcTemplate, never()).update(
            contains("where id = ? and switch_id = ?"),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()
        );
    }
}
