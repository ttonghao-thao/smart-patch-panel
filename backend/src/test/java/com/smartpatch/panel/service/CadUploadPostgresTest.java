package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import com.smartpatch.panel.service.impl.LocalStorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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

    @Test void concurrentQueueRejectionAndRollbackLeaveNoUntrackedUpload() throws Exception {
        String url = System.getenv("CAD_TEST_POSTGRES_URL");
        String user = System.getenv("CAD_TEST_POSTGRES_USER");
        String password = System.getenv("CAD_TEST_POSTGRES_PASSWORD");
        var connection = new DriverManagerDataSource(url, user, password);
        var server = new JdbcTemplate(connection);
        String schema = "cad_test_" + UUID.randomUUID().toString().replace("-", "");
        server.execute("create schema " + schema);
        try {
            connection.setSchema(schema);
            var jdbc = new JdbcTemplate(connection);
            migrate(jdbc, "V1__final_schema.sql");
            migrate(jdbc, "V2__cad_recognition_engine.sql");
            long building = jdbc.queryForObject("insert into buildings (code,name) values ('QA','CAD QA') returning id", Long.class);
            var mapper = new ObjectMapper();
            var storage = new StorageProperties();
            storage.setLocalPath(root.toString());
            var settings = new CadImportProperties();
            settings.setQueueCapacity(1);
            var data = new CadRecognitionData(jdbc, mapper, storage);
            var audit = new NmsOperationAuditService(jdbc, mapper);
            var imports = new CadImportService(jdbc, mapper, new LocalStorageService(storage), storage, settings,
                audit, data, null);
            var queue = new CadParseQueue(jdbc, mapper, settings, imports, data, audit);
            var transactions = new TransactionTemplate(new DataSourceTransactionManager(connection));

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
        } finally {
            connection.setSchema(null);
            server.execute("drop schema " + schema + " cascade");
        }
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

    private void migrate(JdbcTemplate jdbc, String file) throws IOException {
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/final-schema", file)));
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
}
