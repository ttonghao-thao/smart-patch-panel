package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.model.dto.CadCandidateDeletion;
import com.smartpatch.panel.model.dto.CadRecognitionAdoption;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.impl.LocalStorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named = "CAD_TEST_POSTGRES_URL", matches = ".+")
class CadUploadPostgresTest {
    @TempDir Path root;

    private DriverManagerDataSource connection;
    private JdbcTemplate jdbc;
    private String schema;
    private long building;
    private ObjectMapper mapper;
    private CadImportProperties settings;
    private CadImportService imports;
    private CadParseQueue queue;
    private TransactionTemplate transactions;

    @BeforeEach
    void setup() {
        String url = System.getenv("CAD_TEST_POSTGRES_URL");
        String user = System.getenv("CAD_TEST_POSTGRES_USER");
        String password = System.getenv("CAD_TEST_POSTGRES_PASSWORD");
        connection = new DriverManagerDataSource(url, user, password);
        schema = "cad_test_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(connection).execute("create schema " + schema);
        connection.setSchema(schema);
        jdbc = new JdbcTemplate(connection);
        org.flywaydb.core.Flyway.configure().dataSource(connection).schemas(schema)
            .locations("classpath:db/final-schema").load().migrate();
        building = jdbc.queryForObject("insert into buildings (code,name) values ('QA','CAD QA') returning id", Long.class);
        mapper = new ObjectMapper();
        var storage = new StorageProperties();
        storage.setLocalPath(root.toString());
        settings = new CadImportProperties();
        settings.setQueueCapacity(1);
        var data = new CadRecognitionData(jdbc, mapper, storage);
        var audit = new NmsOperationAuditService(jdbc, mapper);
        imports = new CadImportService(jdbc, mapper, new LocalStorageService(storage), storage, settings,
            audit, data, new CadPlanPublication(jdbc, data, null, null, null, null, null));
        queue = new CadParseQueue(jdbc, mapper, settings, imports, data, audit);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(connection));
    }

    @AfterEach
    void cleanup() {
        if (connection != null && schema != null) {
            connection.setSchema(null);
            new JdbcTemplate(connection).execute("drop schema if exists " + schema + " cascade");
        }
    }

    @Test void deleteRecordProtectsQueueAndRetainsSource() {
        transactions.execute(status -> upload(queue, building));
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        assertEquals(409, assertThrows(ResponseStatusException.class, () ->
            transactions.executeWithoutResult(status -> imports.deleteRecord(job, "admin"))).getStatusCode().value());
        transactions.executeWithoutResult(status -> queue.cancel(job, "admin"));
        Path source = imports.sourcePath(job);
        transactions.executeWithoutResult(status -> imports.deleteRecord(job, "admin"));
        assertEquals(0, imports.list(null).size());
        assertEquals(0, imports.list(building).size());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> imports.detail(job)).getStatusCode().value());
        assertThrows(ResponseStatusException.class, () -> queue.progress(job));
        assertThrows(ResponseStatusException.class, () -> imports.lockJob(job));
        assertThrows(ResponseStatusException.class, () -> imports.jobMetadata(job));
        assertThrows(ResponseStatusException.class, () -> imports.sourcePath(job));
        assertEquals(true, java.nio.file.Files.exists(source));
    }

    @Test void concurrentQueueRejectionAndRollbackLeaveNoUntrackedUpload() throws Exception {
        var start = new CountDownLatch(1);
        var workers = Executors.newFixedThreadPool(4);
        try {
            var responses = new ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i = 0; i < 4; i++) {
                responses.add(workers.submit(() -> {
                    start.await();
                    try {
                        transactions.execute(status -> upload(queue, building));
                        return 200;
                    } catch (ResponseStatusException error) {
                        return error.getStatusCode().value();
                    }
                }));
            }
            start.countDown();
            var codes = new ArrayList<Integer>();
            for (var response : responses) codes.add(response.get(20, TimeUnit.SECONDS));
            assertEquals(List.of(200, 503, 503, 503), codes.stream().sorted().toList());
        } finally {
            workers.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_import_jobs", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_parse_runs where status = 'QUEUED'", Integer.class));
        assertEquals(1, uploadFiles());

        settings.setQueueCapacity(2);
        jdbc.execute("alter table cad_parse_runs add constraint cad_test_force_rollback check (job_id = "
            + jdbc.queryForObject("select id from cad_import_jobs", Long.class) + ")");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> transactions.execute(status -> upload(queue, building)));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_import_jobs", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_parse_runs", Integer.class));
        assertEquals(1, uploadFiles());
        try (var paths = Files.list(root)) {
            assertEquals(1, paths.count());
        }
        verifyWorkingCoordinates(jdbc, imports);
        verifyRecognitionAdoption(jdbc, imports, transactions, mapper);
        verifyAnchoredGeometry(jdbc, imports);
    }

    @Test void publicationPreviewCountsExcludedCandidatesAndRespectsSkippedFloors() {
        transactions.execute(status -> upload(queue, building));
        verifyWorkingCoordinates(jdbc, imports);
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        var publication = new CadPlanPublication(jdbc, null, null, null, null, null, null);
        jdbc.update("update cad_info_point_candidates set selected=false");
        var skipped = List.of(Map.of("action", "SKIP", "count", 1L));
        assertEquals(skipped, publication.preview(job).get("cad_info_point_candidates"));
        jdbc.update("update cad_info_point_candidates set selected=true, action='CREATE'");
        jdbc.update("update cad_floor_candidates set action='SKIP'");
        var preview = publication.preview(job);
        assertEquals(skipped, preview.get("cad_floor_candidates"));
        assertEquals(skipped, preview.get("cad_info_point_candidates"));
    }

    @Test void reviewListsOnlyExistingCodesFromThisDrawingUntilPublished() {
        transactions.execute(status -> upload(queue, building));
        verifyWorkingCoordinates(jdbc, imports);
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        jdbc.update("update cad_info_point_candidates set proposed_code='CAD-01'");
        jdbc.update("insert into info_points(code, name) values ('CAD-01', '点位'), ('OTHER-01', '其他点位')");
        assertEquals(List.of("CAD-01"), imports.detail(job).get("existingPointCodes"));
        jdbc.update("update cad_import_jobs set status='PUBLISHED'");
        assertEquals(List.of(), imports.detail(job).get("existingPointCodes"));
    }

    @Test void confirmsIncompleteDraftButBlocksPublicationAndRollsBackWrongScope() {
        transactions.execute(status -> upload(queue, building));
        verifyWorkingCoordinates(jdbc, imports);
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long floor = jdbc.queryForObject("select id from cad_floor_candidates", Long.class);
        long point = jdbc.queryForObject("select id from cad_info_point_candidates", Long.class);
        jdbc.update("update cad_import_jobs set status='NEEDS_REVIEW', review_version=1");
        jdbc.update("update cad_info_point_candidates set proposed_code='', confirmed=false");
        var wrong = Map.of("floorId", floor, "points", List.of(point + 1), "rooms", List.of());
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status ->
            imports.review(job, Map.of("reviewVersion", 1, "confirmation", wrong), "qa")));
        assertEquals(1, jdbc.queryForObject("select review_version from cad_import_jobs", Integer.class));
        var scope = Map.of("floorId", floor, "points", List.of(point), "rooms", List.of());
        var result = transactions.execute(status -> imports.review(job,
            Map.of("reviewVersion", 1, "confirmation", scope, "points", List.of(Map.of(
                "id", point, "proposedCode", "", "confirmed", true, "selected", true, "action", "CREATE",
                "serviceType", "DATA", "coordinateSheetId", jdbc.queryForObject("select id from cad_import_sheets", Long.class),
                "xPercent", 40, "yPercent", 70))), "qa"));
        assertEquals("NEEDS_REVIEW", result.get("status"));
        assertEquals(true, jdbc.queryForObject("select confirmed from cad_info_point_candidates", Boolean.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from info_points", Integer.class));
    }

    @Test void matchingFrameKeepsExistingMapAndReusesItsIdentityByDefault() {
        verifySameFramePublication(false);
    }

    @Test void updatedFrameRebindsPointsWithoutChangingIdentityOrCoordinates() {
        verifySameFramePublication(true);
    }

    private void verifySameFramePublication(boolean update) {
        transactions.execute(status -> upload(queue, building));
        verifyWorkingCoordinates(jdbc, imports);
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long floor = jdbc.queryForObject("select id from cad_floor_candidates", Long.class);
        long sheet = jdbc.queryForObject("select id from cad_import_sheets", Long.class);
        long target = jdbc.queryForObject("insert into floors(building_id,name,floor_no) values (?,'一层',1) returning id", Long.class, building);
        usePreview("new.svg");
        long old = jdbc.queryForObject("""
            insert into map_assets(floor_id,file_name,file_url,source_sheet_id,checksum_sha256,bounds_json)
            select ?, 'old', '/old.svg', s.id, j.checksum_sha256, s.bounds_json
            from cad_import_sheets s join cad_import_jobs j on j.id=s.job_id returning id
            """, Long.class, target);
        long point = jdbc.queryForObject("""
            insert into info_points(floor_id, map_asset_id, code, name, x_percent, y_percent)
            values (?, ?, 'OLD-1', '现有点', 24, 68) returning id
            """, Long.class, target, old);
        jdbc.update("update cad_import_jobs set status='NEEDS_REVIEW', review_version=1");
        jdbc.update("update cad_info_point_candidates set selected=false, action='SKIP'");
        var mapping = new java.util.HashMap<String, Object>(Map.of("id", floor, "action", "MATCH", "targetFloorId", target,
            "proposedName", "一层", "proposedFloorNo", 1, "primarySheetId", sheet, "selected", true,
            "mappingAcknowledged", true, "expectedMapId", old));
        if (update) mapping.put("mapPolicy", "UPDATE");
        transactions.execute(status -> imports.review(job, Map.of("reviewVersion", 1, "floors", List.of(mapping)), "qa"));
        assertEquals("[]", imports.previewPublish(job).get("issues").toString());
        transactions.execute(status -> imports.publish(job, 2L, "qa", Map.of()));
        assertEquals(update ? 2 : 1, jdbc.queryForObject("select count(*) from map_assets", Integer.class));
        assertEquals(!update, jdbc.queryForObject("select is_active from map_assets where id=?", Boolean.class, old));
        assertEquals(true, jdbc.queryForObject("""
            select m.is_active and p.x_percent=24 and p.y_percent=68 and p.code='OLD-1'
            from info_points p join map_assets m on m.id=p.map_asset_id where p.id=?
            """, Boolean.class, point));
    }

    @Test void mapPlanBindsExistingVersionBlocksUnknownCoordinatesAndProtectsPublish() {
        transactions.execute(status -> upload(queue, building));
        verifyWorkingCoordinates(jdbc, imports);
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long floor = jdbc.queryForObject("select id from cad_floor_candidates", Long.class);
        long sheet = jdbc.queryForObject("select id from cad_import_sheets", Long.class);
        long target = jdbc.queryForObject("insert into floors(building_id,name,floor_no) values (?,'一层',1) returning id", Long.class, building);
        long old = jdbc.queryForObject("insert into map_assets(floor_id,file_name,file_url) values (?,'old','/old') returning id", Long.class, target);
        usePreview("new.svg");
        jdbc.update("update cad_import_jobs set status='NEEDS_REVIEW', review_version=1");
        jdbc.update("update cad_info_point_candidates set selected=false, action='SKIP'");
        var mapping = new java.util.HashMap<String, Object>(Map.of("id", floor, "action", "MATCH", "targetFloorId", target,
            "proposedName", "一层", "proposedFloorNo", 1, "primarySheetId", sheet, "selected", true,
            "mappingAcknowledged", true, "expectedMapId", old));
        var keep = transactions.execute(status -> imports.review(job, Map.of("reviewVersion", 1, "floors", List.of(mapping)), "qa"));
        assertEquals("NEEDS_REVIEW", keep.get("status"));
        assertEquals(true, imports.previewPublish(job).get("issues").toString().contains("坐标一致"));
        mapping.put("mapPolicy", "UPDATE");
        transactions.execute(status -> imports.review(job, Map.of("reviewVersion", 2, "floors", List.of(mapping)), "qa"));
        assertEquals("[]", imports.previewPublish(job).get("issues").toString());
        jdbc.update("insert into map_assets(floor_id,file_name,file_url) values (?,'changed','/changed')", target);
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.publish(job, 3L, "qa", Map.of())));
        assertEquals(0, jdbc.queryForObject("select count(*) from cad_publish_batches", Integer.class));
        jdbc.update("delete from map_assets where file_name='changed'");
        transactions.execute(status -> imports.publish(job, 3L, "qa", Map.of()));
        assertEquals(false, jdbc.queryForObject("select is_active from map_assets where id=?", Boolean.class, old));
        assertEquals("/uploads/new.svg", jdbc.queryForObject("select file_url from map_assets where is_active", String.class));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.publish(job, 3L, "qa", Map.of())));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_publish_batches", Integer.class));
    }

    @Test void scaleIsCopiedAtPublicationAndRecalibrationOnlyChangesTheActiveMap() {
        long job = prepareTwoFloors();
        jdbc.update("update cad_import_jobs set summary_json=summary_json || '{\"units\":\"MILLIMETER\"}'::jsonb");
        jdbc.update("update cad_import_sheets set layout_name='Model'");
        long sheet = jdbc.queryForObject("select min(id) from cad_import_sheets", Long.class);
        long floor = jdbc.queryForObject("select id from cad_floor_candidates where primary_sheet_id=?", Long.class, sheet);
        var input = Map.<String,Object>of("reviewVersion", 1, "sheetId", sheet, "knownMeters", 12,
            "x1", 10, "y1", 30, "x2", 70, "y2", 30);
        var draft = transactions.execute(status -> imports.calibrateSheet(job, input, "qa"));
        var sheets = CadRecognitionData.rows(draft.get("sheets"));
        assertEquals(20., ((Map<?,?>) sheets.get(0).get("scale")).get("widthMeters"));
        assertEquals(.01, ((Map<?,?>) sheets.get(1).get("scale")).get("widthMeters"));
        assertThrows(ResponseStatusException.class, () -> imports.calibrateSheet(job, input, "qa"));
        transactions.execute(status -> imports.publish(job, 2L, "qa", Map.of(), floor));
        long map = jdbc.queryForObject("select id from map_assets", Long.class);
        assertEquals(20., imports.mapScale(map).get("widthMeters"));
        var request = Map.<String,Object>of("method","UNIT","unit","METER","revision",0,"versionNo",1);
        transactions.execute(status -> imports.calibrateMap(map, request, "qa"));
        assertEquals(10., imports.mapScale(map).get("widthMeters"));
        assertThrows(ResponseStatusException.class, () -> imports.calibrateMap(map, request, "qa"));
        var restore = Map.<String,Object>of("method","AUTO","revision",1,"versionNo",1);
        transactions.execute(status -> imports.calibrateMap(map, restore, "qa"));
        assertEquals(.01, imports.mapScale(map).get("widthMeters"));
        assertEquals(20., ((Map<?,?>) CadRecognitionData.rows(imports.detail(job).get("sheets")).get(0).get("scale")).get("widthMeters"));
        assertEquals(1, jdbc.queryForObject("select count(*) from info_points where x_percent=25 and y_percent=35 and map_asset_id=?",Integer.class,map));
        jdbc.update("update map_assets set is_active=false");
        assertThrows(ResponseStatusException.class, () -> imports.calibrateMap(map, Map.of("revision",2,"versionNo",1,"method","AUTO"), "qa"));
    }

    @Test void uploadedRasterRequiresImageDimensionsAndDoesNotInheritPriorScale() {
        long map = jdbc.queryForObject("insert into map_assets(file_name,file_url) values ('plan','/test.png') returning id", Long.class);
        assertEquals(false, imports.mapScale(map).containsKey("widthMeters"));
        var input = new java.util.HashMap<String,Object>(Map.of("versionNo",1,"revision",0,
            "x1",0,"y1",0,"x2",100,"y2",0,"knownMeters",6));
        assertThrows(ResponseStatusException.class, () -> imports.calibrateMap(map,input,"qa"));
        input.put("imageWidth",1200);
        input.put("imageHeight",600);
        transactions.execute(status -> imports.calibrateMap(map,input,"qa"));
        assertEquals(3., imports.mapScale(map).get("heightMeters"));
        long replacement = jdbc.queryForObject("insert into map_assets(file_name,file_url) values ('new','/new.png') returning id", Long.class);
        assertEquals(false, imports.mapScale(replacement).containsKey("heightMeters"));
    }

    private void usePreview(String name) {
        try {
            Files.writeString(root.resolve(name), "<svg xmlns=\"http://www.w3.org/2000/svg\"><path d=\"M0 0L1 2\"/></svg>");
            jdbc.update("update cad_import_sheets set preview_url=?", "/uploads/" + name);
        } catch (IOException error) {
            throw new AssertionError(error);
        }
    }

    @Test void emptyPreviewBlocksOnlyItsFloorAndRepairKeepsReviewAndPublishedMap() throws IOException {
        long job = prepareTwoFloors();
        var floors = jdbc.queryForList("select id from cad_floor_candidates order by id", Long.class);
        long sheet = jdbc.queryForObject("select max(id) from cad_import_sheets", Long.class);
        Files.writeString(root.resolve("blank.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect fill-opacity=\"0\"/><g/></svg>");
        jdbc.update("update cad_import_sheets set preview_url='/uploads/blank.svg' where id=?", sheet);
        assertTrue(imports.previewPublish(job, floors.get(1)).get("issues").toString().contains("底图无绘图内容"));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(tx -> imports.publish(job, 1L, "qa", Map.of(), floors.get(1))));
        transactions.execute(tx -> imports.publish(job, 1L, "qa", Map.of(), floors.get(0)));
        var saved = jdbc.queryForList("select id,proposed_name,confirmed from cad_room_candidates order by id");
        var points = jdbc.queryForList("select id,room_candidate_id,confirmed,x_percent,y_percent from cad_info_point_candidates order by id");
        assertThrows(ResponseStatusException.class, () -> transactions.executeWithoutResult(tx -> queue.repairPreview(job, sheet, 1, "qa")));
        transactions.executeWithoutResult(tx -> queue.repairPreview(job, sheet, 2, "qa"));
        var run = transactions.execute(tx -> queue.claimOrResume());
        var fresh = floorSheet(2);
        fresh.put("previewUrl", "/uploads/map.svg");
        transactions.executeWithoutResult(tx -> queue.complete(run, Map.of("sheets", List.of(fresh))));
        assertEquals(saved, jdbc.queryForList("select id,proposed_name,confirmed from cad_room_candidates order by id"));
        assertEquals(points, jdbc.queryForList("select id,room_candidate_id,confirmed,x_percent,y_percent from cad_info_point_candidates order by id"));
        assertEquals(1, jdbc.queryForObject("select count(*) from map_assets", Integer.class));
        assertEquals("[]", imports.previewPublish(job, floors.get(1)).get("issues").toString());
        transactions.execute(tx -> imports.publish(job, 3L, "qa", Map.of(), floors.get(1)));
        assertEquals(2, jdbc.queryForObject("select count(*) from map_assets", Integer.class));
    }

    @Test void previewRepairRejectsChangedBoundsAndRestoresReviewOnFailureOrCancellation() throws IOException {
        long job = prepareTwoFloors();
        long sheet = jdbc.queryForObject("select min(id) from cad_import_sheets", Long.class);
        assertThrows(ResponseStatusException.class, () -> transactions.executeWithoutResult(tx -> queue.repairPreview(job, sheet, 1, "qa")));
        jdbc.update("update cad_import_sheets set preview_url='/uploads/missing.svg' where id=?", sheet);
        transactions.executeWithoutResult(tx -> queue.repairPreview(job, sheet, 1, "qa"));
        transactions.executeWithoutResult(tx -> queue.cancel(job, "qa"));
        assertEquals("NEEDS_REVIEW", imports.detail(job).get("status"));
        transactions.executeWithoutResult(tx -> queue.repairPreview(job, sheet, 2, "qa"));
        var run = transactions.execute(tx -> queue.claimOrResume());
        var fresh = floorSheet(1);
        fresh.put("previewUrl", "/uploads/map.svg");
        fresh.put("bounds", Map.of("minX", 0, "maxX", 11, "minY", 0, "maxY", 10));
        assertThrows(ResponseStatusException.class, () -> transactions.executeWithoutResult(tx ->
            queue.complete(run, Map.of("sheets", List.of(fresh)))));
        transactions.executeWithoutResult(tx -> queue.fail(run, "图框范围发生变化"));
        assertEquals("NEEDS_REVIEW", imports.detail(job).get("status"));
        assertEquals("/uploads/missing.svg", jdbc.queryForObject("select preview_url from cad_import_sheets where id=?", String.class, sheet));
    }

    private long prepareTwoFloors() {
        transactions.execute(status -> upload(queue, building));
        var run = transactions.execute(status -> queue.claimOrResume());
        transactions.executeWithoutResult(status -> queue.complete(run,
            new java.util.HashMap<>(Map.of("sheets", List.of(floorSheet(1), floorSheet(2)), "sourceFormat", "ASCII_DXF", "dxfVersion", "AC1021"))));
        jdbc.update("update buildings set floor_count=2");
        jdbc.update("update cad_import_jobs set review_version=1");
        usePreview("map.svg");
        jdbc.update("""
            insert into cad_room_candidates(job_id,floor_candidate_id,source_text,proposed_code,proposed_name,
                coordinate_sheet_id,x_percent,y_percent,confirmed)
            select job_id,id,'R','R'||id,'房间'||id,primary_sheet_id,20,30,true from cad_floor_candidates
            """);
        jdbc.update("""
            insert into cad_info_point_candidates(job_id,floor_candidate_id,room_candidate_id,proposed_code,
                coordinate_sheet_id,x_percent,y_percent,confirmed)
            select r.job_id,r.floor_candidate_id,r.id,'P'||f.proposed_floor_no,r.coordinate_sheet_id,25,35,f.proposed_floor_no=1
            from cad_room_candidates r join cad_floor_candidates f on f.id=r.floor_candidate_id
            """);
        return run.jobId();
    }

    @Test void legacyMeasurementCannotBePublishedAsAConfirmedNameButManualEditsSurvive() {
        long job = prepareTwoFloors();
        long floor = jdbc.queryForObject("select min(id) from cad_floor_candidates", Long.class);
        jdbc.update("update cad_room_candidates set source_text='37.15', proposed_name='37.15' where floor_candidate_id=?", floor);
        assertTrue(imports.previewPublish(job, floor).get("issues").toString().contains("疑似面积"));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(tx -> imports.publish(job, 1L, "qa", Map.of(), floor)));
        jdbc.update("update cad_room_candidates set proposed_name='B201' where floor_candidate_id=?", floor);
        transactions.execute(tx -> imports.publish(job, 1L, "qa", Map.of(), floor));
        assertEquals("B201", jdbc.queryForObject("select name from rooms", String.class));
    }

    @Test void mapOnlyKeepsPendingCandidatesOutOfAssetsAndPlans() {
        long job = prepareTwoFloors();
        long floor = jdbc.queryForObject("select min(id) from cad_floor_candidates", Long.class);
        jdbc.update("update cad_room_candidates set confirmed=false, proposed_name='待命名空间'");
        jdbc.update("update cad_info_point_candidates set confirmed=false, room_candidate_id=null, proposed_code='OLD'");
        jdbc.update("insert into info_points(code,name) values ('OLD','原有点位')");
        jdbc.update("""
            insert into cad_route_candidates(sheet_id,engine_key,payload,decision)
            select primary_sheet_id,'path','{}','{"action":"PLAN"}' from cad_floor_candidates where id=?
            """, floor);
        var preview = imports.previewPublish(job, floor);
        assertEquals(List.of(), preview.get("issues"));
        var changes = (Map<?, ?>) preview.get("changes");
        assertEquals(List.of(Map.of("action","PENDING","count",1L)), changes.get("cad_info_point_candidates"));
        assertEquals(List.of(Map.of("action","SKIP","count",1L)), changes.get("ROUTE"));
        transactions.execute(status -> imports.publish(job, 1L, "qa", Map.of(), floor));
        assertEquals(1, jdbc.queryForObject("select count(*) from map_assets where is_active", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from rooms", Integer.class));
        assertEquals("OLD", jdbc.queryForObject("select code from info_points", String.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from cad_floor_plan_features", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_info_point_candidates where selected and not confirmed", Integer.class));
    }

    @Test void onlyConfirmedRowsParticipateInDuplicateAndOwnershipChecks() {
        long job = prepareTwoFloors();
        long floor = jdbc.queryForObject("select min(id) from cad_floor_candidates", Long.class);
        jdbc.update("update cad_room_candidates set confirmed=false where floor_candidate_id=?",floor);
        var blocked = imports.previewPublish(job, floor);
        assertTrue(blocked.get("issues").toString().contains("已确认房间"));
        assertEquals(jdbc.queryForList("select id from cad_info_point_candidates where confirmed", Long.class),
            blocked.get("blockingPointIds"));
        jdbc.update("update cad_room_candidates set confirmed=true");
        jdbc.update("""
            insert into cad_info_point_candidates(job_id,floor_candidate_id,proposed_code)
            select job_id,floor_candidate_id,proposed_code from cad_info_point_candidates where floor_candidate_id=?
            """, floor);
        assertEquals(List.of(), imports.previewPublish(job, floor).get("issues"));
        transactions.execute(status -> imports.publish(job, 1L, "qa", Map.of(), floor));
        assertEquals("P1", jdbc.queryForObject("select code from info_points", String.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from rooms", Integer.class));
    }

    @Test void generatedIdsFollowFinalFloorAcrossEditsAndPreserveManualCodes() {
        long job = prepareTwoFloors();
        var floor = CadRecognitionData.rows(imports.detail(job).get("floors")).get(0);
        jdbc.update("""
            update cad_info_point_candidates set source_sheet_id=coordinate_sheet_id, cad_local_id='D31',
                service_type='DATA', proposed_code='QA-F1-DATA-D31',confirmed=false where floor_candidate_id=?
            """, floor.get("id"));
        jdbc.update("""
            insert into cad_info_point_candidates(job_id,floor_candidate_id,source_sheet_id,cad_local_id,proposed_code)
            select job_id,id,primary_sheet_id,'D32','MANUAL-F1-D32' from cad_floor_candidates where id=?
            """, floor.get("id"));
        floor.put("proposedFloorNo", 2);
        transactions.execute(status -> imports.review(job, Map.of("reviewVersion",1,"floors",List.of(floor)), "qa"));
        assertEquals("QA-F2-DATA-D31", jdbc.queryForObject("select proposed_code from cad_info_point_candidates where cad_local_id='D31'",String.class));
        jdbc.update("update cad_info_point_candidates set proposed_code='QA-F1-DATA-D31', confirmed=true where cad_local_id='D31'");
        var legacy = CadRecognitionData.rows(imports.detail(job).get("floors")).get(0);
        assertEquals("QA-F2-DATA-D31", CadRecognitionData.rows(legacy.get("points")).get(0).get("floorAdjustedCode"));
        assertTrue(imports.previewPublish(job, (Long) floor.get("id")).get("issues").toString().contains("原楼层"));
        floor.put("proposedFloorNo", -1);
        transactions.execute(status -> imports.review(job, Map.of("reviewVersion",2,"floors",List.of(floor)), "qa"));
        assertEquals("QA-B1-DATA-D31", jdbc.queryForObject("select proposed_code from cad_info_point_candidates where cad_local_id='D31'",String.class));
        assertEquals("MANUAL-F1-D32", jdbc.queryForObject("select proposed_code from cad_info_point_candidates where cad_local_id='D32'",String.class));
    }

    @Test void publishesOneFloorImmediatelyThenReviewsAndPublishesTheOther() {
        long job = prepareTwoFloors();
        var ids = jdbc.queryForList("select id from cad_floor_candidates order by proposed_floor_no", Long.class);
        assertEquals("[]", imports.previewPublish(job, ids.get(0)).get("issues").toString());
        var partial = transactions.execute(status -> imports.publish(job, 1L, "qa", Map.of(), ids.get(0)));
        assertEquals("READY_TO_PUBLISH", partial.get("status"));
        assertEquals(1, jdbc.queryForObject("select count(*) from floors", Integer.class));
        assertEquals("P1", jdbc.queryForObject("""
            select p.code from info_points p join rooms r on r.id=p.room_id join floors f on f.id=r.floor_id
            join map_assets m on m.floor_id=f.id and m.id=p.map_asset_id and m.is_active
            where f.floor_no=1 and p.floor_id=f.id and p.x_percent=25
            """, String.class));
        assertNotNull(CadRecognitionData.rows(partial.get("floors")).get(0).get("publishedFloorId"));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.publish(job, 2L, "qa", Map.of(), ids.get(0))));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.publish(job, 1L, "qa", Map.of(), ids.get(1))));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.review(job,
            Map.of("reviewVersion", 2, "floors", List.of(Map.of("id", ids.get(0)))), "qa")));
        var second = CadRecognitionData.rows(partial.get("floors")).get(1);
        var point = CadRecognitionData.rows(second.get("points")).get(0);
        jdbc.update("update cad_info_point_candidates set room_candidate_id=null where id=?", point.get("id"));
        point.put("confirmed", true);
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.review(job, Map.of(
            "reviewVersion", 2, "points", List.of(point), "confirmation", Map.of("floorId", ids.get(1),
                "roomCandidateId", 999L, "points", List.of(point.get("id")), "rooms", List.of())), "qa")));
        assertEquals(0, jdbc.queryForObject("select count(*) from cad_info_point_candidates where id=? and confirmed", Integer.class, point.get("id")));
        transactions.execute(status -> imports.review(job, Map.of("reviewVersion", 2, "points", List.of(point),
            "confirmation", Map.of("floorId", ids.get(1), "roomCandidateId", point.get("roomCandidateId"), "points", List.of(point.get("id")), "rooms", List.of())), "qa"));
        var result = transactions.execute(status -> imports.publish(job, 3L, "qa", Map.of(), ids.get(1)));
        assertEquals("PUBLISHED", result.get("status"));
        for (String table : List.of("floors", "rooms", "info_points", "map_assets", "cad_publish_batches")) {
            assertEquals(2, jdbc.queryForObject("select count(*) from " + table, Integer.class));
        }
    }

    @Test void isolatesPlanningFeaturesAndCapacityAcrossFloorBatches() {
        long job = prepareTwoFloors();
        var ids = jdbc.queryForList("select id from cad_floor_candidates order by proposed_floor_no", Long.class);
        jdbc.update("update buildings set floor_count=1");
        jdbc.update("update cad_info_point_candidates set confirmed=true");
        jdbc.update("""
            insert into cad_route_candidates(sheet_id,engine_key,payload,decision)
            select primary_sheet_id,'path','{}', case when proposed_floor_no=1 then '{"action":"PLAN"}'::jsonb
                else jsonb_build_object('action','PLAN','floorCandidateId',id) end from cad_floor_candidates
            """);
        var preview = imports.previewPublish(job, ids.get(0));
        assertEquals(List.of(ids.get(0)), preview.get("floorCandidateIds"));
        assertEquals(List.of(Map.of("action", "PLAN", "count", 1L)), ((Map<?, ?>) preview.get("changes")).get("ROUTE"));
        transactions.execute(status -> imports.publish(job, 1L, "qa", Map.of(), ids.get(0)));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_floor_plan_features", Integer.class));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.publish(job, 2L, "qa", Map.of(), ids.get(1))));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.publish(job, 2L, "qa", Map.of())));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.deleteCandidate(job, "ROOM",
            jdbc.queryForObject("select id from cad_room_candidates where floor_candidate_id=?", Long.class, ids.get(0)), 2L, "qa")));
        transactions.execute(status -> imports.adjustFloorCapacity(job, Map.of("reviewVersion", 2,
            "expectedFloorCount", 1, "floorCount", 2), "qa"));
        transactions.execute(status -> imports.publish(job, 3L, "qa", Map.of(), ids.get(1)));
        assertEquals(List.of(1, 2), jdbc.queryForList("""
            select f.floor_no from cad_floor_plan_features p join floors f on f.id=p.floor_id
            join cad_floor_candidates c on c.primary_sheet_id=p.sheet_id where f.floor_no=c.proposed_floor_no order by 1
            """, Integer.class));
    }

    @Test void lateFailureRollsBackOnlyTheSelectedFloor() {
        long job = prepareTwoFloors();
        var ids = jdbc.queryForList("select id from cad_floor_candidates order by proposed_floor_no", Long.class);
        transactions.execute(status -> imports.publish(job, 1L, "qa", Map.of(), ids.get(0)));
        jdbc.update("update cad_info_point_candidates set confirmed=true where proposed_code='P2'");
        jdbc.execute("alter table info_points add constraint simulate_conflict check (code <> 'P2')");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> transactions.execute(status ->
            imports.publish(job, 2L, "qa", Map.of(), ids.get(1))));
        for (String table : List.of("floors", "rooms", "info_points", "map_assets", "cad_publish_batches")) {
            assertEquals(1, jdbc.queryForObject("select count(*) from " + table, Integer.class));
        }
        assertEquals(2, jdbc.queryForObject("select review_version from cad_import_jobs", Integer.class));
        assertEquals("P1", jdbc.queryForObject("select code from info_points", String.class));
    }

    @Test void registeredFloorCanBeReviewedWhileLaterFloorsAppendWithoutOverwritingIt() {
        transactions.execute(status -> upload(queue, building));
        var run = transactions.execute(status -> queue.claimOrResume());
        long job = run.jobId();
        var first = floorSheet(1);
        var second = floorSheet(2);
        var partial = Map.<String, Object>of("parseToken", run.token(), "sheets", List.of(first));
        transactions.executeWithoutResult(status -> imports.stageFloor(job, run.token(), partial));
        var detail = imports.detail(job);
        assertEquals(true, detail.get("earlyReview"));
        var floor = CadRecognitionData.rows(detail.get("floors")).get(0);
        floor.put("proposedName", "人工楼层");
        var draft = Map.<String, Object>of("reviewVersion", detail.get("reviewVersion"), "floors", List.of(floor));
        var review = transactions.execute(status -> imports.review(job, draft, "qa"));
        assertEquals("PARSING", review.get("status"));
        assertThrows(ResponseStatusException.class, () -> transactions.execute(status -> imports.review(job, draft, "qa")));
        transactions.executeWithoutResult(status -> imports.stageFloor(job, run.token(), partial));
        transactions.executeWithoutResult(status -> imports.stageFloor(job, run.token(),
            Map.of("parseToken", run.token(), "sheets", List.of(second))));
        transactions.executeWithoutResult(status -> imports.saveParseResult(job, run.token(),
            Map.of("sheets", List.of(first, second), "sourceFormat", "ASCII_DXF", "dxfVersion", "AC1021")));
        assertEquals(List.of("人工楼层", "2层"), jdbc.queryForList(
            "select proposed_name from cad_floor_candidates order by id", String.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_import_sheets", Integer.class));
        assertEquals("NEEDS_REVIEW", imports.detail(job).get("status"));
    }

    @Test void scopedRetryAfterFailureKeepsReviewedFloorAndOffersMissingSheet() {
        transactions.execute(status -> upload(queue, building));
        var run = transactions.execute(status -> queue.claimOrResume());
        long job = run.jobId();
        transactions.executeWithoutResult(status -> imports.stageFloor(job, run.token(),
            Map.of("parseToken", run.token(), "sheets", List.of(floorSheet(1)))));
        transactions.executeWithoutResult(status -> queue.fail(run, "测试中断"));
        var detail = imports.detail(job);
        assertEquals(true, detail.get("earlyReview"));
        var floor = CadRecognitionData.rows(detail.get("floors")).get(0);
        floor.put("proposedName", "一楼复核");
        transactions.execute(status -> imports.review(job,
            Map.of("reviewVersion", detail.get("reviewVersion"), "floors", List.of(floor)), "qa"));
        transactions.executeWithoutResult(status -> queue.retry(job, "qa", List.of(2)));
        var retry = transactions.execute(status -> queue.claimOrResume());
        var parsed = new java.util.HashMap<String, Object>();
        parsed.put("requestedFloors", List.of(2));
        parsed.put("sheets", List.of(floorSheet(2)));
        transactions.executeWithoutResult(status -> imports.saveParseResult(job, retry.token(), parsed));
        assertEquals(Map.of("sheets", List.of(Map.of("sheetKey", "sheet2", "state", "ADDED"))), parsed.get("reparseDiff"));
        assertEquals(List.of("一楼复核"), jdbc.queryForList("select proposed_name from cad_floor_candidates", String.class));
    }

    private Map<String, Object> floorSheet(int n) {
        return new java.util.HashMap<>(Map.of("key", "sheet" + n, "floorKey", "F" + n, "isPlan", true,
            "primary", true, "floorLabel", n + "层", "floorName", n + "层", "floorNo", n,
            "title", "平面图", "bounds", Map.of("minX", 0, "minY", 0, "maxX", 10, "maxY", 10)));
    }

    @Test void deleteCandidatesKeepsDependentsAndProtectsReviewVersion() {
        transactions.execute(status -> upload(queue, building));
        verifyWorkingCoordinates(jdbc, imports);
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long point = jdbc.queryForObject("select id from cad_info_point_candidates", Long.class);
        long room = jdbc.queryForObject("""
            insert into cad_room_candidates(job_id, floor_candidate_id, proposed_code, proposed_name, source_text)
            select job_id, id, 'R1', 'Room', 'Room' from cad_floor_candidates returning id
            """, Long.class);
        jdbc.update("""
            insert into cad_room_geometries(room_candidate_id, space_type, coordinate_sheet_id)
            select ?, 'UNKNOWN', id from cad_import_sheets
            """, room);
        jdbc.update("update cad_info_point_candidates set room_candidate_id = ?, confirmed = true", room);
        jdbc.update("""
            insert into cad_candidate_evidence values (?, 'ROOM', ?, 'LOW', '{}'), (?, 'POINT', ?, 'LOW', '{}')
            """, job, room, job, point);
        jdbc.update("update cad_import_jobs set status='READY_TO_PUBLISH', review_version=5");
        assertEquals(400, rejected(job, "SHEET", room, 5));
        assertEquals(409, rejected(job, "ROOM", room + 1, 5));
        assertEquals(409, rejected(job, "ROOM", room, 4));
        jdbc.update("""
            insert into cad_cabinet_candidates(sheet_id, engine_key, payload, decision)
            select id, 'rack', '{}', jsonb_build_object('action','CREATE','roomCandidateId',?) from cad_import_sheets
            """, room);
        assertEquals(409, rejected(job, "ROOM", room, 5));
        jdbc.update("update cad_cabinet_candidates set decision = decision || jsonb_build_object('action','SKIP')");
        jdbc.execute("alter table nms_operation_logs add constraint reject_delete check (action <> 'CAD_CANDIDATE_DELETE')");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> transactions.execute(status -> imports.deleteCandidate(job, "ROOM", room, 5L, "admin")));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_room_geometries", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_candidate_evidence", Integer.class));
        assertEquals(true, jdbc.queryForObject("select room_candidate_id = ? and confirmed from cad_info_point_candidates", Boolean.class, room));
        jdbc.execute("alter table nms_operation_logs drop constraint reject_delete");
        var updated = transactions.execute(status -> imports.deleteCandidate(job, "ROOM", room, 5L, "admin"));
        assertEquals(6L, updated.get("reviewVersion"));
        assertEquals("NEEDS_REVIEW", updated.get("status"));
        assertEquals(0, ((Map<?, ?>) updated.get("summary")).get("roomCandidates"));
        assertEquals(0, jdbc.queryForObject("select count(*) from cad_room_geometries", Integer.class));
        assertEquals("POINT", jdbc.queryForObject("select candidate_type from cad_candidate_evidence", String.class));
        assertEquals(true, jdbc.queryForObject("select decision->>'roomCandidateId' is null from cad_cabinet_candidates", Boolean.class));
        assertEquals(true, jdbc.queryForObject("""
            select room_candidate_id is null and not confirmed and review_protected from cad_info_point_candidates
            """, Boolean.class));
        assertEquals(409, rejected(job, "POINT", point, 5));
        jdbc.update("""
            insert into cad_info_point_candidates(job_id, floor_candidate_id, proposed_code, action, merged_into_id)
            select job_id, id, 'D2', 'SKIP', ? from cad_floor_candidates
            """, point);
        transactions.execute(status -> imports.deleteCandidate(job, "POINT", point, 6L, "admin"));
        assertEquals(true, jdbc.queryForObject("""
            select proposed_code='D2' and merged_into_id is null and action='CREATE' and not confirmed and review_protected
            from cad_info_point_candidates
            """, Boolean.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from cad_candidate_evidence", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from nms_operation_logs where action='CAD_CANDIDATE_DELETE'", Integer.class));
        jdbc.update("update cad_import_jobs set status='PUBLISHED'");
        assertEquals(409, rejected(job, "POINT", point, 7));
    }

    @Test void batchDeletionPreviewsBlockedCandidatesAndRemovesTheRestInOneTransaction() {
        transactions.execute(status -> upload(queue, building));
        verifyWorkingCoordinates(jdbc, imports);
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long point = jdbc.queryForObject("select id from cad_info_point_candidates", Long.class);
        long wiring = room(job, "R1", "弱电间"), office = room(job, "R2", "办公室");
        long detached = jdbc.queryForObject("""
            insert into cad_info_point_candidates(job_id, floor_candidate_id, proposed_code, room_candidate_id, confirmed)
            select ?, id, 'D2', ?, true from cad_floor_candidates returning id
            """, Long.class, job, office);
        jdbc.update("update cad_info_point_candidates set room_candidate_id = ?, confirmed = true where id = ?", wiring, point);
        jdbc.update("update cad_import_jobs set status='READY_TO_PUBLISH', review_version=5");
        jdbc.update("""
            insert into cad_cabinet_candidates(sheet_id, engine_key, payload, decision)
            select id, 'rack', '{}', jsonb_build_object('action','CREATE','roomCandidateId',?) from cad_import_sheets
            """, wiring);
        var request = new CadCandidateDeletion(5L, List.of(item("ROOM", wiring), item("ROOM", office),
            item("POINT", point), item("ROOM", 999)));
        var preview = transactions.execute(status -> imports.previewCandidateDeletion(job, request));
        assertEquals(5L, preview.get("reviewVersion"));
        assertEquals(List.of("R2", "D1"), codes(preview.get("deletable")));
        assertEquals(List.of("该房间已用于新建机柜，请先调整机柜归属或处理方式并保存复核", "复核数据已变化，请刷新后重试"),
            ((List<Map<String, Object>>) preview.get("blocked")).stream().map(row -> row.get("reason")).toList());
        assertEquals(1, preview.get("affectedPoints"));
        assertEquals(5L, jdbc.queryForObject("select review_version from cad_import_jobs where id = ?", Long.class, job));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_room_candidates", Integer.class));
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> transactions.execute(status ->
            imports.previewCandidateDeletion(job, new CadCandidateDeletion(5L, List.of(item("ROOM", office), item("ROOM", office))))))
            .getStatusCode().value());
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> transactions.execute(status ->
            imports.previewCandidateDeletion(job, new CadCandidateDeletion(4L, List.of(item("ROOM", office))))))
            .getStatusCode().value());

        jdbc.execute("alter table nms_operation_logs add constraint reject_delete check (action <> 'CAD_CANDIDATE_DELETE')");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> transactions.execute(status ->
            imports.deleteCandidates(job, new CadCandidateDeletion(5L, List.of(item("ROOM", office), item("POINT", point))), "admin")));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_room_candidates", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_info_point_candidates", Integer.class));
        assertEquals(5L, jdbc.queryForObject("select review_version from cad_import_jobs where id = ?", Long.class, job));
        jdbc.execute("alter table nms_operation_logs drop constraint reject_delete");

        var result = transactions.execute(status -> imports.deleteCandidates(job, request, "admin"));
        assertEquals(2, result.get("deleted"));
        assertEquals(List.of("该房间已用于新建机柜，请先调整机柜归属或处理方式并保存复核", "复核数据已变化，请刷新后重试"),
            ((List<Map<String, Object>>) result.get("blocked")).stream().map(row -> row.get("reason")).toList());
        assertEquals(6L, result.get("reviewVersion"));
        var detail = (Map<?, ?>) result.get("job");
        assertEquals(6L, detail.get("reviewVersion"));
        assertEquals("NEEDS_REVIEW", detail.get("status"));
        assertEquals(1, ((Map<?, ?>) detail.get("summary")).get("roomCandidates"));
        assertEquals(1, ((Map<?, ?>) detail.get("summary")).get("infoPointCandidates"));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_room_candidates where id = ?", Integer.class, wiring));
        assertEquals(0, jdbc.queryForObject("select count(*) from cad_info_point_candidates where id <> ?", Integer.class, detached));
        assertEquals(true, jdbc.queryForObject("""
            select room_candidate_id is null and not confirmed and review_protected
            from cad_info_point_candidates where id = ?
            """, Boolean.class, detached));
        assertEquals(1, jdbc.queryForObject("select count(*) from nms_operation_logs where action='CAD_CANDIDATE_DELETE'", Integer.class));
        assertEquals("BATCH", jdbc.queryForObject("""
            select request_payload->>'kind' from nms_operation_logs where action='CAD_CANDIDATE_DELETE'
            """, String.class));
    }

    private CadCandidateDeletion.Item item(String kind, long id) {
        return new CadCandidateDeletion.Item(CadCandidateDeletion.Kind.valueOf(kind), id);
    }

    private long room(long job, String code, String name) {
        return jdbc.queryForObject("""
            insert into cad_room_candidates(job_id, floor_candidate_id, proposed_code, proposed_name, source_text)
            select ?, id, ?, ?, ? from cad_floor_candidates returning id
            """, Long.class, job, code, name, name);
    }

    @SuppressWarnings("unchecked") private List<String> codes(Object rows) {
        return ((List<Map<String, Object>>) rows).stream().map(row -> String.valueOf(row.get("code"))).toList();
    }

    private int rejected(long job, String kind, long candidate, long revision) {
        return assertThrows(ResponseStatusException.class, () -> transactions.execute(
            status -> imports.deleteCandidate(job, kind, candidate, revision, "admin"))).getStatusCode().value();
    }

    private void verifyRecognitionAdoption(JdbcTemplate jdbc, CadImportService imports, TransactionTemplate tx,
                                           ObjectMapper mapper) throws IOException {
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long floor = jdbc.queryForObject("select id from cad_floor_candidates", Long.class);
        long point = jdbc.queryForObject("select id from cad_info_point_candidates", Long.class);
        long originalSheet = jdbc.queryForObject("select id from cad_import_sheets", Long.class);
        UUID token = UUID.fromString(jdbc.queryForObject("select parse_token::text from cad_parse_runs", String.class));
        var directory = Files.createDirectories(root.resolve(".cad-runs").resolve(Long.toString(job)).resolve(token.toString()));
        var bounds = Map.of("minX", 50, "maxX", 250, "minY", 100, "maxY", 500);
        var existing = Map.of("key", "F1-WEAK", "floorKey", "F1", "geometryFileName", "geometry-001.json");
        var newSheet = Map.ofEntries(Map.entry("key", "F2-WEAK"), Map.entry("floorKey", "F2"), Map.entry("title", "二层"),
            Map.entry("floorName", "二层"), Map.entry("floorLabel", "2F"), Map.entry("floorNo", 2), Map.entry("layout", "Model"),
            Map.entry("geometryFileName", "geometry-002.json"), Map.entry("previewFileName", "sheet-002.svg"), Map.entry("bounds", bounds));
        Map<String, Object> changed = Map.of("key", "point-key", "localId", "D1", "serviceType", "DATA", "handle", "31",
            "xPercent", 45, "yPercent", 70, "sourceX", 140, "sourceY", 220);
        var proposals = new ArrayList<Map<String, Object>>();
        proposals.add(changed);
        for (int index = 0; index < 205; index++) {
            proposals.add(Map.of("key", "new-point-" + index, "localId", "N" + index, "serviceType", "DATA",
                "handle", "new-" + index, "xPercent", 60, "yPercent", 70, "sourceX", 170, "sourceY", 220));
        }
        Files.writeString(directory.resolve("result.json"), mapper.writeValueAsString(Map.of("sheets", List.of(existing, newSheet))));
        Files.writeString(directory.resolve("geometry-001.json"), mapper.writeValueAsString(Map.of("sheetKey", "F1-WEAK", "points", proposals)));
        Files.writeString(directory.resolve("geometry-002.json"), "{\"sheetKey\":\"F2-WEAK\"}");
        Files.writeString(directory.resolve("sheet-002.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"/>");
        jdbc.update("update cad_import_jobs set status = 'NEEDS_REVIEW' where id = ?", job);
        jdbc.update("update cad_parse_runs set status = 'SUCCEEDED',report = '{\"reparseDiff\":{}}'::jsonb");
        jdbc.update("update cad_info_point_candidates set engine_key='point-key', source_entity_handle='31',cad_local_id='D1',review_protected=true where id=?", point);
        long removed = jdbc.queryForObject("""
            insert into cad_info_point_candidates(job_id,floor_candidate_id,source_sheet_id,engine_key,proposed_code)
                values (?, ?, ?, 'missing-key', 'D2') returning id
            """, Long.class, job, floor, originalSheet);
        long revision = jdbc.queryForObject("select review_version from cad_import_jobs where id = ?", Long.class, job);
        var choices = List.of(
            new CadRecognitionAdoption.Choice("F2-WEAK", CadRecognitionAdoption.Kind.SHEET, "F2-WEAK", CadRecognitionAdoption.Decision.ADD),
            new CadRecognitionAdoption.Choice("F1-WEAK", CadRecognitionAdoption.Kind.POINT, "point-key", CadRecognitionAdoption.Decision.UPDATE),
            new CadRecognitionAdoption.Choice("F1-WEAK", CadRecognitionAdoption.Kind.POINT, "new-point-204", CadRecognitionAdoption.Decision.ADD),
            new CadRecognitionAdoption.Choice("F1-WEAK", CadRecognitionAdoption.Kind.POINT, "missing-key", CadRecognitionAdoption.Decision.REMOVE));
        assertThrows(ResponseStatusException.class, () -> tx.execute(status -> adopt(imports, job, new CadRecognitionAdoption(revision, token, choices))));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_import_sheets", Integer.class));
        assertEquals(55.0, jdbc.queryForObject("select source_x from cad_info_point_candidates where id = ?", Double.class, point));
        jdbc.update("update cad_info_point_candidates set review_protected=false where id=?", point);
        tx.execute(status -> adopt(imports, job, new CadRecognitionAdoption(revision, token, choices)));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_import_sheets", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from cad_floor_candidates", Integer.class));
        assertEquals(140.0, jdbc.queryForObject("select source_x from cad_info_point_candidates where id = ?", Double.class, point));
        assertEquals(1, jdbc.queryForObject("select count(*) from cad_info_point_candidates where engine_key = 'new-point-204'", Integer.class));
        assertEquals("SKIP", jdbc.queryForObject("select action from cad_info_point_candidates where id = ?", String.class, removed));
        assertThrows(ResponseStatusException.class, () -> tx.execute(status -> adopt(imports, job, new CadRecognitionAdoption(revision, token, choices))));
    }

    private Map<String, Object> adopt(CadImportService imports, long job, CadRecognitionAdoption request) {
        try {
            return imports.adoptRecognition(job, request, "fixture-reviewer");
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    private void verifyAnchoredGeometry(JdbcTemplate jdbc, CadImportService imports) {
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long floor = jdbc.queryForObject("select id from cad_floor_candidates where floor_key='F1'", Long.class);
        long main = jdbc.queryForObject("select id from cad_import_sheets where sheet_key='F1-WEAK'", Long.class);
        long aux = jdbc.queryForObject("""
            insert into cad_import_sheets(job_id,sheet_key,floor_label,bounds_json,registration_json)
                values (?, 'F1-AUX', '1F', '{"minX":0,"maxX":300,"minY":0,"maxY":600}',
                    '{"method":"MANUAL_AFFINE","targetSheetKey":"F1-WEAK","transformVersion":8,"anchors":[
                       {"sourceX":0,"sourceY":0,"targetX":10,"targetY":10},
                       {"sourceX":100,"sourceY":0,"targetX":90,"targetY":10},
                       {"sourceX":0,"sourceY":100,"targetX":10,"targetY":90}]}'::jsonb) returning id
            """, Long.class, job);
        long point = jdbc.queryForObject("select id from cad_info_point_candidates where engine_key='point-key'", Long.class);
        jdbc.update("""
            update cad_info_point_candidates set coordinate_sheet_id = ?, x_percent = 30, y_percent = 40,
                anchor_sheet_id = ?, anchor_x_percent = 30, anchor_y_percent = 40, review_protected=true where id=?
            """, aux, aux, point);
        long room = jdbc.queryForObject("""
            insert into cad_room_candidates(job_id,floor_candidate_id,source_text,proposed_name,proposed_code,coordinate_sheet_id)
                values (?, ?, 'fixture', 'Room', 'R1', ?) returning id
            """, Long.class, job, floor, aux);
        String rings = "{\"type\":\"Polygon\",\"coordinates\":[[[10,10],[70,10],[70,70],[10,70],[10,10]],[[20,20],[30,20],[30,30],[20,30],[20,20]]]}";
        jdbc.update("""
            insert into cad_room_geometries(room_candidate_id,space_type,source_geometry,geometry,coordinate_sheet_id,anchor_geometry,anchor_sheet_id)
                values (?, 'UNKNOWN', ?::jsonb, ?::jsonb, ?, ?::jsonb, ?)
            """, room, rings, rings, aux, rings, aux);
        imports.projectWorkingCoordinates(job, 8);
        imports.synchronizeWorkingCoordinates(job, 8);
        assertEquals(main, jdbc.queryForObject("select coordinate_sheet_id from cad_info_point_candidates where id=?", Long.class, point));
        assertEquals(List.of(140.0, 34.0, 42.0, 118.0, 332.0), jdbc.queryForObject("""
            select source_x,x_percent,y_percent,floor_x,floor_y from cad_info_point_candidates where id=?
            """, (rs, i) -> List.of(rs.getDouble(1),rs.getDouble(2),rs.getDouble(3),rs.getDouble(4),rs.getDouble(5)), point));
        assertEquals(main, jdbc.queryForObject("select coordinate_sheet_id from cad_room_geometries where room_candidate_id=?", Long.class, room));
        assertEquals(2, jdbc.queryForObject("select jsonb_array_length(geometry->'coordinates') from cad_room_geometries where room_candidate_id=?", Integer.class, room));
        jdbc.update("update cad_floor_candidates set primary_sheet_id=? where id=?", aux, floor);
        imports.projectWorkingCoordinates(job, 9);
        assertEquals(aux, jdbc.queryForObject("select coordinate_sheet_id from cad_room_geometries where room_candidate_id=?", Long.class, room));
        assertEquals(30.0, jdbc.queryForObject("select x_percent::float8 from cad_info_point_candidates where id=?", Double.class, point));
        assertEquals(Boolean.TRUE, jdbc.queryForObject("select anchor_geometry=geometry and source_geometry=geometry from cad_room_geometries where room_candidate_id=?", Boolean.class, room));
    }

    private void verifyWorkingCoordinates(JdbcTemplate jdbc, CadImportService imports) {
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        long sheet = jdbc.queryForObject("""
            insert into cad_import_sheets (job_id, sheet_key, floor_label, bounds_json)
            values (?, 'F1-WEAK', '1F', '{"minX":50,"maxX":250,"minY":100,"maxY":500}') returning id
            """, Long.class, job);
        long floor = jdbc.queryForObject("""
            insert into cad_floor_candidates (job_id, floor_key, detected_label, proposed_name, primary_sheet_id)
            values (?, 'F1', '1F', '一层', ?) returning id
            """, Long.class, job, sheet);
        long point = jdbc.queryForObject("""
            insert into cad_info_point_candidates (job_id, floor_candidate_id, proposed_code, source_sheet_id,
                source_x, source_y, coordinate_sheet_id, x_percent, y_percent, floor_x, floor_y, transform_version)
            values (?, ?, 'D1', ?, 55, 450, ?, 40, 70, 55, 450, 1) returning id
            """, Long.class, job, floor, sheet, sheet);
        imports.synchronizeWorkingCoordinates(job, 3);
        assertEquals(List.of(55.0, 450.0, 130.0, 220.0), jdbc.queryForObject("""
            select source_x, source_y, floor_x, floor_y from cad_info_point_candidates where id = ?
            """, (row, index) -> List.of(row.getDouble(1), row.getDouble(2), row.getDouble(3), row.getDouble(4)), point));
        assertEquals(3, jdbc.queryForObject("select transform_version from cad_info_point_candidates where id = ?",
            Integer.class, point));
    }

    private long uploadFiles() throws IOException {
        try (var files = Files.walk(root)) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    private java.util.Map<String, Object> upload(CadParseQueue queue, long building) {
        var source = new MockMultipartFile("file", "drawing.dxf", "application/dxf",
            "0\nSECTION\n2\nENTITIES\n0\nENDSEC\n0\nEOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        try {
            return queue.upload(building, source, "cad-test");
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    @Test void cancellationAndRetryKeepJobBoundCheckpointAndOrderedFloorScope() {
        transactions.execute(status -> upload(queue, building));
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        String first = jdbc.queryForObject("select parse_token::text from cad_parse_runs", String.class);
        transactions.executeWithoutResult(status -> queue.cancel(job, "admin"));
        assertThrows(ResponseStatusException.class, () ->
            transactions.executeWithoutResult(status -> queue.retry(job, "admin", List.of(1, 1))));
        transactions.executeWithoutResult(status -> queue.retry(job, "admin", List.of(2, 1)));
        assertEquals(first, jdbc.queryForObject("select snapshot->>'resumeToken' from cad_parse_runs order by id desc limit 1", String.class));
        transactions.executeWithoutResult(status -> queue.cancel(job, "admin"));
        transactions.executeWithoutResult(status -> queue.retry(job, "admin", null));
        assertEquals("[2, 1]", jdbc.queryForObject("select snapshot->>'floorNumbers' from cad_parse_runs order by id desc limit 1", String.class));
    }

    @Test void scopedRunProtectsStagedPreviewsAndRejectsIncompleteResult() throws Exception {
        transactions.execute(status -> upload(queue, building));
        long job = jdbc.queryForObject("select id from cad_import_jobs", Long.class);
        transactions.executeWithoutResult(status -> queue.cancel(job, "admin"));
        transactions.executeWithoutResult(status -> queue.retry(job, "admin", List.of(1, 2)));
        var run = transactions.execute(status -> queue.claimOrResume());
        var directory = Files.createDirectories(root.resolve(".cad-runs").resolve(Long.toString(job)).resolve(run.token()));
        Files.writeString(directory.resolve("sheet-001.svg"), "<svg/>");
        assertThrows(ResponseStatusException.class, () -> queue.sheetPreview(job, run.token(), 1));
        transactions.executeWithoutResult(status -> queue.progress(run,
            Map.of("progress", 47, "completed", List.of(Map.of("index", 1))), java.time.Instant.now()));
        assertThrows(ResponseStatusException.class, () -> queue.sheetPreview(job, UUID.randomUUID().toString(), 1));
        assertEquals("<svg/>", new String(queue.sheetPreview(job, run.token(), 1), java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status ->
            queue.complete(run, Map.of("sheets", List.of(Map.of("primary", true, "floorNo", 1))))));
        assertEquals(0, jdbc.queryForObject("select count(*) from cad_import_sheets", Integer.class));
        assertEquals("PARSING", imports.jobMetadata(job).get("status"));
    }
}
