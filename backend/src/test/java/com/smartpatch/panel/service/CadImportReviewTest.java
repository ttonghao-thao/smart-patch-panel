package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class CadImportReviewTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final CadRecognitionData data = new CadRecognitionData(jdbc, new ObjectMapper(), new StorageProperties());
    private final CadImportService service = new CadImportService(jdbc, new ObjectMapper(), mock(StorageService.class),
        new StorageProperties(), new CadImportProperties(), mock(NmsOperationAuditService.class), data, mock(CadPlanPublication.class));

    @Test void dxfUploadRequiresGroupCodesRatherThanASectionSubstring() {
        var fake = new MockMultipartFile("file", "fake.dxf", "application/octet-stream",
            "notes containing SECTION but no DXF group codes".getBytes(StandardCharsets.UTF_8));
        assertThrows(ResponseStatusException.class, () -> ReflectionTestUtils.invokeMethod(service, "validateDxf", fake));
        var valid = new MockMultipartFile("file", "drawing.DXF", "application/octet-stream",
            "\uFEFF999\r\ncomment\r\n  0\r\nSECTION\r\n  2\r\nHEADER\r\n".getBytes(StandardCharsets.UTF_8));
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(service, "validateDxf", valid));
    }

    @Test void pointCandidateKeepsConverterEvidenceWithoutInventingIdentifiers() {
        var point = Map.<String, Object>of("key", "G-1", "serviceType", "DATA", "issueMessage", "缺少编号",
            "confidenceLevel", "UNKNOWN", "evidence", Map.of("symbol", "BLOCK_TEMPLATE"));
        when(jdbc.queryForObject(contains("insert into cad_info_point_candidates"), eq(Long.class), any(Object[].class)))
            .thenReturn(23L);
        ReflectionTestUtils.invokeMethod(service, "storeSheetCandidates", 1L, 2L, 3L,
            Map.of("floorKey", "F1", "points", List.of(point)), Map.of("buildingCode", "B1"), Map.of(), false);
        verify(jdbc).queryForObject(contains("insert into cad_info_point_candidates"), eq(Long.class),
            eq(1L), eq(2L), isNull(), any(), isNull(), eq(""), eq("DATA"), isNull(), isNull(),
            eq("缺少编号"), eq(3L), isNull(), isNull(), eq(3L), eq("G-1"), isNull(), isNull(), isNull(), isNull());
        verify(jdbc).update(contains("insert into cad_candidate_evidence"), eq(1L), eq("POINT"), eq(23L),
            eq("UNKNOWN"), contains("BLOCK_TEMPLATE"));
    }

    @Test void uploadAcceptsBinaryDxfAndDwgContentMatchingTheirExtensions() {
        var binary = new MockMultipartFile("file", "drawing.dxf", "application/octet-stream",
            ("AutoCAD Binary DXF\r\n" + (char) 26 + (char) 0).getBytes(StandardCharsets.UTF_8));
        var dwg = new MockMultipartFile("file", "drawing.dwg", "application/octet-stream",
            "AC1032".getBytes(StandardCharsets.UTF_8));
        assertEquals("BINARY_DXF", ReflectionTestUtils.invokeMethod(service, "validateDxf", binary));
        assertEquals("DWG", ReflectionTestUtils.invokeMethod(service, "validateDxf", dwg));
        assertThrows(ResponseStatusException.class, () -> ReflectionTestUtils.invokeMethod(service, "validateDxf",
            new MockMultipartFile("file", "drawing.dxf", "application/octet-stream", dwg.getBytes())));
    }

    @Test void absentCoordinateIsNotInventedAtOrigin() {
        assertNull(ReflectionTestUtils.invokeMethod(service, "coordinate", (Object) null));
        assertThrows(ResponseStatusException.class, () -> ReflectionTestUtils.invokeMethod(service, "coordinate", "12"));
        assertThrows(ResponseStatusException.class, () -> ReflectionTestUtils.invokeMethod(service, "coordinate", Double.NaN));
    }

    @Test void roomPolygonRejectsInvalidHolesAndKeepsValidGeometry() {
        var outer = ring(10, 10, 70, 70);
        var hole = ring(20, 20, 30, 30);
        assertDoesNotThrow(() -> data.validatePaths(List.of(outer, hole, ring(40, 40, 50, 50)), true));
        assertThrows(ResponseStatusException.class, () -> data.validatePaths(List.of(outer, ring(80, 80, 90, 90)), true));
        assertThrows(ResponseStatusException.class, () -> data.validatePaths(List.of(outer, ring(60, 60, 80, 80)), true));
        assertThrows(ResponseStatusException.class, () -> data.validatePaths(List.of(outer, ring(10, 20, 20, 30)), true));
        assertThrows(ResponseStatusException.class, () -> data.validatePaths(List.of(outer, hole, ring(25, 25, 35, 35)), true));
        assertThrows(ResponseStatusException.class, () -> data.validatePaths(List.of(outer, hole, ring(22, 22, 25, 25)), true));
    }

    private List<List<Integer>> ring(int x, int y, int xx, int yy) {
        return List.of(List.of(x, y), List.of(xx, y), List.of(xx, yy), List.of(x, yy), List.of(x, y));
    }

    @Test void registrationStartsFromOriginalCadCoordinates() {
        double[] xy = ReflectionTestUtils.invokeMethod(service, "sourcePercent",
            Map.of("source_x", 25.0, "source_y", 150.0),
            Map.of("minX", 0.0, "minY", 0.0, "maxX", 100.0, "maxY", 200.0));
        assertArrayEquals(new double[]{25.0, 25.0}, xy, 1e-8);

        double[] edge = ReflectionTestUtils.invokeMethod(service, "sourcePercent",
            Map.of("source_x", -0.000001, "source_y", 200.000001),
            Map.of("minX", 0.0, "minY", 0.0, "maxX", 100.0, "maxY", 200.0));
        assertArrayEquals(new double[]{0.0, 0.0}, edge, 1e-8);
    }

    @Test void staleReviewCannotPublish() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of("status", "READY_TO_PUBLISH", "reviewVersion", 4L)));
        assertThrows(ResponseStatusException.class, () -> service.publish(1L, 3L, "admin", Map.of()));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void confirmedButUnregisteredCandidatesBlockPublication() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("from cad_floor_candidates f join cad_import_jobs j")) return List.of(Map.of("id", 1L, "proposed_name", "一层", "proposed_floor_no", 1, "action", "CREATE", "primary_sheet_id", 10L, "detected_label", "1层"));
            return List.of();
        });
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            return sql.contains("selected and confirmed and action") && sql.contains("coordinate_sheet_id is distinct") || sql.contains("sheet.id =") ? 1 : 0;
        });
        List<String> issues = ReflectionTestUtils.invokeMethod(service, "validatePublishReadiness", 1L, 1L);
        assertNotNull(issues);
        assertTrue(issues.stream().anyMatch(issue -> issue.contains("已确认但未配准")));
    }

    @Test void obsoleteAttemptCannotSaveCandidates() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of("status", "PARSING", "parseToken", "new")));
        service.saveParseResult(1L, "old", Map.of("sheets", List.of()));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void reRecognitionDoesNotDeleteTheReviewedWorkspace() {
        when(jdbc.queryForList(contains("for update of job"), any(Object[].class))).thenReturn(List.of(Map.of(
            "status", "PARSING", "parseToken", "attempt", "buildingId", 3L
        )));
        when(jdbc.queryForObject(contains("exists(select 1 from cad_import_sheets"), eq(Boolean.class), eq(1L)))
            .thenReturn(true);
        var result = new java.util.LinkedHashMap<String, Object>(Map.of("sheets", List.of()));
        service.saveParseResult(1L, "attempt", result);
        verify(jdbc, never()).update(startsWith("delete from cad_"), any(Object[].class));
        assertTrue(result.containsKey("reparseDiff"));
    }

    @Test void declaredWeakCurrentSheetWinsOverEarlierFallbackPrimary() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of(
            "status", "PARSING", "parseToken", "attempt", "buildingCode", "B1"
        )));
        when(jdbc.queryForObject(contains("insert into cad_import_sheets"), eq(Long.class), any(Object[].class))).thenReturn(10L, 11L);
        when(jdbc.queryForObject(contains("insert into cad_floor_candidates"), eq(Long.class), any(Object[].class))).thenReturn(1L);
        when(jdbc.queryForObject(startsWith("select count"), eq(Integer.class), any(Object[].class))).thenReturn(0);
        Map<String, Object> common = Map.ofEntries(
            Map.entry("floorKey", "F1"), Map.entry("floorCode", "F1"), Map.entry("floorLabel", "1层"),
            Map.entry("floorName", "1层"), Map.entry("floorNo", 1), Map.entry("displayOrder", 1),
            Map.entry("bounds", Map.of("minX", 0, "minY", 0, "maxX", 100, "maxY", 100)),
            Map.entry("previewUrl", "/sheet.svg"), Map.entry("entityCount", 1), Map.entry("confidence", 0.9),
            Map.entry("rooms", List.of()), Map.entry("points", List.of())
        );
        Map<String, Object> security = new java.util.HashMap<>(common);
        security.put("key", "F1-SECURITY"); security.put("title", "1层监控图");
        security.put("professionalType", "SECURITY"); security.put("primary", false);
        Map<String, Object> weakCurrent = new java.util.HashMap<>(common);
        weakCurrent.put("key", "F1-WEAK"); weakCurrent.put("title", "1层弱电图");
        weakCurrent.put("professionalType", "WEAK_CURRENT"); weakCurrent.put("primary", true);
        service.saveParseResult(1L, "attempt", Map.of(
            "dxfVersion", "AC1021", "units", "MILLIMETER", "layers", List.of(), "symbolMappings", List.of(),
            "sheets", List.of(security, weakCurrent)
        ));
        verify(jdbc).update("update cad_floor_candidates set primary_sheet_id = ? where id = ?", 11L, 1L);
    }

    private void capacityCounts(int configured, int existing, int creating) {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.startsWith("select floor_count")) return configured;
            if (sql.equals("select count(*) from floors where building_id = ?")) return existing;
            if (sql.equals("select count(*) from cad_floor_candidates where job_id = ? and id=any(?::bigint[]) and action='CREATE'")) return creating;
            if (sql.contains("sheet.id =")) return 1;
            return 0;
        });
    }

    @Test void capacityMismatchBlocksPublicationBeforeAnyWrite() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("for update")) return List.of(Map.of("status", "READY_TO_PUBLISH", "reviewVersion", 2L, "buildingId", 8L));
            if (sql.contains("from cad_floor_candidates f join cad_import_jobs j")) return List.of(Map.of("id", 1L, "proposed_name", "1层", "proposed_floor_no", 1, "action", "CREATE", "primary_sheet_id", 10L, "detected_label", "1层"));
            return List.of();
        });
        capacityCounts(3, 0, 5);
        var error = assertThrows(ResponseStatusException.class, () -> service.publish(1L, 2L, "admin", Map.of()));
        assertTrue(error.getReason().contains("楼栋设置 3 层，发布后将有 5 层"));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void explicitCapacityChangeRequiresCurrentBuildingAndReviewVersions() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of("status", "NEEDS_REVIEW", "reviewVersion", 2L, "buildingId", 8L)));
        capacityCounts(3, 0, 5);
        assertThrows(ResponseStatusException.class, () -> service.adjustFloorCapacity(1L, Map.of("reviewVersion", 1L, "expectedFloorCount", 3, "floorCount", 5), "admin"));
        assertThrows(ResponseStatusException.class, () -> service.adjustFloorCapacity(1L, Map.of("reviewVersion", 2L, "expectedFloorCount", 2, "floorCount", 5), "admin"));
        assertThrows(ResponseStatusException.class, () -> service.adjustFloorCapacity(1L, Map.of("reviewVersion", 2L, "expectedFloorCount", 3, "floorCount", 4), "admin"));
        assertThrows(ResponseStatusException.class, () -> service.adjustFloorCapacity(1L, Map.of("reviewVersion", 2L, "expectedFloorCount", 3, "floorCount", 5.5), "admin"));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void explicitCapacityChangeUpdatesOnlySettingAndReviewVersion() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> invocation.<String>getArgument(0).contains("for update")
            ? List.of(Map.of("status", "NEEDS_REVIEW", "reviewVersion", 2L, "buildingId", 8L)) : List.of());
        capacityCounts(3, 0, 5);
        var subject = spy(service);
        doReturn(Map.of("reviewVersion", 3L)).when(subject).detail(1L);
        subject.adjustFloorCapacity(1L, Map.of("reviewVersion", 2L, "expectedFloorCount", 3, "floorCount", 5), "admin");
        verify(jdbc).update("update buildings set floor_count = ?, updated_at = now() where id = ?", 5, 8L);
        verify(jdbc).update("update cad_import_jobs set review_version = review_version + 1, updated_at = now() where id = ?", 1L);
        verify(jdbc, never()).update(contains("insert into floors"), any(Object[].class));
    }

}
