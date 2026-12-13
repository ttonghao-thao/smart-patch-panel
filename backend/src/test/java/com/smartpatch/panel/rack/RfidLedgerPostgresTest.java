package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.mqtt.CommandMqttService;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttCommandTimeoutService;
import com.smartpatch.panel.mqtt.MqttGateway;
import com.smartpatch.panel.mqtt.MqttRuntimeConfig;
import com.smartpatch.panel.mqtt.MqttStatusCommandTracker;
import com.smartpatch.panel.service.DtuPresenceService;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import com.smartpatch.panel.service.NmsSnmpPollingService;
import com.smartpatch.panel.service.NmsSwitchPortBindingService;
import com.smartpatch.panel.service.snmp.NmsSnmpSnapshot;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import com.smartpatch.panel.service.snmp.SnmpPortSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "RFID_TEST_POSTGRES_URL", matches = ".+")
class RfidLedgerPostgresTest {

    @Test
    void upgradesActivePlansAndSeparatesPanelQueriesMappingDeliveryAndSwitchChanges() throws Exception {
        var source = new DriverManagerDataSource(System.getenv("RFID_TEST_POSTGRES_URL"),
            System.getenv("RFID_TEST_POSTGRES_USER"), System.getenv("RFID_TEST_POSTGRES_PASSWORD"));
        String schema = "rfid_test_" + UUID.randomUUID().toString().replace("-", "");
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("create schema " + schema);
        try {
            source.setSchema(schema);
            try (var migrations = Files.list(Path.of("src/main/resources/db/final-schema"))) {
                for (var file : migrations.sorted(java.util.Comparator.comparingInt(path -> Integer.parseInt(path.getFileName().toString().split("__")[0].substring(1)))).toList()) {
                    if (file.getFileName().toString().startsWith("V4__")) {
                        jdbc.execute(Files.readString(Path.of("src/test/resources/rack/rfid-ledger.sql")));
                    }
                    jdbc.execute(Files.readString(file));
                }
            }
            var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
            var events = mock(RackEventPublisher.class);
            var verify = new PlannedLinkVerificationService(jdbc, events, mock(ApplicationEventPublisher.class));
            var reads = new PortTopologyService(jdbc, events, null, verify);
            var tracker = new MqttStatusCommandTracker(jdbc);
            var config = mock(MqttClientConfigService.class);
            when(config.current()).thenReturn(new MqttRuntimeConfig(true, "", "", null, null, "线架系统",
                "QA", 1, List.of("QA"), 1, 60, true, false));
            when(config.isCustomerAllowed("QA")).thenReturn(true);
            var mapper = new ObjectMapper();
            var gateway = mock(MqttGateway.class);
            var dispatch = new NmsCommandDispatchService(jdbc, mapper,
                new CommandMqttService(jdbc, gateway, mapper, config), config, tracker, verify);
            var worker = new PlannedLinkVerificationWorker(jdbc, dispatch, verify);

            assertEquals(List.of(1L), verify.linksNeedingRefresh());
            tx.executeWithoutResult(status -> worker.refreshOutstanding());
            var link = reads.plannedLinks(1L).get(0);
            assertEquals("PANEL_UID_MATCH", link.get("verification_reason_code"));
            assertEquals("FAILED", link.get("mapping_sync_status"));
            assertEquals("UNBOUND", link.get("switch_diagnostic_status"));

            var collector = mock(NmsSnmpSwitchCollector.class);
            when(collector.collect(any())).thenReturn(snapshot("UP"), snapshot("DOWN"), snapshot("DOWN"));
            var polls = new NmsSnmpPollingService(jdbc, collector, null, null, new NmsSwitchPortBindingService(jdbc), events);
            for (int i = 0; i < 3; i++) tx.executeWithoutResult(status -> polls.pollSwitch(1L));
            var diagnostic = reads.plannedLinks(1L).get(0);
            assertEquals("UP", diagnostic.get("previous_oper_status"));
            assertEquals("DOWN", diagnostic.get("switch_oper_status"));
            assertEquals(link.get("verified_at"), diagnostic.get("verified_at"));

            tx.executeWithoutResult(status -> worker.requestForRack(1L, 1L, "qa"));
            verify(gateway).publish(eq("线架系统/QA/dtu/qa/control"), contains("READ_PANEL_STATUS"), eq(1), eq(false));
            tx.executeWithoutResult(status -> verify.verify(1L, "JUMPER_STATUS"));
            assertEquals("PENDING", reads.plannedLinks(1L).get(0).get("verification_state"));
            tx.executeWithoutResult(status -> {
                Long command = tracker.complete(1L, MqttStatusCommandTracker.PANEL_STATUS, "PANEL_qa_3", "missing");
                assertNotNull(command);
                verify.completeQuery(command, List.of(1), System.currentTimeMillis());
            });
            assertEquals("PANEL_QUERY_PORT_MISSING", reads.plannedLinks(1L).get(0).get("verification_reason_code"));

            tx.executeWithoutResult(status -> worker.requestForRack(1L, 1L, "qa"));
            tx.executeWithoutResult(status -> {
                long sample = System.currentTimeMillis();
                jdbc.update("update dtu_port_states set physical_payload_timestamp = ?", sample);
                Long command = tracker.complete(1L, MqttStatusCommandTracker.PANEL_STATUS, "PANEL_qa_3", "fresh");
                verify.completeQuery(command, List.of(3), sample);
            });
            assertEquals("CORRECT", reads.plannedLinks(1L).get(0).get("verification_state"));

            tx.executeWithoutResult(status -> dispatch.dispatchDtuCommand(1L, "SYNC_PORT_MAPPING", "PANEL_qa_3",
                mapper.createObjectNode().put("port_id", 3).put("jumper_uid", "65C3893F751F5302"), "qa"));
            assertEquals("PANEL_UID_MISMATCH", reads.plannedLinks(1L).get(0).get("verification_reason_code"));
            tx.executeWithoutResult(status -> worker.requestForRack(1L, 1L, "qa"));
            jdbc.update("update commands set deadline_at = now() - interval '1 second' where status = 'running'");
            new MqttCommandTimeoutService(jdbc).markExpiredCommands();
            tx.executeWithoutResult(status -> worker.refreshOutstanding());
            assertEquals("PANEL_QUERY_TIMEOUT", reads.plannedLinks(1L).get(0).get("verification_reason_code"));

            jdbc.update("update dtu_controllers set last_presence_at = now() - interval '4 minutes'");
            assertEquals(1, new DtuPresenceService(jdbc).markHeartbeatTimeouts());
            tx.executeWithoutResult(status -> worker.refreshOutstanding());
            assertEquals("PANEL_OFFLINE", reads.plannedLinks(1L).get(0).get("verification_reason_code"));
            assertEquals(1, jdbc.queryForObject("select panel_offline from dtu_controllers where id = 1", Integer.class));
            jdbc.update("update dtu_controllers set online_status = 'ONLINE'");
            jdbc.update("update dtu_port_states set physical_payload_timestamp = physical_payload_timestamp - 310000");
            tx.executeWithoutResult(status -> worker.refreshOutstanding());
            assertEquals("PANEL_EVIDENCE_STALE", reads.plannedLinks(1L).get(0).get("verification_reason_code"));
        } finally {
            jdbc.execute("drop schema " + schema + " cascade");
        }
    }

    private NmsSnmpSnapshot snapshot(String oper) {
        return new NmsSnmpSnapshot("QA", "QA", "1", List.of(
            new SnmpPortSnapshot(7, "GE0/0/3", "GE0/0/3", 6, "UP", oper, 1000L)), List.of());
    }
}
