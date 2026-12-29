package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.nms.*;
import com.smartpatch.panel.phase2.*;
import java.util.Map;
import com.smartpatch.panel.topology.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "RFID_TEST_POSTGRES_URL", matches = ".+")
class LinkHealthPostgresTest {

    private void passiveFixture(JdbcTemplate jdbc, String type) {
        jdbc.execute("""
            delete from planned_port_links;
            update devices set profile_status='READY';
            insert into devices(id,device_id,device_type,rack_id,start_u,u_height,profile_status)
                values(3,'PP-01','PASSIVE_PATCH_PANEL',1,3,1,'READY');
            insert into ports(id,device_id,port_id,port_name,port_type) values(3,3,7,'P7','RJ45');
            update ports set port_purpose='BUSINESS';
            insert into info_points(id,code,name,room_id,floor_id) values(1,'P1','P1',1,1);
            """);
        if ("CAT6_PANEL".equals(type)) {
            jdbc.update("insert into device_types(code,name) values(?, '六类非屏蔽配线架')", type);
            jdbc.update("update devices set device_type=? where id=3", type);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"PASSIVE_PATCH_PANEL", "CAT6_PANEL"})
    void passiveWiringIsConfirmedByVersionAndNeverRequestsRfid(String type) throws Exception {
        withLedger(jdbc -> {
            passiveFixture(jdbc, type);
            var verifier = mock(com.smartpatch.panel.rack.PlannedLinkVerificationService.class);
            var topology = new com.smartpatch.panel.rack.PortTopologyService(jdbc,
                mock(com.smartpatch.panel.rack.RackEventPublisher.class), new NmsOperationAuditService(jdbc, new ObjectMapper()), verifier);
            var link = topology.createPlannedLink(1L, 1L, 3L, 1L, "");
            long id = ((Number) link.get("id")).longValue();
            long version = ((Number) link.get("version")).longValue();
            assertEquals("PASSIVE", link.get("verification_state"));
            assertEquals("NOT_APPLICABLE", link.get("verification_reason_code"));
            assertEquals(null, link.get("rfid"));
            assertEquals(2L, new com.smartpatch.panel.rack.PortLinkStatusService(jdbc).statusesForRack(1L)
                .stream().filter(p -> "PASSIVE".equals(p.state().name())).count());
            var overview = new PortOverviewService(jdbc, new ObjectMapper(), null, null, null);
            for (long endpoint : new long[]{1L, 3L}) {
                var port = overview.detail(endpoint);
                assertEquals("PASSIVE", port.get("state"));
                assertEquals("NOT_APPLICABLE", port.get("verificationStatus"));
                assertEquals(false, port.get("ledAvailable"));
            }
            assertEquals("ops", topology.confirmWiring(1L, id, version, "ops").get("wiring_confirmed_by"));
            org.junit.jupiter.api.Assertions.assertNotNull(overview.detail(3L).get("wiringConfirmedAt"));
            assertEquals(1, jdbc.queryForObject(
                "select count(*) from nms_operation_logs where action='RACK_WIRING_CONFIRM' and operator_name='ops'", Integer.class));
            var api = new com.smartpatch.panel.controller.LinkHealthController(
                new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc), new ObjectMapper());
            var rows = (java.util.List<?>) api.search(id,null,1L,null,null,null,null,"","",1,20).get("rows");
            var diagnostic = (Map<?, ?>) rows.get(0);
            assertEquals(type, diagnostic.get("panel_type"));
            assertEquals("ops", diagnostic.get("wiring_confirmed_by"));
            org.junit.jupiter.api.Assertions.assertNotNull(diagnostic.get("wiring_confirmed_at"));
            var mobile = new com.smartpatch.panel.controller.MobileInfoPointController(jdbc).detail("P1");
            org.assertj.core.api.Assertions.assertThat(mobile.get("passiveLinks").toString())
                .contains("switch_code=QA-SW", "panel_code=PP-01", "panel_port=P7");
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> topology.confirmWiring(1L, id, version, "ops"));
            topology.updateManualInfoPoint(1L, id, null, "ops", "trace");
            assertEquals(null, topology.plannedLinks(1L).get(0).get("wiring_confirmed_at"));
            new LinkHealthService(jdbc).compute(false, new Long[]{id}, new Long[0]);
            assertEquals("NOT_APPLICABLE/NOT_APPLICABLE", jdbc.queryForObject(
                "select (evidence->>'rfid')||'/'||(evidence->>'management') from link_health_states where planned_link_id=?", String.class, id));
            verifyNoInteractions(verifier);
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"PASSIVE_PATCH_PANEL", "CAT6_PANEL"})
    void passiveTemplateRoundTripChecksTypeAndRetainsBothCopperSegments(String panelType) throws Exception {
        withLedger(jdbc -> {
            passiveFixture(jdbc, panelType);
            var verifier = mock(com.smartpatch.panel.rack.PlannedLinkVerificationService.class);
            var topology = new com.smartpatch.panel.rack.PortTopologyService(jdbc,
                mock(com.smartpatch.panel.rack.RackEventPublisher.class), mock(NmsOperationAuditService.class), verifier);
            var service = new TemplateExcelImportService(jdbc, new DataSourceTransactionManager(jdbc.getDataSource()),
                topology, java.time.Duration.ofMinutes(10), 5, 100);
            for (String type : new String[]{"电子配线架", "普通配线架", ""}) {
                try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(service.staticLinkTemplate()));
                     var out = new java.io.ByteArrayOutputStream()) {
                    var row = book.getSheetAt(0).createRow(1);
                    var cells = new String[]{"核验测试楼","一层","配线间","配线间","QA-SW","3","GE0/0/3",
                        "核验测试楼","一层","配线间","配线间","PP-01","7","核验测试楼","一层","配线间","配线间","P1","QA","QA",type};
                    for (int i=0; i<cells.length; i++) row.createCell(i).setCellValue(cells[i]);
                    book.write(out);
                    var preview = service.validateStaticLinks(new org.springframework.mock.web.MockMultipartFile(
                        "file", "links.xlsx", "application/octet-stream", out.toByteArray()));
                    assertEquals(type.equals("电子配线架") ? 0 : 1, preview.get("validCount"), preview::toString);
                    if (!type.isEmpty()) continue;
                    var committed = service.commitStaticLinks(Map.of("importId", preview.get("importId"), "onlyValid", true));
                    assertEquals(1, committed.get("imported"), committed::toString);
                }
            }
            assertEquals(2, jdbc.queryForObject("select count(*) from static_link_segments where medium='copper'",Integer.class));
            assertEquals("PASSIVE", topology.plannedLinks(1L).get(0).get("verification_state"));
            verifyNoInteractions(verifier);
        });
    }

    @Test
    void directRouteUsesSharedPortlessAssetOnly() throws Exception {
        withLedger(jdbc -> {
            passiveFixture(jdbc, "PASSIVE_PATCH_PANEL");
            jdbc.execute("""
                insert into devices(id,device_id,device_type,rack_id,start_u,u_height,model_id)
                    select 4,'CM','CABLE_MANAGER',1,4,1,id from device_models where device_category='CABLE_MANAGER' limit 1;
                insert into ports(id,device_id,port_id,port_name,port_type,port_purpose) values(5,1,5,'P5','RJ45','BUSINESS');
                insert into info_points(id,code,name,room_id,floor_id) values(2,'P2','P2',1,1);
                """);
            var verifier = mock(com.smartpatch.panel.rack.PlannedLinkVerificationService.class);
            var topology = new com.smartpatch.panel.rack.PortTopologyService(jdbc,
                mock(com.smartpatch.panel.rack.RackEventPublisher.class), mock(NmsOperationAuditService.class), verifier);
            var api = new com.smartpatch.panel.controller.RackTopologyController(topology, null, null, null);
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> topology.precheckManualLink(1L, 1L, 3L, 4L));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> topology.createPlannedLink(1L, 1L, null, 1L, "", 3L));
            var link = api.createPlannedLink(1L, java.util.Map.of("portAId",1,"infoPointId",1,"routeDeviceId",4));
            assertEquals("DIRECT", link.get("verification_state"));
            assertEquals("CM", link.get("route_device_code"));
            assertEquals(4, link.get("route_start_u"));
            assertEquals(null, link.get("port_b_id"));
            var port = new PortOverviewService(jdbc, new ObjectMapper(), null, null, null).detail(1L);
            assertEquals("CM", port.get("routeDeviceCode"));
            assertEquals(null, port.get("plannedPeerPortId"));
            var mobile = new com.smartpatch.panel.controller.MobileInfoPointController(jdbc).detail("P1");
            assertEquals(1, ((java.util.List<?>) mobile.get("routedLinks")).size());
            topology.createPlannedLink(1L, 5L, null, 2L, "", 4L);
            long id = ((Number) link.get("id")).longValue();
            assertEquals(4L, topology.updateManualInfoPoint(1L,id,1L,"ops","trace").get("route_device_id"));
            assertEquals(null, topology.updateManualInfoPoint(1L,id,1L,"ops","trace",null,true,null).get("route_device_id"));
            org.mockito.Mockito.verifyNoInteractions(verifier);
        });
    }

    @Test
    void directPointHasNoPanelVerificationOrSyntheticPeer() throws Exception {
        withLedger(jdbc -> {
            jdbc.execute("""
                delete from planned_port_links;
                update devices set profile_status='READY';
                update ports set port_purpose='BUSINESS';
                insert into info_points(id,code,name,room_id,floor_id) values(1,'P1','P1',1,1);
                """);
            var verifier = mock(com.smartpatch.panel.rack.PlannedLinkVerificationService.class);
            var topology = new com.smartpatch.panel.rack.PortTopologyService(jdbc,
                mock(com.smartpatch.panel.rack.RackEventPublisher.class), mock(NmsOperationAuditService.class), verifier);
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> topology.createPlannedLink(1L, 1L, null, null, ""));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> topology.createPlannedLink(1L, 2L, null, 1L, ""));
            var link = topology.createPlannedLink(1L, 1L, null, 1L, "");
            long id = ((Number)link.get("id")).longValue();
            assertEquals("DIRECT", link.get("verification_state"));
            assertEquals("P1", link.get("info_point_code"));
            assertEquals(null, link.get("port_b_id"));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> topology.updateManualInfoPoint(1L, id, null, "ops", "trace"));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> topology.createPlannedLink(1L, 1L, 2L, null, ""));
            var port = new com.smartpatch.panel.rack.PortLinkStatusService(jdbc).statusesForRack(1L).get(0);
            assertEquals("DIRECT", port.state().name());
            assertEquals(null, port.plannedPeerId());
            new LinkHealthService(jdbc).compute(false, new Long[]{id}, new Long[0]);
            assertEquals("NOT_APPLICABLE", jdbc.queryForObject(
                "select evidence->>'rfid' from link_health_states where planned_link_id=?", String.class, id));
            org.mockito.Mockito.verifyNoInteractions(verifier);
        });
    }

    @Test
    void directPlanningReportsUnconfirmedPurposeAndAllowsMissingPointProfile() throws Exception {
        withLedger(jdbc -> {
            jdbc.execute("""
                delete from planned_port_links;
                update devices set profile_status='READY';
                update ports set port_purpose='UNKNOWN', port_name='P2' where id=1;
                insert into info_points(id,code,name,room_id,floor_id) values(1,'AP-2','',1,1);
                """);
            var topology = new com.smartpatch.panel.rack.PortTopologyService(jdbc,
                mock(com.smartpatch.panel.rack.RackEventPublisher.class), mock(NmsOperationAuditService.class),
                mock(com.smartpatch.panel.rack.PlannedLinkVerificationService.class));
            var controller = new com.smartpatch.panel.controller.RackTopologyController(topology, null, null, null);
            var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
            String path = "/api/racks/1/planned-links";
            String body = "{\"portAId\":1,\"portBId\":null,\"infoPointId\":1}";
            for (String url : java.util.List.of(path + "/precheck", path)) {
                var result = mvc.perform(post(url).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest()).andReturn();
                String message = new ObjectMapper().readTree(result.getResponse().getContentAsByteArray()).path("message").asText();
                org.junit.jupiter.api.Assertions.assertTrue(message.contains("QA-SW / P2 用途待核对"), message);
            }
            jdbc.update("update ports set port_purpose='MANAGEMENT' where id=1");
            mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isBadRequest());
            assertEquals(0, jdbc.queryForObject("select count(*) from planned_port_links", Integer.class));
            jdbc.update("update ports set port_purpose='BUSINESS' where id=1");
            mvc.perform(post(path + "/precheck").contentType("application/json").content(body)).andExpect(status().isOk());
            mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.verification_state").value("DIRECT"))
                .andExpect(jsonPath("$.info_point_code").value("AP-2"));
        });
    }

    @Test
    void switchPurposeStaysLocalAcrossModelSyncAndCanReturnToDefault() throws Exception {
        withLedger(jdbc -> {
            jdbc.execute("""
                delete from planned_port_links;
                insert into device_brands(id,code,name) values(9001,'QA-SW','QA-SW');
                insert into device_models(id,brand_id,model_code,device_category,port_count,configuration_status)
                values(9001,9001,'QA-M','SWITCH',1,'READY');
                insert into device_model_ports(id,model_id,port_name,port_type,port_order,port_purpose)
                values(9001,9001,'P2','RJ45',2,'UNKNOWN');
                update devices set model_id=9001,profile_status='READY' where id=1;
                update ports set model_port_id=9001,port_name='P2',port_id=2,port_purpose='UNKNOWN' where id=1;
                insert into devices(id,device_id,device_type,rack_id,start_u,u_height,model_id,profile_status)
                values(3,'QA-SW2','SWITCH',1,3,1,9001,'READY');
                insert into ports(id,device_id,port_id,port_name,port_type,model_port_id) values(3,3,2,'P2','RJ45',9001);
                """);
            var audit = new NmsOperationAuditService(jdbc, new ObjectMapper());
            var ports = new PortOverviewService(jdbc, new ObjectMapper(), null, null, audit);
            java.security.Principal admin = () -> "qa-admin";
            String version = (String) ports.detail(1L).get("purposeVersion");
            var result = ports.setSwitchPurpose(1L, "BUSINESS", version, admin);
            assertEquals(true, result.get("purposeOverridden"));
            assertEquals("UNKNOWN", ports.detail(3L).get("portPurpose"));
            assertEquals("UNKNOWN", result.get("modelPortPurpose"));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> ports.setSwitchPurpose(1L, "CONSOLE", version, admin));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> ports.setSwitchPurpose(2L, "BUSINESS", version, admin));
            jdbc.update("update device_model_ports set port_purpose='MANAGEMENT' where id=9001");
            new com.smartpatch.panel.rack.DevicePortProvisioningService(jdbc).provisionPortsForModel(9001L);
            assertEquals("BUSINESS", ports.detail(1L).get("portPurpose"));
            assertEquals("MANAGEMENT", ports.detail(3L).get("portPurpose"));
            String current = (String) ports.detail(1L).get("purposeVersion");
            jdbc.update("insert into planned_port_links(id,rack_id,port_a_id,port_b_id) values(2,1,1,2)");
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> ports.setSwitchPurpose(1L, "MODEL", current, admin));
            jdbc.update("delete from planned_port_links");
            var restored = ports.setSwitchPurpose(1L, "MODEL", current, admin);
            assertEquals(false, restored.get("purposeOverridden"));
            assertEquals("MANAGEMENT", restored.get("portPurpose"));
            assertEquals(2, jdbc.queryForObject(
                "select count(*) from nms_operation_logs where action='SWITCH_PORT_PURPOSE' and operator_name='qa-admin'",
                Integer.class));
        });
    }

    private interface LedgerTest { void accept(JdbcTemplate jdbc) throws Exception; }

    @Test
    void topologyKeepsManagementSeparateAndDirectLinksPanelFree() throws Exception {
        withLedger(jdbc -> {
            var service = new com.smartpatch.panel.topology.TopologyQueryService(jdbc,new ObjectMapper(),java.util.List.of());
            var graph = service.graph();
            assertEquals(java.util.List.of("device:1","device:2"),graph.paths().get(0).nodes());
            assertEquals("RS485",graph.paths().get(1).evidence());
            jdbc.execute("""
                insert into info_points(id,code,name,room_id,floor_id) values(1,'DATA1','DATA1',1,1);
                update planned_port_links set port_b_id=null,info_point_id=1;
                """);
            assertEquals(java.util.List.of("device:1","point:1"),service.graph().paths().get(0).nodes());
        });
    }

    private void freshTopology(JdbcTemplate jdbc) {
        jdbc.execute("""
            update planned_port_links set updated_at=now()-interval '3 minutes';
            update nms_switches set online_status='ONLINE',collection_status='COMPLETE',
                last_poll_time=now(),last_successful_poll_at=now();
            insert into nms_switch_ports(id,switch_id,device_port_id,if_index,if_name,admin_status,oper_status,last_poll_time)
                values(1,1,1,3,'GE3','UP','UP',now());
            insert into nms_mac_snapshots(switch_id,switch_port_id,device_port_id,mac_address)
                values(1,1,1,'AA1122334455'),(1,1,1,'AA1122334466');
            insert into switch_metrics(switch_id,sampled_at,metrics) values
                (1,now()-interval '1 minute','{"ticks":100,"hcIn":{"3":100}}'),
                (1,now(),'{"ticks":6100,"hcIn":{"3":7500100},"neighbors":{"3":[{"index":"1.3.1","kind":"AP","chassisSubtype":"4","chassis":"00:11:22:33:44:66","name":"AP-X"}]}}');
            insert into switch_port_samples(switch_port_id,device_port_id,sampled_at) values(1,1,now()-interval '1 minute');
            """);
    }

    @Test
    void topologySeparatesFdbFromLldpAndExpiresObservations() throws Exception {
        withLedger(jdbc -> {
            freshTopology(jdbc);
            var service = new com.smartpatch.panel.topology.TopologyQueryService(jdbc,new ObjectMapper(),java.util.List.of());
            var graph = service.graph();
            assertEquals(2,graph.paths().stream().filter(p->p.evidence().equals("FDB") && p.nodes().contains("group:port:1")).count());
            assertEquals(1,graph.paths().stream().filter(p->p.evidence().equals("LLDP")).count());
            assertEquals("1.0000",graph.paths().get(0).detail().get("in_mbps").toString());
            jdbc.execute("update nms_switches set collection_status='PARTIAL'");
            assertEquals(2,service.graph().paths().size());
        });
    }

    @Test
    void topologySuppressesTransitMacsAndUsesOnlyValidWirelessAssociations() throws Exception {
        withLedger(jdbc -> {
            freshTopology(jdbc);
            jdbc.execute("insert into nms_mac_policies(device_port_id,port_role,policy_name) values(1,'UPLINK','test')");
            var now = java.time.Instant.now();
            com.smartpatch.panel.topology.WirelessAssociationProvider provider = () -> java.util.List.of(
                new com.smartpatch.panel.topology.WirelessAssociationProvider.Association("001122334466","AP-X",now.minusSeconds(5),
                    now.plusSeconds(60),java.util.List.of(new com.smartpatch.panel.topology.WirelessAssociationProvider.Station(
                        "001122334455",null,"PHONE"))));
            var service = new com.smartpatch.panel.topology.TopologyQueryService(jdbc,new ObjectMapper(),java.util.List.of(provider));
            assertEquals(0,service.graph().paths().stream().filter(p->p.evidence().equals("FDB")).count());
            assertEquals(java.util.List.of("device:1","device:2","ap:001122334466","ap:001122334466:WIRELESS:001122334455"),
                service.graph().paths().stream().filter(p->p.evidence().equals("WIRELESS")).findFirst().orElseThrow().nodes());
        });
    }

    @Test
    void reciprocalBridgeNeedsMatchingRemotePortAndCustomer() throws Exception {
        accessLedger(jdbc -> {
            freshTopology(jdbc);
            jdbc.execute("""
                update nms_switches set sys_name='A';
                insert into devices(id,device_id,device_type,rack_id,start_u,u_height) values(3,'QA-SW2','SWITCH',1,3,1);
                insert into ports(id,device_id,port_id,port_name,port_type) values(3,3,1,'GE1','RJ45');
                insert into nms_switches(id,device_id,switch_code,switch_name,mgmt_ip,snmp_community,rack_id,sys_name,
                    online_status,collection_status,last_poll_time,last_successful_poll_at)
                    values(2,3,'QA-SW2','B','192.0.2.2','qa',1,'B','ONLINE','COMPLETE',now(),now());
                insert into nms_switch_ports(id,switch_id,device_port_id,if_index,if_name,admin_status,oper_status,last_poll_time)
                    values(2,2,3,1,'GE1','UP','UP',now());
                insert into nms_customers(id,customer_code,customer_name) values(911,'lab','Lab');
                update nms_switches set customer_id=911;
                update switch_metrics set metrics='{"localChassis":"001122334455","neighbors":{"3":[{"index":"0.3.1","kind":"BRIDGE","name":"B","remotePort":"GE1","remotePortSubtype":"5","chassisSubtype":"4","chassis":"001122334466"}]}}';
                insert into switch_metrics(switch_id,metrics)
                    values(2,'{"localChassis":"001122334466","neighbors":{"1":[{"index":"0.1.1","kind":"BRIDGE","name":"A","remotePort":"GE3","remotePortSubtype":"5","chassisSubtype":"4","chassis":"001122334455"}]}}');
                """);
            var service = new com.smartpatch.panel.topology.TopologyQueryService(jdbc,new ObjectMapper(),java.util.List.of());
            assertEquals(2,service.graph().paths().stream().filter(p->Boolean.TRUE.equals(p.detail().get("reciprocal"))).count());
            for (String sql:java.util.List.of("update nms_switches set customer_id=null",
                    "update switch_metrics set metrics=metrics-'localChassis' where switch_id=2")) {
                jdbc.execute("savepoint ambiguity");
                jdbc.execute(sql);
                assertEquals(0,service.graph().paths().stream().filter(p->Boolean.TRUE.equals(p.detail().get("reciprocal"))).count());
                jdbc.execute("rollback to ambiguity");
            }
            jdbc.execute("update nms_switch_ports set if_name='GE5' where id=2");
            assertEquals(0,service.graph().paths().stream().filter(p->Boolean.TRUE.equals(p.detail().get("reciprocal"))).count());
        });
    }

    private void accessLedger(LedgerTest test) throws Exception {
        withLedger(jdbc -> new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()))
            .executeWithoutResult(status -> {
                try { test.accept(jdbc); }
                catch (Exception failure) { throw new IllegalStateException(failure); }
            }));
    }

    private AccessController.Device access(String code,Long id,Long parent,Long point) {
        return new AccessController.Device(id,1L,code,code,null,"AP",null,null,null,
            "00:11:22:33:44:55",null,point,parent,null,null,"现场登记",false,null);
    }

    @Test
    void accessTreePreservesPointAndRejectsCyclesAndStaleUpdates() throws Exception {
        accessLedger(jdbc -> {
            jdbc.execute("insert into info_points(id,code,name) values(81,'P81','P81')");
            var api=new AccessController(jdbc,null);
            var root=api.save(access("root",null,null,81L),()->"ops").get("id");
            var child=api.save(access("child",null,root,null),()->"ops").get("id");
            assertEquals(2,api.devices(81L).size());
            assertEquals("root",api.pointSummary(java.util.List.of(81L)).get(0).get("direct"));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->api.save(access("root",root,child,null),()->"ops"));
            api.save(access("child",child,null,null),()->"ops");
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->api.save(access("child",child,root,null),()->"ops"));
            assertEquals(1,api.devices(81L).size());
            assertEquals(3,api.events(0,"",null).size());
            assertEquals(3,api.events(0,"",81L).size());
            assertEquals(0,api.events(0,"",82L).size());
        });
    }

    @Test
    void accessGraphKeepsManualEvidenceSeparate() throws Exception {
        accessLedger(jdbc -> {
            var api=new AccessController(jdbc,null);
            var root=api.save(access("root",null,null,null),()->"ops").get("id");
            api.save(access("child",null,root,null),()->"ops");
            var query=new TopologyQueryService(jdbc,new ObjectMapper(),java.util.List.of());
            assertEquals(0,query.graph().paths().stream().filter(p->p.evidence().equals("MANUAL")).count());
            assertEquals(1,query.expanded().paths().stream().filter(p->p.evidence().equals("MANUAL") && p.nodes().size()==2).count());
        });
    }

    @Test
    void accessPollPersistsRoamButSuppressesFailedEvidence() throws Exception {
        accessLedger(jdbc -> {
            var reader=mock(NmsSnmpSwitchCollector.class);
            var alerts=mock(MonitorAlerts.class);
            var poller=new AccessPolling(jdbc,reader,new ObjectMapper(),
                new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())),alerts,
                java.util.Base64.getEncoder().encodeToString(new byte[32]));
            var api=new AccessController(jdbc,poller);
            long id=api.save(access("ac",null,null,null),()->"ops").get("id");
            api.configure(id,new AccessPolling.Config("192.0.2.1","CAPWAP",60,true,"fixture","001122334466"),()->"ops");
            when(reader.stationTable(any())).thenReturn(Map.of("001122334466","001122334455"))
                .thenReturn(Map.of("001122334466","001122334477")).thenThrow(new java.io.IOException());
            var query=new TopologyQueryService(jdbc,new ObjectMapper(),java.util.List.of());
            assertEquals("READY",poller.poll(id,"ops"));
            assertEquals("READY",query.expanded().wirelessStatus());
            poller.poll(id,"ops");
            assertEquals(1,api.events(0,"ROAM",null).size());
            assertEquals("TRANSPORT_ERROR",poller.poll(id,"ops"));
            assertEquals("FAILED",query.expanded().wirelessStatus());
            assertEquals(null,api.devices(null).get(0).get("samples"));
        });
    }

    @Test
    void queuedAccessPollRejectsDuplicateAndChangedTarget() throws Exception {
        accessLedger(jdbc -> {
            var reader=mock(NmsSnmpSwitchCollector.class);
            var alerts=mock(MonitorAlerts.class);
            var poller=new AccessPolling(jdbc,reader,new ObjectMapper(),
                new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())),alerts,
                java.util.Base64.getEncoder().encodeToString(new byte[32]));
            var api=new AccessController(jdbc,poller);
            long id=api.save(access("ac",null,null,null),()->"ops").get("id");
            api.configure(id,new AccessPolling.Config("192.0.2.1","CAPWAP",60,true,"fixture","001122334466"),()->"ops");
            long job=(Long)api.poll(id,()->"ops").get("id");
            assertThrows(org.springframework.web.server.ResponseStatusException.class,()->api.poll(id,()->"ops"));
            api.configure(id,new AccessPolling.Config("192.0.2.2","CAPWAP",60,true,"fixture","001122334466"),()->"ops");
            poller.requested();
            assertEquals("CANCELLED",api.job(job).get("state"));
            verifyNoInteractions(reader);
            when(reader.stationTable(any())).thenReturn(Map.of("001122334466","001122334455"))
                .thenReturn(Map.of("001122334488","001122334455"));
            long next=(Long)api.poll(id,()->"ops").get("id");
            poller.requested();
            assertEquals("READY",api.job(next).get("state"));
            poller.poll(id,"ops");
            assertEquals(0,api.events(0,"LEFT_SOURCE",null).size());
            poller.poll(id,"ops");
            assertEquals(1,api.events(0,"LEFT_SOURCE",null).size());
            verify(alerts).observe(anyString(),eq("ACCESS_MISSING"),eq(false),eq("ACCESS_DEVICE"),eq(id),
                anyString(),anyString(),anyMap());
        });
    }

    @Test
    void linkedAssetOwnsPropertiesAndCapabilitiesGuardNewRelationships() throws Exception {
        accessLedger(jdbc -> {
            var api = new AccessController(jdbc,null);
            assertEquals(1, api.assets("QA-SW",null).size());
            var id = api.save(new AccessController.Device(null,null,"alias","alias","AP","SWITCH",
                "wrong","wrong","wrong",null,1L,null,null,null,null,"test",false,"BRIDGE"),()->"ops").get("id");
            jdbc.update("update devices set ip_address='192.0.2.9' where id=1");
            var row = api.devices(null).get(0);
            assertEquals("SWITCH",row.get("type_code"));
            assertEquals("BRIDGE",row.get("forwarding_mode"));
            assertEquals("192.0.2.9",row.get("ip"));
            jdbc.update("update device_types set supports_downstream=false where code='SWITCH'");
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> api.save(access("child",null,id,null),()->"ops"));
        });
    }

    private void withLedger(LedgerTest test) throws Exception {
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
                    if (file.getFileName().toString().startsWith("V24__")) {
                        var links = jdbc.queryForList("select * from planned_port_links order by id");
                        jdbc.execute(Files.readString(file));
                        assertEquals(links, jdbc.queryForList("select * from planned_port_links order by id"));
                    } else {
                        jdbc.execute(Files.readString(file));
                    }
                }
            }
            test.accept(jdbc);
        } finally {
            jdbc.execute("drop schema " + schema + " cascade");
        }
    }

    @Test
    void replaysEvidenceAndRequiresFreshRecovery() throws Exception {
        withLedger(jdbc -> {
            var source = jdbc.getDataSource();
            var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
            var notifications = mock(NotificationService.class);
            var lifecycle = new NmsAlertLifecycleService(jdbc,mock(AlertWebSocketHandler.class),notifications,
                mock(NmsOperationAuditService.class),new ObjectMapper());
            var monitor = new MonitorAlerts(jdbc,lifecycle);
            var alarms = new LinkAlarmCorrelationService(jdbc,monitor);
            var health = new LinkHealthService(jdbc);
            var events = new LinkEventCorrelationService(jdbc,tx,health,alarms);
            Runnable sweep = () -> tx.executeWithoutResult(t -> {
                events.correlate();
                health.compute(false,new Long[]{1L},new Long[0]);
                alarms.evaluate();
            });
            jdbc.execute("""
                update planned_port_links set updated_at=now()-interval '3 minutes';
                update dtu_panels set status_received_at=now(),status_sample_ms=extract(epoch from now())*1000,last_success_at=now();
                update planned_link_verifications set panel_online=true,panel_observed_at=now(),state='ERROR',
                    reason_code='PANEL_DISCONNECTED';
                update nms_switches set last_poll_time=now(),last_successful_poll_at=now(),online_status='ONLINE',collection_status='COMPLETE';
                insert into nms_switch_ports(id,switch_id,device_port_id,if_index,if_name,admin_status,oper_status,last_poll_time)
                    values(1,1,1,3,'GE3','UP','DOWN',now());
                insert into switch_traps(switch_id,source_ip,version,oid,event_type,if_index,state,bindings)
                    values(1,'192.0.2.1','v2c','test','LINK_DOWN',3,'PENDING','{}');
                """);
            jdbc.execute("""
                update devices set ip_address='192.0.2.1',snmp_version='v2c',snmp_community='qa' where id=1;
                update nms_switches set polling_enabled=true,snmp_version='v2c';
                """);
            var collector = mock(NmsSnmpSwitchCollector.class);
            when(collector.checkPort(any(),eq(3))).thenReturn(new NmsSnmpSwitchCollector.PortCheck("DOWN", null));
            var polls = new NmsSnmpPollingService(jdbc,collector,null,null,null,null);
            var previous = jdbc.queryForObject("select last_successful_poll_at from nms_switches",Object.class);
            tx.executeWithoutResult(t -> polls.checkTrapPort(1));
            tx.executeWithoutResult(t -> polls.checkTrapPort(1));
            verify(collector,times(1)).checkPort(any(),eq(3));
            verifyNoMoreInteractions(collector);
            assertEquals(previous,jdbc.queryForObject("select last_successful_poll_at from nms_switches",Object.class));
            sweep.run();
            assertEquals("DOWN",jdbc.queryForObject("select port_check from link_event_correlations",String.class));
            assertEquals("TRAP_ONLY",jdbc.queryForObject("select diagnosis from link_event_correlations where trap_id is not null",String.class));
            jdbc.execute("""
                insert into nms_patch_panel_event_facts(customer_id,dtu_id,dtu_code,panel_id,port_no,mqtt_msg_id,
                    fact_type,event_type,payload_timestamp)
                values('QA',1,'qa','PANEL_qa_3',3,'one','EVENT','DISCONNECT',extract(epoch from now())*1000);
                """);
            sweep.run();
            sweep.run();
            assertEquals("DISCONNECTED_DOWN",jdbc.queryForObject("select diagnosis from link_event_correlations where trap_id is not null",String.class));
            assertEquals("FAULT",jdbc.queryForObject("select status from link_health_states",String.class));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> lifecycle.transition(1L,"recover","operator","manual"));
            tx.executeWithoutResult(t -> monitor.observe("IMPORTANT_DOWN:1","IMPORTANT_DOWN",false,"SWITCH_PORT",1,"down","down",Map.of()));
            assertEquals(1,jdbc.queryForObject("select count(*) from alerts where parent_alert_id is not null",Integer.class));
            verify(notifications,times(1)).notifyActiveUsers(eq("ALERT_CREATED"),any(),any(),anyLong());
            jdbc.execute("update nms_switches set collection_status='PARTIAL'; update planned_link_verifications set state='CORRECT',reason_code='PANEL_UID_MATCH',panel_observed_at=now()");
            sweep.run();
            assertEquals("UNKNOWN",jdbc.queryForObject("select status from link_health_states",String.class));
            assertEquals(2,jdbc.queryForObject("select count(*) from alerts where lifecycle_status='ACTIVE'",Integer.class));
            jdbc.execute("""
                update nms_switches set collection_status='COMPLETE',last_poll_time=now(),last_successful_poll_at=now();
                update nms_switch_ports set oper_status='UP',last_poll_time=now();
                """);
            sweep.run();
            assertEquals(1,jdbc.queryForObject("select count(*) from alerts where lifecycle_status='ACTIVE'",Integer.class));
            var api = new com.smartpatch.panel.controller.LinkHealthController(
                new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc),new ObjectMapper());
            assertEquals(1L,api.search(1L,1L,null,1L,1L,null,1L,"","QA",1,20).get("total"));
            jdbc.execute("""
                insert into switch_port_samples(switch_port_id,device_port_id,oper_status,sampled_at,speed_mbps,crc_delta)
                    select 1,1,'UP',last_poll_time-interval '30 seconds',100,4 from nms_switches
                    union all select 1,1,'UP',last_poll_time,100,3 from nms_switches;
                """);
            sweep.run();
            assertEquals("DEGRADED",jdbc.queryForObject("select evidence->>'quality' from link_health_states",String.class));
            jdbc.execute("""
                update nms_switches set last_poll_time=now(),last_successful_poll_at=now();
                update nms_switch_ports set last_poll_time=now();
                insert into switch_port_samples(switch_port_id,device_port_id,oper_status,sampled_at,speed_mbps,crc_delta)
                    values(1,1,'UP',now()-interval '1 millisecond',1000,0),(1,1,'UP',now(),1000,0);
                update dtu_panels set offline_since=now();
                """);
            sweep.run();
            assertEquals("MANAGEMENT_ONLY",jdbc.queryForObject("select evidence->>'diagnosis' from link_health_states",String.class));
            assertEquals("RECOVERED",jdbc.queryForObject("select lifecycle_status from alerts where alert_type='LINK_QUALITY'",String.class));
            jdbc.execute("""
                update dtu_panels set offline_since=null;
                insert into info_points(id,code,name) values(1,'P1','P1');
                insert into info_point_profiles(info_point_id,mac_address) values(1,'001122334455');
                update planned_port_links set info_point_id=1;
                insert into ports(id,device_id,port_id,port_name,port_type) values (3,1,4,'GE4','RJ45'),(4,1,5,'GE5','RJ45');
                update nms_switches set last_poll_time=now(),last_successful_poll_at=now();
                update nms_switch_ports set last_poll_time=now(),oper_status='DOWN';
                insert into nms_switch_ports(id,switch_id,device_port_id,if_index,if_name,admin_status,oper_status,mac_count,last_poll_time)
                    values(2,1,3,4,'GE4','UP','UP',1,now()),(3,1,4,5,'GE5','UP','UP',1,now());
                update nms_switch_ports set physical_interface=true;
                insert into nms_mac_policies(device_port_id,policy_name,port_role)
                    values(1,'a','NORMAL_TERMINAL'),(3,'b','UPLINK'),(4,'c','NORMAL_TERMINAL');
                insert into switch_port_state_changes(device_port_id,admin_status,oper_status,previous_oper_status,observed_at,changed_at)
                    select device_port_id,'UP',oper_status,case when id=1 then 'UP' else 'DOWN' end,now(),now()-interval '10 seconds'
                    from nms_switch_ports;
                update nms_patch_panel_event_facts set payload_timestamp=extract(epoch from now()-interval '30 seconds')*1000;
                insert into nms_patch_panel_event_facts(customer_id,dtu_id,dtu_code,panel_id,port_no,mqtt_msg_id,
                    fact_type,event_type,actual_jumper_uid,payload_timestamp)
                    values('QA',1,'qa','PANEL_qa_3',3,'two','STATUS','CONNECTED','65C3893F751F5301',
                        extract(epoch from now()-interval '20 seconds')*1000);
                update planned_link_verifications set panel_jumper_uid='65C3893F751F5301',panel_observed_at=now();
                insert into nms_mac_snapshots(switch_id,switch_port_id,mac_address) values(1,2,'001122334455');
                insert into nms_mac_events(switch_id,switch_port_id,previous_switch_port_id,event_type,mac_address,detail_json)
                    values(1,2,1,'MAC_MOVED','001122334455','{"planned_link_id":1}');
                """);
            sweep.run();
            String diagnosis = "select evidence->>'diagnosis' from link_health_states";
            assertEquals("TERMINAL_OR_CABLE",jdbc.queryForObject(diagnosis,String.class));
            jdbc.execute("update nms_mac_policies set port_role='NORMAL_TERMINAL' where device_port_id=3");
            sweep.run();
            assertEquals("SUSPECTED_SWITCH_PORT_MOVE",jdbc.queryForObject(diagnosis,String.class));
            jdbc.execute("""
                insert into nms_mac_snapshots(switch_id,switch_port_id,mac_address,snapshot_time)
                    select 1,3,'001122334455',last_poll_time from nms_switches;
                insert into nms_mac_events(switch_id,switch_port_id,previous_switch_port_id,event_type,mac_address,detail_json)
                    values(1,3,1,'MAC_MOVED','001122334455','{"planned_link_id":1}');
                """);
            sweep.run();
            assertEquals("AMBIGUOUS",jdbc.queryForObject(diagnosis,String.class));
            assertEquals(1L,jdbc.queryForObject("select port_a_id from planned_port_links",Long.class));
            jdbc.execute("""
                update planned_port_links set updated_at=now();
                """);
            sweep.run();
            var historical = api.search(null,null,null,null,1L,null,null,"","",1,20);
            assertEquals(0,historical.get("total"));
            assertEquals(1,((java.util.List<?>)historical.get("history")).size());

            jdbc.execute("""
                insert into switch_traps(switch_id,source_ip,version,oid,event_type,if_index,state,bindings)
                    values(1,'192.0.2.1','v2c','test','LINK_DOWN',99,'PENDING','{}');
                """);
            String reason = "SNMP 读取 ifOperStatus 未收到响应";
            when(collector.checkPort(any(),eq(99))).thenReturn(new NmsSnmpSwitchCollector.PortCheck("UNKNOWN", reason));
            tx.executeWithoutResult(t -> polls.checkTrapPort(1));
            assertEquals(reason, jdbc.queryForObject("select port_check_diagnostic from switch_traps where if_index=99", String.class));
        });
    }

    @Test void scopedGatewayEvidenceIsTimeBoundAndNeverRewritesLedger() throws Exception {
        accessLedger(jdbc->{
            freshTopology(jdbc);
            var before=jdbc.queryForList("select * from planned_port_links");
            jdbc.execute("""
                insert into nms_customers(id,customer_code,customer_name) values(911,'lab','Lab'),(912,'other','Other');
                update nms_switches set customer_id=911;
                update nms_mac_snapshots set customer_id=911,network_scope='lab/blue',vlan_id=10,fdb_status=3,mib_context='Q';
                """);
            var policy=new com.smartpatch.panel.service.snmp.MibPolicy("lab/blue",java.util.Map.of(8,10),java.util.Set.of());
            MibEvidence.save(jdbc,911L,1L,null,policy,java.util.List.of(
                new com.smartpatch.panel.service.snmp.MibTables.Neighbor(8,"192.0.2.55","AA1122334455",3,1,88L,"IP-MIB"),
                new com.smartpatch.panel.service.snmp.MibTables.Neighbor(8,"fe80::1","AA1122334455",3,2,89L,"IP-MIB")));
            String sql="select endpoint_ips from mib_endpoint_evidence where mac_address='AA1122334455'";
            assertEquals("192.0.2.55, fe80::1",jdbc.queryForObject(sql,String.class));
            var api=new MibController(jdbc,new ObjectMapper(),new NmsOperationAuditService(jdbc,new ObjectMapper()));
            assertEquals(1,api.port(null,1L).size());
            assertEquals(1L,api.observations(null,"fe80::1",false,1,10).get("total"));
            jdbc.execute("savepoint failed_poll");
            jdbc.execute("update nms_switches set last_poll_time=now()+interval '1 second',collection_status='PARTIAL'");
            assertEquals(0L,api.observations(null,"fe80::1",false,1,10).get("total"));
            assertEquals(0L,api.observations(1L,"",false,1,10).get("total"));
            assertEquals(2L,api.observations(1L,"",true,1,10).get("total"));
            assertEquals(2,jdbc.queryForObject("select count(*) from mib_neighbors",Integer.class));
            jdbc.execute("rollback to failed_poll");
            assertEquals(2L,api.observations(1L,"",true,1,10).get("total"));
            assertEquals(911L,api.capabilities(1L).get("customer_id"));
            assertEquals(1L,new NmsMacMonitoringService(jdbc,null,null).terminal("AA1122334455",1,20).get("total"));
            var graph=new com.smartpatch.panel.topology.TopologyQueryService(jdbc,new ObjectMapper(),java.util.List.of()).graph();
            assertEquals(1L,graph.paths().stream().filter(p->"192.0.2.55, fe80::1".equals(p.detail().get("endpoint_ips"))).count());
            for(String change:java.util.List.of("customer_id=912","network_scope='lab/red'","vlan_id=20","vlan_id=null",
                "fdb_status=4","snapshot_time=now()-interval '20 minutes'")) {
                jdbc.execute("savepoint check_scope");
                jdbc.execute("update nms_mac_snapshots set "+change);
                assertEquals(null,jdbc.queryForObject(sql,String.class));
                jdbc.execute("rollback to check_scope");
            }
            assertEquals(false,jdbc.queryForObject("select ip_conflict from mib_endpoint_evidence where mac_address='AA1122334455'",Boolean.class));
            jdbc.execute("insert into mib_neighbors(switch_id,customer_id,network_scope,vlan_id,if_index,ip,mac,kind,state,origin) values(1,911,'lab/blue',10,8,'192.0.2.55','001122334466',3,1,'IP-MIB')");
            assertEquals(true,jdbc.queryForObject("select ip_conflict from mib_endpoint_evidence where mac_address='AA1122334455'",Boolean.class));
            api.configure(1L,new MibController.Settings(911L,policy),()->"ops");
            assertEquals(policy,api.capabilities(1L).get("policy"));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->api.configure(1L,new MibController.Settings(912L,policy),()->"ops"));
            assertEquals(before,jdbc.queryForList("select * from planned_port_links"));
        });
    }

    @Test void accessGatewayReusesEncryptedSourceAndRevokesFailedEvidence() throws Exception {
        accessLedger(jdbc->{
            freshTopology(jdbc);
            jdbc.execute("""
                insert into nms_customers(id,customer_code,customer_name) values(911,'lab','Lab');
                update nms_switches set customer_id=911;
                update nms_mac_snapshots set customer_id=911,network_scope='lab/blue',vlan_id=10,fdb_status=3,mib_context='Q';
                """);
            var reader=mock(NmsSnmpSwitchCollector.class);
            var poller=new AccessPolling(jdbc,reader,new ObjectMapper(),
                new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())),mock(MonitorAlerts.class),
                java.util.Base64.getEncoder().encodeToString(new byte[32]));
            var api=new AccessController(jdbc,poller);
            long id=api.save(access("gateway",null,null,null),()->"ops").get("id");
            var policy=new com.smartpatch.panel.service.snmp.MibPolicy("lab/blue",Map.of(8,10),java.util.Set.of());
            api.configure(id,new AccessPolling.Config("192.0.2.88","IP",60,true,"test-read-only",null,911L,policy),()->"ops");
            when(reader.neighbors(any())).thenReturn(new com.smartpatch.panel.service.snmp.MibTables.Neighbors(
                java.util.List.of(new com.smartpatch.panel.service.snmp.MibTables.Neighbor(8,"192.0.2.55","AA1122334455",3,1,88L,"IP-MIB")),
                new com.smartpatch.panel.service.snmp.MibTables.Coverage("SUCCESS_DATA",true,java.util.Set.of(),"")))
                .thenThrow(new java.io.IOException());
            assertEquals("READY",poller.poll(id,"ops"));
            String sql="select endpoint_ips from mib_endpoint_evidence where mac_address='AA1122334455'";
            assertEquals("192.0.2.55",jdbc.queryForObject(sql,String.class));
            assertEquals(false,api.devices(null).toString().contains("test-read-only"));
            assertEquals("TRANSPORT_ERROR",poller.poll(id,"ops"));
            assertEquals(null,jdbc.queryForObject(sql,String.class));
            assertEquals(1,jdbc.queryForObject("select count(*) from mib_neighbors",Integer.class));
        });
    }

    @Test void overLimitRequiresTwoSamplesInOneConfirmedScope() throws Exception {
        accessLedger(jdbc -> {
            freshTopology(jdbc);
            jdbc.execute("""
                insert into nms_customers(id,customer_code,customer_name) values(911,'lab','Lab');
                update nms_switches set customer_id=911;
                update switch_metrics set metrics='{"fdbComplete":true,"fdbRange":[1]}';
                insert into nms_mac_policies(device_port_id,policy_name,port_role,mac_limit)
                    values(1,'QA','NORMAL_TERMINAL',1);
                update nms_mac_snapshots set customer_id=911,network_scope='lab',mib_context='Q',fdb_status=3,
                    vlan_id=case when mac_address='AA1122334455' then 10 else 20 end,
                    mac_address='00'||substring(mac_address,3);
                insert into nms_mac_snapshots(customer_id,switch_id,switch_port_id,device_port_id,mac_address,
                    network_scope,mib_context,fdb_status,vlan_id,snapshot_time)
                select customer_id,switch_id,switch_port_id,device_port_id,mac_address,network_scope,mib_context,
                    fdb_status,vlan_id,now()-interval '1 minute' from nms_mac_snapshots;
                """);
            var service=new NmsMacMonitoringService(jdbc,mock(NmsServiceHealthService.class),mock(NmsOperationAuditService.class));
            assertEquals(0,service.analyzeRecentSnapshots().get("overLimit"));
            jdbc.execute("update nms_mac_snapshots set vlan_id=10 where snapshot_time=now()");
            assertEquals(0,service.analyzeRecentSnapshots().get("overLimit"));
            jdbc.execute("update nms_mac_snapshots set vlan_id=10");
            assertEquals(1,service.analyzeRecentSnapshots().get("overLimit"));
        });
    }

    @Test void incompleteRangeOrRestartNeverProducesLossAndIfStaysVisible() throws Exception {
        accessLedger(jdbc->{
            freshTopology(jdbc);
            jdbc.execute("""
                insert into info_points(id,code,name,room_id,floor_id) values(1,'P1','',1,1);
                update planned_port_links set info_point_id=1,updated_at=now()-interval '20 minutes';
                insert into info_point_profiles(info_point_id,mac_address) values(1,'001122334455');
                insert into nms_mac_policies(device_port_id,policy_name,port_role,lost_grace_seconds)
                    values(1,'QA','NORMAL_TERMINAL',60);
                update switch_metrics set metrics='{"ticks":100,"fdbRange":[1],"fdbComplete":true}';
                update switch_metrics set metrics='{"ticks":120,"fdbRange":[1],"coverage":{"IF":{"status":"SUCCESS_DATA"}},"fdbComplete":false}'
                    where sampled_at=now();
                update nms_switches set collection_status='PARTIAL';
                """);
            var service=new NmsMacMonitoringService(jdbc,mock(NmsServiceHealthService.class),mock(NmsOperationAuditService.class));
            assertEquals("UP",jdbc.queryForObject("select oper_status from link_port_observations",String.class));
            assertEquals(0,service.analyzeRecentSnapshots().get("lost"));
            jdbc.execute("update nms_switches set collection_status='COMPLETE'");
            for(String flags:java.util.List.of("{\"ticks\":120,\"fdbRange\":[2]}","{\"ticks\":1,\"fdbRange\":[1]}",
                "{\"ticks\":120,\"fdbRange\":[1],\"agentChanged\":true}")) {
                jdbc.update("update switch_metrics set metrics=?::jsonb where sampled_at=now()",flags);
                assertEquals(0,service.analyzeRecentSnapshots().get("lost"));
            }
            jdbc.execute("update switch_metrics set metrics='{\"ticks\":120,\"fdbRange\":[1],\"fdbComplete\":true}' where sampled_at=now()");
            assertEquals(1,service.analyzeRecentSnapshots().get("lost"));
        });
    }
}
