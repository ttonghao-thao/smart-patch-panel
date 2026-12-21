package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import com.smartpatch.panel.service.snmp.NmsSnmpSnapshot;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector.CollectionException;
import com.smartpatch.panel.service.snmp.SnmpMacEntry;
import com.smartpatch.panel.service.snmp.SnmpPortSnapshot;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class NmsSnmpPollingServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsSnmpSwitchCollector collector = org.mockito.Mockito.mock(NmsSnmpSwitchCollector.class);
    private final NmsServiceHealthService healthService = org.mockito.Mockito.mock(NmsServiceHealthService.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final NmsSwitchPortBindingService portBindingService = org.mockito.Mockito.mock(NmsSwitchPortBindingService.class);
    private final NmsSnmpPollingService service = new NmsSnmpPollingService(
        jdbcTemplate, collector, healthService, auditService, portBindingService, org.mockito.Mockito.mock(com.smartpatch.panel.rack.RackEventPublisher.class)
    );

    @org.junit.jupiter.api.BeforeEach
    void allowDeviceLock() {
        when(jdbcTemplate.queryForObject(startsWith("select pg_try_advisory_xact_lock"), eq(Boolean.class), eq(3L)))
            .thenReturn(true);
    }

    @Test
    void pollsSwitchAndUpsertsPortsAndMacSnapshots() {
        when(jdbcTemplate.update(startsWith("update nms_switches"), eq("core-sw"), eq("Ruijie switch"),
            eq("1.3.6.1.4.1.demo"), eq("ONLINE"), eq(3L), eq("192.168.1.2"), eq("v2c"), eq("public"))).thenReturn(1);
        when(jdbcTemplate.queryForList(startsWith("select sw.id"), eq(3L))).thenReturn(List.of(Map.of(
            "id", 3L,
            "switch_code", "SW-001",
            "mgmt_ip", "192.168.1.2",
            "snmp_version", "v2c",
            "snmp_community", "public",
            "customer_id", 1L
        )));
        when(collector.collect(any())).thenReturn(new NmsSnmpSnapshot(
            "core-sw",
            "Ruijie switch",
            "1.3.6.1.4.1.demo",
            List.of(new SnmpPortSnapshot(8, "GE0/0/8", "GigabitEthernet0/0/8", 6, "UP", "UP", 1000L)),
            List.of(new SnmpMacEntry(8, "AA:BB:CC:DD:EE:FF", 10))
        ));

        service.pollSwitch(3L);

        verify(jdbcTemplate).update(startsWith("insert into nms_switch_ports"), eq(1L), eq(3L), eq(8), eq("GE0/0/8"), eq("GigabitEthernet0/0/8"), eq("UP"), eq("UP"), eq(1000L), eq("ACTIVE"), eq(6), eq(true));
        verify(portBindingService).rebuildBindings(3L);
        verify(jdbcTemplate).update(startsWith("insert into nms_mac_snapshots"), eq(1L), eq(3L), eq("AA:BB:CC:DD:EE:FF"), eq(10), eq(null), eq(""), eq(null), eq(null), eq(null), eq(null), eq(null), eq(3L), eq(8));
    }

    @Test
    void macScanPersistsTraceableResultsWithoutTriggeringLinkVerdicts() {
        when(jdbcTemplate.update(startsWith("update nms_switches"), eq("core-sw"), eq("switch"),
            eq("1.3.6.1.4.1.demo"), eq("ONLINE"), eq(3L), eq("192.168.1.2"), eq("v2c"), eq("private"))).thenReturn(1);
        when(jdbcTemplate.queryForList(startsWith("select sw.id"), eq(3L))).thenReturn(List.of(Map.of(
            "id", 3L,
            "switch_name", "core-sw",
            "mgmt_ip", "192.168.1.2",
            "snmp_version", "v2c",
            "snmp_community", "private"
        )));
        when(collector.collect(any())).thenReturn(new NmsSnmpSnapshot(
            "core-sw",
            "switch",
            "1.3.6.1.4.1.demo",
            List.of(new SnmpPortSnapshot(8, "GE0/0/8", "GE0/0/8", 6, "UP", "UP", 1000L)),
            List.of(new SnmpMacEntry(8, "AA:BB:CC:DD:EE:FF", 10))
        ));

        service.pollSwitchForMacScan(3L, 99L);

        verify(jdbcTemplate).update(startsWith("insert into scan_results"),
            eq(99L), eq(3L), eq(8), eq("192.168.1.2"), eq("AA:BB:CC:DD:EE:FF"),
            eq("core-sw"), eq("10"), eq("v2c"), eq(3L), eq(8));
    }

    @Test
    void refusesManualPollAfterCredentialsAreCleared() {
        when(jdbcTemplate.queryForList(startsWith("select sw.id"), eq(3L))).thenReturn(List.of(Map.of(
            "id", 3L, "mgmt_ip", "192.168.1.2", "snmp_version", "v2c"
        )));

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> service.pollSwitch(3L));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(collector, portBindingService);
    }

    @Test
    void reportsTheCollectorDiagnosticAndKeepsExistingPortObservations() {
        String reason = "SNMP 读取 sysName 未收到响应";
        when(jdbcTemplate.queryForList(startsWith("select sw.id"), eq(3L))).thenReturn(List.of(Map.of(
            "id", 3L, "mgmt_ip", "192.168.1.2", "snmp_version", "v2c", "snmp_community", "fixture-community"
        )));
        when(collector.collect(any())).thenThrow(new CollectionException(reason));

        var error = assertThrows(NmsSnmpPollingService.CollectionFailure.class, () -> service.pollSwitch(3L));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertEquals(reason, error.getReason());
        verify(jdbcTemplate).update(startsWith("update nms_switches set online_status = case"),
            eq(true),eq(3),eq(false),eq(true),eq(false),eq("FAILED"),eq(reason),
            eq(3L), eq("192.168.1.2"), eq("v2c"), eq("fixture-community"));
        verifyNoInteractions(portBindingService);
    }

    @Test
    void doesNotExposeRawCollectorExceptions() {
        when(jdbcTemplate.queryForList(startsWith("select sw.id"), eq(3L))).thenReturn(List.of(Map.of(
            "id", 3L, "mgmt_ip", "192.168.1.2", "snmp_version", "v2c", "snmp_community", "fixture-community"
        )));
        when(collector.collect(any())).thenThrow(new IllegalStateException("raw target data with fixture-community"));

        var error = assertThrows(NmsSnmpPollingService.CollectionFailure.class, () -> service.pollSwitch(3L));

        assertEquals("交换机未返回可用的 SNMP 采集结果，请检查连通性与 SNMP 配置", error.getReason());
    }
}
