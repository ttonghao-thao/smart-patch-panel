package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class SnmpMacScanServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final SnmpMacScanService service = new SnmpMacScanService(jdbcTemplate);

    @Test
    void createsJobOnlyForConfiguredSwitchesInsideInclusiveIpv4Range() {
        when(jdbcTemplate.queryForList(startsWith("select id, device_id"))).thenReturn(List.of(
            Map.of("id", 1L, "device_id", "SW-1", "ip_address", "192.168.10.10", "snmp_version", "v2c"),
            Map.of("id", 2L, "device_id", "SW-2", "ip_address", "192.168.10.20", "snmp_version", "v1"),
            Map.of("id", 3L, "device_id", "SW-3", "ip_address", "192.168.10.21", "snmp_version", "v2c"),
            Map.of("id", 4L, "device_id", "SW-4", "ip_address", "not-an-ip", "snmp_version", "v2c")
        ));
        when(jdbcTemplate.queryForObject(startsWith("insert into scan_jobs"), eq(Long.class),
            eq("192.168.10.10 - 192.168.10.20"), eq("192.168.10.10"), eq("192.168.10.20"), eq("operator"), eq(2), eq("RANGE"), org.mockito.ArgumentMatchers.isNull()))
            .thenReturn(41L);

        SnmpMacScanService.ScanLaunch launch = service.createJob("192.168.10.10", "192.168.10.20", "operator");

        assertThat(launch.jobId()).isEqualTo(41L);
        assertThat(launch.deviceIds()).containsExactly(1L, 2L);
    }

    @Test
    void rejectsRangeWithoutConfiguredSwitchAndDoesNotCreateEmptyJob() {
        when(jdbcTemplate.queryForList(startsWith("select id, device_id"))).thenReturn(List.of());

        assertThatThrownBy(() -> service.createJob("10.0.0.1", "10.0.0.254", "operator"))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("没有已完成 SNMP 配置的交换机");
        verify(jdbcTemplate, never()).queryForObject(startsWith("insert into scan_jobs"), eq(Long.class),
            org.mockito.ArgumentMatchers.<Object[]>any());
    }

    @Test
    void rejectsInvalidOrReversedIpv4RangeBeforeDatabaseLookup() {
        assertThatThrownBy(() -> service.createJob("192.168.1.300", "192.168.1.10", "operator"))
            .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.createJob("192.168.1.20", "192.168.1.10", "operator"))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("起始 IP 不能大于结束 IP");
        verify(jdbcTemplate, never()).queryForList(anyString());
    }
}
