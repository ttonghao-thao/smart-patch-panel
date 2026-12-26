package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.smartpatch.panel.mqtt.CommandMqttService;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.mqtt.MqttDiscoveryTracker;
import com.smartpatch.panel.mqtt.MqttGateway;
import com.smartpatch.panel.mqtt.MqttMessageProcessor;
import com.smartpatch.panel.mqtt.MqttRuntimeConfig;
import com.smartpatch.panel.mqtt.MqttTopicRouter;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import org.springframework.context.ApplicationEventPublisher;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.NmsMappingSyncService;
import com.smartpatch.panel.service.TemplateExcelImportService;
import com.smartpatch.panel.service.PortOverviewChanged;
import com.smartpatch.panel.service.PortOverviewEventBroadcaster;
import com.smartpatch.panel.service.PortOverviewRealtimeService;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.Map;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named="RFID_TEST_POSTGRES_URL",matches=".+")
class MultiRackPostgresTest {
    private final String schema = "multi_"+UUID.randomUUID().toString().replace("-","");
    private final DriverManagerDataSource source = new DriverManagerDataSource(System.getenv("RFID_TEST_POSTGRES_URL"),
        System.getenv("RFID_TEST_POSTGRES_USER"), System.getenv("RFID_TEST_POSTGRES_PASSWORD"));
    private final JdbcTemplate jdbc = new JdbcTemplate(source);
    private final TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(source));
    private final RackEventPublisher events = mock(RackEventPublisher.class);
    private final PortTopologyService plans = new PortTopologyService(jdbc,events,null,mock(PlannedLinkVerificationService.class));
    private final RackDomainController domains = new RackDomainController(jdbc,events,mock(NmsOperationAuditService.class));

    @BeforeEach void setup() throws Exception {
        jdbc.execute("create schema "+schema);
        source.setSchema(schema);
        try (var files=Files.list(Path.of("src/main/resources/db/final-schema"))) {
            for (var file:files.sorted(java.util.Comparator.comparingInt(f ->
                Integer.parseInt(f.getFileName().toString().split("__")[0].substring(1)))).toList()) {
                if (file.getFileName().toString().startsWith("V4__"))
                    jdbc.execute(Files.readString(Path.of("src/test/resources/rack/rfid-ledger.sql")));
                jdbc.execute(Files.readString(file));
            }
        }
        jdbc.execute("""
            insert into buildings(id,code,name) values(2,'other','other');
            insert into floors(id,building_id,floor_no,name) values(2,2,1,'other');
            insert into rooms(id,floor_id,code,name,wiring_room,normal_room) values(2,2,'other','other',true,false);
            insert into racks(id,code,name,room_id) values (2,'B','B',1),(3,'C','C',1),(4,'D','D',2);
            insert into devices(id,device_id,device_type,rack_id,start_u,u_height,customer_id)
                values (3,'qa','DTU',1,4,1,'QA'),(4,'qa2','DTU',1,5,1,'QA');
            update dtu_controllers set device_id=3,online_status='OFFLINE';
            insert into dtu_controllers(id,code,name,device_id,customer_id) values(2,'qa2','QA2',4,'QA');
            update devices set customer_id='QA',rack_id=2 where id=2;
            update ports set port_purpose='BUSINESS';
            select setval('planned_port_links_id_seq',10);
            """);
    }

    @AfterEach void cleanup() { jdbc.execute("drop schema "+schema+" cascade"); }

    private void change(long dtu,String action,Long... racks) {
        tx.executeWithoutResult(s -> domains.change(dtu,new RackDomainController.Change(List.of(racks),action),()->"qa"));
    }

    @Test void offlineOwnershipAndManualDefaultsAreIndependent() {
        change(1,"ADD",2L,3L);
        change(1,"DEFAULT",2L);
        change(1,"REMOVE",2L);
        assertEquals("PANEL_CONTROL",jdbc.queryForObject("select sources from dtu_rack_scope where rack_id=2 and is_default",String.class));
        change(2,"ADD",3L);
        assertEquals("待指定",jdbc.queryForObject("select domain_label from rack_domains where rack_id=3",String.class));
        change(2,"DEFAULT",3L);
        assertEquals("qa2",jdbc.queryForObject("select domain_label from rack_domains where rack_id=3",String.class));
        change(2,"REMOVE",3L);
        assertEquals("qa",jdbc.queryForObject("select domain_label from rack_domains where rack_id=3",String.class));
        assertEquals(3,domains.list(null,null,1,null).size());
        var page = domains.list(1L,1L,2,1);
        assertEquals(1, ((List<?>)page.get("racks")).size());
        assertEquals(1, ((List<?>)page.get("members")).size());
        assertThrows(ResponseStatusException.class, () -> domains.list(null,null,0,1));
        assertEquals(1,jdbc.queryForObject("select count(*) from planned_port_links",Integer.class));
    }

    @Test void batchRejectsUnknownLocationAndRollsBack() {
        assertThrows(ResponseStatusException.class,()->change(1,"ADD",3L,4L));
        assertEquals(0,jdbc.queryForObject("select count(*) from dtu_rack_relations",Integer.class));
        assertThrows(ResponseStatusException.class,()->change(1,"DEFAULT",3L));
    }

    @Test void remoteSideCanManageOnePlan() {
        assertThrows(ResponseStatusException.class,()->RackDeletionGuard.check(jdbc,"Rack",2L));
        tx.executeWithoutResult(s->plans.deletePlannedLink(2L,1L));
        var link=tx.execute(s->plans.createPlannedLink(2L,2L,1L,null,"cross"));
        assertEquals(1L,link.get("rack_id"));
        assertEquals(true,link.get("crossRack"));
        assertEquals(link.get("id"),plans.plannedLinks(1L).get(0).get("id"));
        assertEquals(link.get("id"),new PortLinkStatusService(jdbc).statusesForRack(2L).get(0).plannedLinkId());
        verify(events,times(2)).publishAfterCommit(eq(1L),eq("LINK_CHANGED"),any());
        verify(events,times(2)).publishAfterCommit(eq(2L),eq("LINK_CHANGED"),any());
    }

    @Test void rejectsUnrelatedRackAndCustomerMismatch() {
        plans.deletePlannedLink(1L,1L);
        assertThrows(ResponseStatusException.class,()->plans.validatePlannedLink(3L,1L,2L,null));
        jdbc.update("update devices set customer_id='OTHER' where id=1");
        assertThrows(ResponseStatusException.class,()->plans.validatePlannedLink(1L,1L,2L,null));
    }

    @Test void staleRemoteEditsCannotDeleteOrReplaceAnUpdatedPlan() {
        var link = plans.plannedLinks(2L).get(0);
        long stale = ((Number) link.get("version")).longValue() + 1;
        assertThrows(RackConflictException.class, () -> tx.executeWithoutResult(
            s -> plans.updateManualInfoPoint(2L, 1L, null, "ops", "trace", stale)));
        assertThrows(RackConflictException.class, () -> tx.executeWithoutResult(
            s -> plans.deletePlannedLink(2L, 1L, stale)));
        assertEquals(link.get("version"), plans.plannedLinks(1L).get(0).get("version"));
        verifyNoInteractions(events);
    }

    @Test void mappingScopeFollowsControllerAndRejectsLogicalOnlyRack() {
        var sync = new NmsMappingSyncService(jdbc, null, null, null, null);
        change(1, "ADD", 3L);
        assertThrows(ResponseStatusException.class, () -> sync.previewAllForRackDtu(3L, 1L));
        var preview = sync.previewAllForRackDtu(1L, 1L);
        assertEquals(Map.of("2", 1L), preview.get("rackPortCounts"));
        assertEquals(1, preview.get("outsideCurrentRackPortCount"));
        assertEquals(0, sync.previewAllForRackDtu(2L, 1L).get("outsideCurrentRackPortCount"));
        jdbc.update("update devices set customer_id='OTHER' where id=2");
        assertThrows(RackConflictException.class, () -> sync.previewAllForRackDtu(1L, 1L));
    }

    @Test void reimportKeepsRetiredCrossRackBaseline() throws Exception {
        plans.deletePlannedLink(1L, 1L);
        jdbc.update("insert into info_points(floor_id,room_id,code,name) values(1,1,'IP-1','测试')");
        var service = new TemplateExcelImportService(jdbc, new DataSourceTransactionManager(source),
            plans, Duration.ofMinutes(1), 10, 100);
        var bytes = new ByteArrayOutputStream();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(service.staticLinkTemplate()))) {
            var row = workbook.getSheetAt(0).createRow(1);
            var values = List.of("核验测试楼","一层","配线间","配线间","QA-SW","3","GE0/0/3",
                "核验测试楼","一层","配线间","配线间","PANEL_qa_3","3",
                "核验测试楼","一层","配线间","配线间","IP-1","QA","B");
            for (int i=0; i<values.size(); i++) row.createCell(i).setCellValue(values.get(i));
            workbook.write(bytes);
        }
        for (int i=0; i<2; i++) {
            var preview = service.validateStaticLinks(new MockMultipartFile("file","plans.xlsx",null,bytes.toByteArray()));
            assertEquals(1, preview.get("validCount"), preview::toString);
            var result = service.commitStaticLinks(Map.of("importId", preview.get("importId")));
            assertEquals(1, result.get("imported"), result::toString);
            var link = plans.plannedLinks(2L).get(0);
            assertEquals(true, link.get("crossRack"));
            if (i==0) plans.deletePlannedLink(2L, (Long)link.get("id"));
        }
        assertEquals(2, jdbc.queryForObject("select count(distinct link_code) from static_links",Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from static_links where status='INACTIVE'",Integer.class));
    }

    @Test void concurrentCrossRackClaimsOnlyCommitOnce() throws Exception {
        plans.deletePlannedLink(1L,1L);
        var pool=Executors.newFixedThreadPool(2);
        var start=new CyclicBarrier(2);
        Callable<Boolean> create=()->{
            start.await(5,TimeUnit.SECONDS);
            try {
                tx.execute(s->plans.createPlannedLink(1L,1L,2L,null,"race"));
                return true;
            } catch (PortTopologyService.PlanningValidationException occupied) { return false; }
        };
        try {
            var results=pool.invokeAll(List.of(create,create),10,TimeUnit.SECONDS);
            assertNotEquals(results.get(0).get(),results.get(1).get());
            assertEquals(1,plans.plannedLinks(2L).size());
        } finally { pool.shutdownNow(); }
    }
    @Test void crossRackRfidFollowsHardwareIndependentlyOfVerification() {
        var statuses = new PortLinkStatusService(jdbc);
        jdbc.update("update dtu_controllers set online_status='ONLINE'");
        jdbc.update("update nms_patch_panel_ports set expected_jumper_uid='65C3893F751F5302'");
        jdbc.update("update dtu_port_states set physical_payload_timestamp=floor(extract(epoch from now())*1000)");
        for (String[] step : new String[][] {
            {"CONNECTED", "65C3893F751F5302", "CORRECT"},
            {"DISCONNECTED", null, "ILLEGAL_DISCONNECT"},
            {"CONNECTED", "1122334455667788", "ILLEGAL_CONNECT"},
            {"CONNECTED", null, "ILLEGAL_CONNECT"},
            {"CONNECTED", "65C3893F751F5302", "CORRECT"},
            {"UNKNOWN", null, "UNKNOWN"}
        }) {
            jdbc.update("update dtu_port_states set physical_status=?,jumper_uid=?", step[0], step[1]);
            var panel = statuses.statusesForRack(2L).get(0).rfid();
            assertEquals(step[2], panel.displayStatus().name());
            assertEquals(panel, plans.plannedLinks(1L).get(0).get("rfid"));
        }
        jdbc.update("update dtu_port_states set physical_status='DISCONNECTED'");
        jdbc.update("update nms_patch_panel_ports set expected_jumper_uid=null");
        assertEquals(PortStatusView.RfidDisplay.IDLE, statuses.statusesForRack(2L).get(0).rfid().displayStatus());
        // A newer panel poll without this port invalidates its previous observation.
        jdbc.update("update dtu_panels set last_success_at=now()+interval '1 second'");
        assertEquals(PortStatusView.RfidDisplay.UNKNOWN, statuses.statusesForRack(2L).get(0).rfid().displayStatus());
        jdbc.update("update dtu_panels set last_success_at=null");
        jdbc.update("update dtu_controllers set online_status='OFFLINE'");
        assertEquals(PortStatusView.RfidDisplay.UNKNOWN, statuses.statusesForRack(2L).get(0).rfid().displayStatus());
    }

    @Test void unplannedRfidIsRedOnlyWithFreshEvidence() {
        jdbc.update("update dtu_controllers set online_status='ONLINE'");
        jdbc.update("update dtu_port_states set physical_payload_timestamp=floor(extract(epoch from now())*1000)");
        var statuses = new PortLinkStatusService(jdbc);
        jdbc.update("update nms_patch_panel_ports set expected_jumper_uid='65C3893F751F5302'");
        assertTrue(statuses.statusesForRack(2L).get(0).rfid().warning().contains("不符"));
        jdbc.update("update dtu_port_states set jumper_uid=null, physical_status='DISCONNECTED'");
        assertTrue(statuses.statusesForRack(2L).get(0).rfid().warning().contains("拔出"));
        plans.deletePlannedLink(1L, 1L);
        jdbc.update("update dtu_port_states set jumper_uid='1122334455667788',physical_status='CONNECTED'");
        jdbc.update("update nms_patch_panel_ports set expected_jumper_uid=null");
        var port = statuses.statusesForRack(2L).get(0);
        assertEquals(PortLinkState.IDLE, port.state());
        assertTrue(port.rfid().warning().contains("未规划"));
        jdbc.update("update dtu_port_states set jumper_uid=null, physical_status='DISCONNECTED'");
        assertEquals(PortStatusView.RfidDisplay.IDLE,statuses.statusesForRack(2L).get(0).rfid().displayStatus());
        jdbc.update("update dtu_port_states set physical_payload_timestamp=1");
        assertEquals(PortStatusView.RfidDisplay.UNKNOWN,statuses.statusesForRack(2L).get(0).rfid().displayStatus());
    }

    private final com.smartpatch.panel.service.NmsCommandDispatchService dispatch =
        mock(com.smartpatch.panel.service.NmsCommandDispatchService.class);
    private final com.smartpatch.panel.mqtt.MqttStatusCommandTracker tracker =
        new com.smartpatch.panel.mqtt.MqttStatusCommandTracker(jdbc);
    private final NmsMappingSyncService live = new NmsMappingSyncService(jdbc, new com.fasterxml.jackson.databind.ObjectMapper(),
        dispatch, tracker, mock(NmsOperationAuditService.class));

    private void preparePanel() {
        jdbc.execute("""
            update dtu_controllers set online_status='ONLINE',last_outage_at=now()-interval '10 seconds',panel_count=1 where id=1;
            update ports set port_id=1 where id=2;
            update dtu_port_states set port_id=1;
            update nms_patch_panel_ports set port_no=1;
            insert into nms_patch_panels(panel_code,panel_name,dtu_id,device_id,port_count)
                values('PANEL_qa_3','qa',1,2,1);
            """);
    }

    private void prepareRead() {
        prepareRead(null);
    }

    private void prepareRead(Long linkId) {
        preparePanel();
        jdbc.execute("""
            insert into commands(id,command_no,command_type,target_type,target_id,status,issued_by,customer_id,dtu_code,published_at)
                values(101,'read','READ_PANEL_STATUS','DTU',1,'running','admin','QA','qa',now()-interval '2 seconds'),
                      (102,'sync','SYNC_ALL_MAPPING','DTU',1,'success','admin','QA','qa',now());
            """);
        jdbc.update("update commands set mqtt_msg_id=command_no");
        String target = linkId == null ? "all" : "PANEL_qa_3";
        when(dispatch.dispatchDtuCommand(eq(1L), eq("READ_PANEL_STATUS"), eq(target), any(), eq("admin")))
            .thenReturn(Map.of("commandId",101L));
        tracker.register(101L,1L,"READ_PANEL_STATUS",target);
        assertEquals(101L,live.queryHardware(1L,1L,linkId,"admin").get("queryId"));
    }

    private void reply(String ports, long sample) {
        jdbc.update("""
            insert into mqtt_messages(topic,msg_id,customer_id,dtu_code,message_type,direction,payload)
            values('panel/status','reply','QA','qa','STATUS','UPLINK',jsonb_build_object('timestamp',?::bigint,
              'payload',jsonb_build_object('panel_id','PANEL_qa_3','address',3,'online',true,
              'last_poll_time',?::bigint,'ports',?::jsonb)))
            """,System.currentTimeMillis(),sample,ports);
        tracker.complete(1L,tracker.PANEL_STATUS,"PANEL_qa_3","reply");
    }

    @Test void explicitRecoveryAloneUsesSavedPolicy() {
        preparePanel();
        jdbc.update("update dtu_port_states set jumper_uid='1122334455667788'");
        when(dispatch.dispatchDtuCommand(eq(1L),eq("SYNC_ALL_MAPPING"),eq("all"),any(),eq("admin")))
            .thenReturn(Map.of("commandId",102L));
        live.restoreSaved(1L,1L,"admin");
        verify(dispatch).dispatchDtuCommand(eq(1L),eq("SYNC_ALL_MAPPING"),eq("all"),
            argThat(p->"65C3893F751F5301".equals(p.at("/mappings/0/jumper_uid").asText())),eq("admin"));
    }

    @Test void singleCurrentRequiresReviewOfActualPanel() {
        prepareRead(1L);
        long sample = System.currentTimeMillis();
        reply("[{\"port_id\":1,\"status\":\"CONNECTED\",\"jumper_uid\":\"1122334455667788\"}]",sample);
        jdbc.update("update dtu_port_states set jumper_uid='1122334455667788',physical_payload_timestamp=?",sample);
        var preview = live.hardwarePreview(1L,1L,101L,"admin");
        assertEquals(1L,preview.get("linkId"));
        var ids = jdbc.queryForList("select id from nms_patch_panel_ports",Long.class);
        when(dispatch.dispatchDtuCommand(eq(1L),eq("SYNC_PORT_MAPPING"),eq("PANEL_qa_3"),any(),eq("admin")))
            .thenReturn(Map.of("commandId",102L));
        var approval = new NmsMappingSyncService.Confirmation(101L,(UUID)preview.get("reviewId"),ids,false);
        live.syncAllForRackDtu(1L,1L,approval,"admin");
        verify(dispatch).dispatchDtuCommand(eq(1L),eq("SYNC_PORT_MAPPING"),eq("PANEL_qa_3"),
            argThat(p-> "1122334455667788".equals(p.path("jumper_uid").asText())),eq("admin"));
    }

    @Test void confirmedBatchUsesOnlyTheQueriedUidAndRejectsReplay() {
        prepareRead();
        assertEquals("running",live.hardwarePreview(1L,1L,101L,"admin").get("status"));
        long sample = System.currentTimeMillis();
        reply("[{\"port_id\":1,\"status\":\"ILLEGAL\",\"jumper_uid\":\"1122334455667788\"}]",sample);
        jdbc.update("update nms_patch_panel_ports set port_no=1");
        jdbc.update("update dtu_port_states set port_id=1,jumper_uid='1122334455667788',raw_dtu_status='ILLEGAL',physical_payload_timestamp=?",sample);
        assertThrows(RackConflictException.class,()->live.hardwarePreview(1L,1L,101L,"other"));
        var preview = live.hardwarePreview(1L,1L,101L,"admin");
        assertEquals(1L,preview.get("outsideCurrentRackPortCount"));
        Long id = jdbc.queryForObject("select id from nms_patch_panel_ports",Long.class);
        var confirm = new NmsMappingSyncService.Confirmation(101L,(UUID)preview.get("reviewId"),List.of(id),false);
        jdbc.update("update nms_patch_panel_ports set mapping_version=3");
        assertThrows(RackConflictException.class,()->live.syncAllForRackDtu(1L,1L,confirm,"admin"));
        jdbc.update("update nms_patch_panel_ports set mapping_version=2");
        when(dispatch.dispatchDtuCommand(eq(1L),eq("SYNC_ALL_MAPPING"),eq("all"),any(),eq("admin")))
            .thenReturn(Map.of("commandId",102L));
        tx.executeWithoutResult(s->live.syncAllForRackDtu(1L,1L,confirm,"admin"));
        verify(dispatch).dispatchDtuCommand(eq(1L),eq("SYNC_ALL_MAPPING"),eq("all"),
            argThat(p->"1122334455667788".equals(p.at("/mappings/0/jumper_uid").asText())),eq("admin"));
        assertThrows(RackConflictException.class,()->live.syncAllForRackDtu(1L,1L,confirm,"admin"));
    }

    @Test void oldIncompleteAndUnknownSamplesCannotClearMappings() {
        prepareRead();
        reply("[]",1);
        assertThrows(RackConflictException.class,()->live.hardwarePreview(1L,1L,101L,"admin"));
        jdbc.update("update mqtt_messages set payload=jsonb_set(payload,'{payload,last_poll_time}',payload->'timestamp')");
        assertThrows(RackConflictException.class,()->live.hardwarePreview(1L,1L,101L,"admin"));
        jdbc.update("""
            update mqtt_messages set payload=jsonb_set(payload,'{payload,ports}',
                '[{"port_id":1,"status":"UNKNOWN","jumper_uid":null}]')
            """);
        assertThrows(RackConflictException.class,()->live.hardwarePreview(1L,1L,101L,"admin"));
        verify(dispatch,never()).dispatchDtuCommand(any(),eq("SYNC_ALL_MAPPING"),any(),any(),any());
    }


    @Test void latestPeriodicSampleWinsWithoutChangingProtocol() {
        prepareRead();
        long sample = System.currentTimeMillis();
        reply("[]", sample - 10);
        jdbc.update("update mqtt_messages set msg_id='earlier'");
        reply("[{\"port_id\":1,\"status\":\"CONNECTED\",\"jumper_uid\":\"1122334455667788\"}]", sample);
        jdbc.update("update dtu_port_states set jumper_uid='1122334455667788',raw_dtu_status='CONNECTED',physical_payload_timestamp=?",sample);
        var preview = live.hardwarePreview(1L,1L,101L,"admin");
        assertEquals("reply", ((Map<?,?>)((List<?>)preview.get("ports")).get(0)).get("mqtt_msg_id"));
        jdbc.update("update mqtt_messages set msg_id='repeat' where msg_id='reply'");
        assertEquals(preview.get("reviewId"),live.hardwarePreview(1L,1L,101L,"admin").get("reviewId"));
        jdbc.update("update dtu_port_states set jumper_uid=null");
        assertThrows(RackConflictException.class,()->live.hardwarePreview(1L,1L,101L,"admin"));
    }

    @Test void missingPanelCannotCompleteLiveRead() {
        prepareRead();
        assertNull(tracker.complete(1L, tracker.PANEL_STATUS,"PANEL_qa_4","periodic"));
        var progress=live.hardwarePreview(1L,1L,101L,"admin");
        assertEquals(List.of("PANEL_qa_3"),progress.get("missing"));
        jdbc.update("update commands set deadline_at=now()-interval '1 second' where id=101");
        assertEquals("timeout",live.hardwarePreview(1L,1L,101L,"admin").get("status"));
        verify(dispatch,never()).dispatchDtuCommand(any(),eq("SYNC_ALL_MAPPING"),any(),any(),any());
    }

    @Test void clearingRequiresBothRowApprovalAndSeparateConfirmation() {
        prepareRead();
        long sample = System.currentTimeMillis();
        reply("[{\"port_id\":1,\"status\":\"DISCONNECTED\",\"jumper_uid\":null}]",sample);
        jdbc.update("update dtu_port_states set jumper_uid=null,raw_dtu_status='DISCONNECTED',physical_status='DISCONNECTED',physical_payload_timestamp=?",sample);
        var preview=live.hardwarePreview(1L,1L,101L,"admin");
        var token=(UUID)preview.get("reviewId");
        var ids=List.of(jdbc.queryForObject("select id from nms_patch_panel_ports",Long.class));
        assertThrows(RackConflictException.class,()->live.syncAllForRackDtu(1L,1L,
            new NmsMappingSyncService.Confirmation(101L,token,List.of(),true),"admin"));
        assertThrows(RackConflictException.class,()->live.syncAllForRackDtu(1L,1L,
            new NmsMappingSyncService.Confirmation(101L,token,ids,false),"admin"));
        when(dispatch.dispatchDtuCommand(eq(1L),eq("SYNC_ALL_MAPPING"),eq("all"),any(),eq("admin")))
            .thenReturn(Map.of("commandId",102L));
        for (var invalid : List.of(List.<String>of(), List.of("unknown"))) {
            assertThrows(RackConflictException.class, () -> live.syncAllForRackDtu(1L,1L,
                new NmsMappingSyncService.Confirmation(101L,token,ids,true,invalid),"admin"));
        }
        var panels = jdbc.queryForList("select distinct panel_id from nms_patch_panel_ports", String.class);
        live.syncAllForRackDtu(1L,1L,new NmsMappingSyncService.Confirmation(101L,token,ids,true,panels),"admin");
        verify(dispatch).dispatchDtuCommand(eq(1L),eq("SYNC_ALL_MAPPING"),eq("all"),
            argThat(p->p.at("/mappings/0/jumper_uid").isNull()),eq("admin"));
    }

    @Test void mixedSnapshotPreservesAlarmUntilReliableRecovery() {
        preparePanel();
        jdbc.update("update nms_patch_panel_ports set applied_mapping_version=1, applied_expected_jumper_uid=null, alarm_active=true");
        jdbc.update("update dtu_port_states set alarm_active=true");
        var processor = panelProcessor();
        long poll = System.currentTimeMillis();
        // UNKNOWN and CONNECTED without a UID stay unreliable. ILLEGAL and DISCONNECTED without a UID are
        // trusted empty samples (protocol v3 3.5): the port is physically disconnected and, with no applied
        // expectation left, the alarm recovers. The requested expectation still shows an illegal unplug.
        for (String status : List.of("UNKNOWN", "CONNECTED", "ILLEGAL", "DISCONNECTED")) {
            long sample = ++poll;
            panelStatus(processor, sample, "{\"port_id\":1,\"status\":\"" + status + "\",\"jumper_uid\":null}");
            boolean unknown = "UNKNOWN".equals(status) || "CONNECTED".equals(status);
            for (String table : List.of("dtu_port_states where port_id=1", "nms_patch_panel_ports where port_no=1")) {
                var row = jdbc.queryForMap("select raw_dtu_status,physical_status,alarm_active from " + table);
                assertEquals(status, row.get("raw_dtu_status"));
                assertEquals(unknown ? "UNKNOWN" : "DISCONNECTED", row.get("physical_status"));
                assertEquals(unknown, row.get("alarm_active"));
            }
            assertEquals(sample,jdbc.queryForObject("select physical_payload_timestamp from dtu_port_states where port_id=9 and physical_status='CONNECTED' and jumper_uid='65C3A145751F5301'",Long.class));
            var detail = new com.smartpatch.panel.service.PortOverviewService(jdbc,
                new com.fasterxml.jackson.databind.ObjectMapper(), null, null, null).detail(2L);
            assertNull(detail.get("jumperUid"));
            var rfid = new PortLinkStatusService(jdbc).statusesForRack(2L).get(0).rfid();
            assertEquals(unknown ? PortStatusView.RfidDisplay.UNKNOWN : PortStatusView.RfidDisplay.ILLEGAL_DISCONNECT,
                rfid.displayStatus());
            assertEquals(unknown ? "UNKNOWN" : "ILLEGAL_DISCONNECT", detail.get("state"));
            assertEquals(!unknown, detail.get("telemetryKnown"));
            assertEquals(unknown, detail.get("alarmActive"));
            assertEquals(unknown ? "PANEL_STATUS_UNKNOWN" : "PANEL_DISCONNECTED",
                jdbc.queryForObject("select reason_code from planned_link_verifications where planned_link_id=1",String.class));
        }
    }

    @Test void illegalUnplugKeepsAlarmWhileAnAppliedExpectationRemains() {
        preparePanel();
        jdbc.update("""
            update nms_patch_panel_ports set expected_jumper_uid='65C3893F751F5302',
                applied_expected_jumper_uid='65C3893F751F5302', alarm_active=true
            """);
        jdbc.update("update dtu_port_states set alarm_active=true");
        var processor = panelProcessor();
        long poll = System.currentTimeMillis();
        // Protocol v3 3.4/3.5: an expected card that is no longer read is ILLEGAL with a null UID. The sample
        // is trusted and shown as an illegal unplug, but an empty UID must not clear an alarm that still
        // has an applied expectation.
        panelStatus(processor, ++poll, "{\"port_id\":1,\"status\":\"ILLEGAL\",\"jumper_uid\":null}");
        for (String table : List.of("dtu_port_states where port_id=1", "nms_patch_panel_ports where port_no=1")) {
            var row = jdbc.queryForMap("select raw_dtu_status,physical_status,alarm_active from " + table);
            assertEquals("ILLEGAL", row.get("raw_dtu_status"));
            assertEquals("DISCONNECTED", row.get("physical_status"));
            assertEquals(true, row.get("alarm_active"));
        }
        var rfid = new PortLinkStatusService(jdbc).statusesForRack(2L).get(0).rfid();
        assertEquals(PortStatusView.RfidDisplay.ILLEGAL_DISCONNECT, rfid.displayStatus());
        assertEquals("UNEXPECTED_DISCONNECT", rfid.abnormalReason());
        var detail = new com.smartpatch.panel.service.PortOverviewService(jdbc,
            new com.fasterxml.jackson.databind.ObjectMapper(), null, null, null).detail(2L);
        assertEquals("ILLEGAL_DISCONNECT", detail.get("state"));
        assertEquals(true, detail.get("telemetryKnown"));
        assertEquals(true, detail.get("alarmActive"));
        assertEquals("PANEL_DISCONNECTED",
            jdbc.queryForObject("select reason_code from planned_link_verifications where planned_link_id=1",String.class));
        // The expected card read again recovers the alarm.
        panelStatus(processor, ++poll,
            "{\"port_id\":1,\"status\":\"CONNECTED\",\"jumper_uid\":\"65C3893F751F5302\"}");
        for (String table : List.of("dtu_port_states where port_id=1", "nms_patch_panel_ports where port_no=1")) {
            assertEquals(false, jdbc.queryForObject("select alarm_active from " + table, Boolean.class));
        }
        assertEquals(PortStatusView.RfidDisplay.CORRECT,
            new PortLinkStatusService(jdbc).statusesForRack(2L).get(0).rfid().displayStatus());
    }

    private MqttMessageProcessor panelProcessor() {
        var config = mock(MqttClientConfigService.class);
        when(config.isCustomerAllowed("QA")).thenReturn(true);
        var publisher = mock(ApplicationEventPublisher.class);
        return new MqttMessageProcessor(jdbc, mock(com.smartpatch.panel.phase2.AlertService.class),
            new com.fasterxml.jackson.databind.ObjectMapper(), new MqttTopicRouter("线架系统"), config,
            mock(MqttDiscoveryTracker.class), mock(com.smartpatch.panel.service.DeviceManagementService.class), tracker,
            new PlannedLinkVerificationService(jdbc, events, publisher), publisher);
    }

    // Panel STATUS with port 1 as given and port 9 as an illegal insert (ILLEGAL with a card, protocol v3 3.5).
    private void panelStatus(MqttMessageProcessor processor, long sample, String port) {
        tx.executeWithoutResult(s -> processor.process("线架系统/QA/patchpanel/qa/PANEL_qa_3/status", """
            {"msg_id":"mixed_%d","timestamp":%d,"type":"STATUS","dtu_id":"qa","payload":{
             "panel_id":"PANEL_qa_3","address":3,"position":1,"online":true,"last_poll_time":%d,
             "ports":[%s,{"port_id":9,"status":"ILLEGAL","jumper_uid":"65C3A145751F5301"}]}}
            """.formatted(sample,sample,sample,port)));
    }

    @Test void panelStatusWithOnlyMsgIdDrivesConfirmedWriteAndResponse() {
        preparePanel();
        var config = mock(MqttClientConfigService.class);
        when(config.current()).thenReturn(new MqttRuntimeConfig(true, "", "", null, null, "线架系统",
            "QA", 1, List.of("QA"), 1, 60, true, false));
        when(config.isCustomerAllowed("QA")).thenReturn(true);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var gateway = mock(MqttGateway.class);
        var publisher = mock(ApplicationEventPublisher.class);
        var verification = new PlannedLinkVerificationService(jdbc, events, publisher);
        var commands = new NmsCommandDispatchService(jdbc, mapper,
            new CommandMqttService(jdbc, gateway, mapper, config), config, tracker, verification);
        var service = new NmsMappingSyncService(jdbc, mapper, commands, tracker, mock(NmsOperationAuditService.class));
        var processor = new MqttMessageProcessor(jdbc, mock(com.smartpatch.panel.phase2.AlertService.class), mapper,
            new MqttTopicRouter("线架系统"), config, mock(MqttDiscoveryTracker.class),
            mock(com.smartpatch.panel.service.DeviceManagementService.class), tracker, verification, publisher);
        var query = tx.execute(s -> service.queryHardware(1L,1L,null,"admin"));
        Long id = (Long)query.get("queryId");
        verify(gateway).publish(anyString(), contains("READ_PANEL_STATUS"), eq(1), eq(false));
        long poll = System.currentTimeMillis() + 1;
        tx.executeWithoutResult(s -> processor.process("线架系统/QA/patchpanel/qa/PANEL_qa_3/status", """
            {"msg_id":"fresh_01","timestamp":%d,"type":"STATUS","dtu_id":"qa","payload":{
             "panel_id":"PANEL_qa_3","address":3,"position":1,"online":true,"last_poll_time":%d,
             "ports":[{"port_id":1,"status":"CONNECTED","jumper_uid":"1122334455667788"}]}}
            """.formatted(poll,poll)));
        var preview = tx.execute(s -> service.hardwarePreview(1L,1L,id,"admin"));
        var ids = jdbc.queryForList("select id from nms_patch_panel_ports",Long.class);
        var confirmation = new NmsMappingSyncService.Confirmation(id,(UUID)preview.get("reviewId"),ids,false);
        var result = tx.execute(s -> service.syncAllForRackDtu(1L,1L,confirmation,"admin"));
        verify(gateway).publish(anyString(), argThat(json -> json.contains("SYNC_ALL_MAPPING")
            && json.contains("1122334455667788") && !json.contains("65C3893F751F5301")), eq(1), eq(false));
        String applied = "select applied_expected_jumper_uid from nms_patch_panel_ports";
        assertEquals("65C3893F751F5302",jdbc.queryForObject(applied,String.class));
        String msgId = jdbc.queryForObject("select mqtt_msg_id from commands where id=?",String.class,result.get("commandId"));
        tx.executeWithoutResult(s -> processor.process("线架系统/QA/dtu/qa/response", """
            {"msg_id":"done_01","timestamp":%d,"type":"RESPONSE","dtu_id":"qa","payload":{
             "original_msg_id":"%s","command":"SYNC_ALL_MAPPING","success":true,"result":{},"error_code":0,"error_message":null}}
            """.formatted(System.currentTimeMillis(),msgId)));
        assertEquals("1122334455667788",jdbc.queryForObject(applied,String.class));

        var statuses = new PortLinkStatusService(jdbc);
        assertEquals(PortStatusView.RfidDisplay.CORRECT, statuses.statusesForRack(2L).get(0).rfid().displayStatus());
        clearInvocations(gateway, publisher);
        long unplug = System.currentTimeMillis() + 100;
        tx.executeWithoutResult(s -> processor.process("线架系统/QA/patchpanel/qa/PANEL_qa_3/alarm", """
            {"msg_id":"alarm_unplug","timestamp":%d,"type":"ALARM","dtu_id":"qa","payload":{
             "panel_id":"PANEL_qa_3","port_id":1,"alarm_type":"ILLEGAL_DISCONNECT","severity":"CRITICAL",
             "expected_jumper_uid":"1122334455667788","actual_jumper_uid":null}}
            """.formatted(unplug)));
        assertEquals(PortStatusView.RfidDisplay.ILLEGAL_DISCONNECT, statuses.statusesForRack(2L).get(0).rfid().displayStatus());
        var changes = org.mockito.ArgumentCaptor.forClass(PortOverviewChanged.class);
        verify(publisher, atLeastOnce()).publishEvent(changes.capture());
        var realtime = new PortOverviewRealtimeService(jdbc, mock(PortOverviewEventBroadcaster.class), events);
        realtime.onChanged(changes.getAllValues().stream().filter(e -> "PORT_ALARM".equals(e.type())).findFirst().orElseThrow());
        verify(events).publish(eq(1L), eq("RFID_STATUS_CHANGED"), any());
        verify(events).publish(eq(2L), eq("RFID_STATUS_CHANGED"), any());
        tx.executeWithoutResult(s -> processor.process("线架系统/QA/patchpanel/qa/PANEL_qa_3/event", """
            {"msg_id":"restore_01","timestamp":%d,"type":"EVENT","dtu_id":"qa","payload":{
             "panel_id":"PANEL_qa_3","port_id":1,"event_type":"CONNECT","event_id":"evt_restore",
             "jumper_uid":"1122334455667788","previous_jumper_uid":null}}
            """.formatted(unplug + 1)));
        assertEquals(PortStatusView.RfidDisplay.CORRECT, statuses.statusesForRack(2L).get(0).rfid().displayStatus());
        verifyNoInteractions(gateway);
    }

    @Test void millisecondBoundaryKeepsAllPanelSamplesVisible() {
        preparePanel();
        jdbc.execute("""
            insert into ports(id,device_id,port_id,port_name,port_type)
            select n+2,2,n,n::text,'RJ45' from generate_series(2,24) n
            """);
        var processor = panelProcessor();
        var service = new PortLinkStatusService(jdbc);
        long start = System.currentTimeMillis();
        // Relative timings of the three U2 STATUS reports, with synthetic empty ports.
        for (int delta : List.of(0, 5372, 10468)) {
            long timestamp = start + delta;
            long poll = timestamp + (delta == 5372 ? 1 : 0);
            fullPanel(processor, timestamp, poll, "DISCONNECTED");
            var ports = service.statusesForRack(2L);
            assertEquals(24, ports.size());
            for (var port : ports) {
                assertEquals(poll, port.rfid().sampledAt());
                assertTrue(port.rfid().evidenceFresh());
            }
        }
    }

    @Test void invalidPollPreservesBothProjectionsAndAlarms() {
        preparePanel();
        var processor = panelProcessor();
        long start = System.currentTimeMillis();
        fullPanel(processor, start, start, "DISCONNECTED");
        for (String table : List.of("dtu_port_states", "nms_patch_panel_ports")) {
            jdbc.update("update " + table + " set alarm_active=true");
        }
        for (long offset : List.of(2L, 5000L, -start)) {
            long timestamp = start + (offset == 2 ? 10 : offset == 5000 ? 20 : 30);
            fullPanel(processor, timestamp, timestamp + offset, "UNKNOWN");
            for (String table : List.of("dtu_port_states", "nms_patch_panel_ports")) {
                assertEquals(24, jdbc.queryForObject("select count(*) from " + table
                    + " where physical_payload_timestamp=? and physical_status='DISCONNECTED' and alarm_active",
                    Integer.class, start));
            }
        }
    }

    private void fullPanel(MqttMessageProcessor processor, long timestamp, long poll, String status) {
        String ports = java.util.stream.IntStream.rangeClosed(1, 24)
            .mapToObj(id -> "{\"port_id\":" + id + ",\"status\":\"" + status + "\",\"jumper_uid\":null}")
            .collect(java.util.stream.Collectors.joining(","));
        tx.executeWithoutResult(s -> processor.process("线架系统/QA/patchpanel/qa/PANEL_qa_3/status", """
            {"msg_id":"full_%d","timestamp":%d,"type":"STATUS","dtu_id":"qa","payload":{
             "panel_id":"PANEL_qa_3","address":3,"position":1,"online":true,"last_poll_time":%d,"ports":[%s]}}
            """.formatted(timestamp, timestamp, poll, ports)));
    }
}
