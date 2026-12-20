package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.NmsMappingSyncService;
import com.smartpatch.panel.service.TemplateExcelImportService;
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
}
