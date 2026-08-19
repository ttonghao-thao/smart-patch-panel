package com.smartpatch.panel.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.nms.NmsServiceHealthService;
import com.smartpatch.panel.rack.PlannedLinkVerificationService;
import com.smartpatch.panel.service.snmp.NmsSnmpSnapshot;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import com.smartpatch.panel.service.snmp.SnmpMacEntry;
import com.smartpatch.panel.service.snmp.SnmpPortSnapshot;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsSnmpPollingServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsSnmpSwitchCollector collector = org.mockito.Mockito.mock(NmsSnmpSwitchCollector.class);
    private final NmsCorrelationService correlationService = org.mockito.Mockito.mock(NmsCorrelationService.class);
    private final NmsServiceHealthService healthService = org.mockito.Mockito.mock(NmsServiceHealthService.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final PlannedLinkVerificationService verificationService = org.mockito.Mockito.mock(PlannedLinkVerificationService.class);
    private final NmsSwitchPortBindingService portBindingService = org.mockito.Mockito.mock(NmsSwitchPortBindingService.class);
    private final NmsSnmpPollingService service = new NmsSnmpPollingService(
        jdbcTemplate, collector, correlationService, healthService, auditService, verificationService, portBindingService
    );

    @Test
    void pollsSwitchAndUpsertsPortsAndMacSnapshots() {
        when(jdbcTemplate.queryForMap("select * from nms_switches where id = ?", 3L)).thenReturn(Map.of(
            "id", 3L,
            "switch_code", "SW-001",
            "mgmt_ip", "192.168.1.2",
            "snmp_version", "v2c",
            "snmp_community", "public",
            "customer_id", 1L
        ));
        when(collector.collect(any())).thenReturn(new NmsSnmpSnapshot(
            "core-sw",
            "Ruijie switch",
            "1.3.6.1.4.1.demo",
            List.of(new SnmpPortSnapshot(8, "GE0/0/8", "GigabitEthernet0/0/8", 6, "UP", "UP", 1000L)),
            List.of(new SnmpMacEntry(8, "AA:BB:CC:DD:EE:FF", 10))
        ));

        service.pollSwitch(3L);

        verify(jdbcTemplate).update(startsWith("update nms_switches"), eq("core-sw"), eq("Ruijie switch"), eq("1.3.6.1.4.1.demo"), eq("ONLINE"), eq(3L));
        verify(jdbcTemplate).update(startsWith("insert into nms_switch_ports"), eq(1L), eq(3L), eq(8), eq("GE0/0/8"), eq("GigabitEthernet0/0/8"), eq("UP"), eq("UP"), eq(1000L), eq("ACTIVE"), eq(6), eq(true));
        verify(portBindingService).rebuildBindings(3L);
        verify(jdbcTemplate).update(startsWith("insert into nms_mac_snapshots"), eq(1L), eq(3L), eq(3L), eq(8), eq("AA:BB:CC:DD:EE:FF"), eq(10), eq(null));
        verify(correlationService).evaluateAll();
        verify(verificationService).verifyForNmsSwitch(3L, "SNMP_POLL");
    }

    @Test
    void macScanPersistsTraceableResultsWithoutTriggeringLinkVerdicts() {
        when(jdbcTemplate.queryForMap("select * from nms_switches where id = ?", 3L)).thenReturn(Map.of(
            "id", 3L,
            "switch_name", "core-sw",
            "mgmt_ip", "192.168.1.2",
            "snmp_version", "v2c",
            "snmp_community", "private"
        ));
        when(collector.collect(any())).thenReturn(new NmsSnmpSnapshot(
            "core-sw",
            "switch",
            "1.3.6.1.4.1.demo",
            List.of(new SnmpPortSnapshot(8, "GE0/0/8", "GE0/0/8", 6, "UP", "UP", 1000L)),
            List.of(new SnmpMacEntry(8, "AA:BB:CC:DD:EE:FF", 10))
        ));

        service.pollSwitchForMacScan(3L, 99L);

        verify(jdbcTemplate).update(startsWith("insert into scan_results"),
            eq(99L), eq(3L), eq(3L), eq(8), eq(8), eq("192.168.1.2"), eq("AA:BB:CC:DD:EE:FF"),
            eq("core-sw"), eq(3L), eq(8), eq("10"), eq("v2c"));
        verify(correlationService, never()).evaluateAll();
        verify(verificationService, never()).verifyForNmsSwitch(eq(3L), eq("SNMP_POLL"));
    }
}
