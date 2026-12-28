package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.rack.PortTopologyService;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class TemplateExcelImportServiceTest {

    @Test
    void exportsInfoPointsWithConfirmedHeadersAndPassesImportValidation() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of(
            exportRecord("一号楼", "一层", 1, "办公室", "102", "NORMAL", "TD1", "DataHost", "DATA", "NORMAL"),
            exportRecord("一号楼", "一层", 1, "弱电间", "101", "WIRING", "TD2", "VoiceHost", "VOICE", "IMPORTANT")
        ));
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(
            List.of(Map.of("floor_id", 1L, "room_id", 2L, "normal_room", true, "wiring_room", false)),
            List.of(Map.of("floor_id", 1L, "room_id", 3L, "normal_room", false, "wiring_room", true))
        );
        TemplateExcelImportService service = new TemplateExcelImportService(jdbcTemplate);

        byte[] exported = service.exportInfoPoints();

        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(exported))) {
            var sheet = workbook.getSheet("信息点");
            assertEquals(2, sheet.getLastRowNum());
            assertEquals(TemplateExcelImportService.INFO_POINT_HEADERS, rowValues(sheet.getRow(0)));
            assertEquals("普通房间", sheet.getRow(1).getCell(5).getStringCellValue());
            assertEquals("Data", sheet.getRow(1).getCell(13).getStringCellValue());
            assertEquals("Common", sheet.getRow(1).getCell(14).getStringCellValue());
            assertEquals("配线间", sheet.getRow(2).getCell(5).getStringCellValue());
            assertEquals("Voice", sheet.getRow(2).getCell(13).getStringCellValue());
            assertEquals("Important", sheet.getRow(2).getCell(14).getStringCellValue());
        }

        Map<String, Object> preview = service.validateInfoPoints(new MockMultipartFile(
            "file",
            "info-points-export.xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            exported
        ));
        assertEquals(2, preview.get("total"));
        assertEquals(2, preview.get("validCount"));
        assertEquals(0, preview.get("invalidCount"));
    }

    @Test
    void exportsHeadersWhenThereAreNoInfoPoints() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString())).thenReturn(List.of());
        TemplateExcelImportService service = new TemplateExcelImportService(jdbcTemplate);

        byte[] template = service.infoPointTemplate();
        byte[] exported = service.exportInfoPoints();

        try (
            Workbook templateWorkbook = new XSSFWorkbook(new ByteArrayInputStream(template));
            Workbook exportWorkbook = new XSSFWorkbook(new ByteArrayInputStream(exported))
        ) {
            var templateSheet = templateWorkbook.getSheet("信息点");
            var exportSheet = exportWorkbook.getSheet("信息点");
            assertEquals(0, exportSheet.getLastRowNum());
            assertEquals(rowValues(templateSheet.getRow(0)), rowValues(exportSheet.getRow(0)));
            assertEquals(TemplateExcelImportService.INFO_POINT_HEADERS, rowValues(exportSheet.getRow(0)));
        }
    }

    @Test
    void validateInfoPointsUsesStrictTemplateRulesAndKeepsPhoneAsText() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of(
            "floor_id", 1L,
            "room_id", 2L,
            "normal_room", true,
            "wiring_room", false
        )));
        TemplateExcelImportService service = new TemplateExcelImportService(jdbcTemplate);

        Map<String, Object> result = service.validateInfoPoints(workbook("信息点", TemplateExcelImportService.INFO_POINT_HEADERS, List.of(
            List.of("一号楼", "一层", "1F", "办公室", "102", "普通房间", "TD1", "172.19.21.19", "d0:11:e5:82:37:99", "Hostname1", "开发部", "聂文", "021-82738123,13234234123", "门禁", "Common"),
            List.of("一号楼", "一层", "1F", "办公室", "102", "普通房间", "TD2", "999.1.1.1", "bad-mac", "Hostname2", "开发部", "肖海", "021-82738123", "Video", "VIP")
        )));

        assertEquals(2, result.get("total"));
        assertEquals(1, result.get("validCount"));
        assertEquals(1, result.get("invalidCount"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertTrue(Boolean.TRUE.equals(rows.get(0).get("valid")));
        assertEquals("021-82738123,13234234123", ((Map<?, ?>) rows.get(0).get("data")).get("电话"));
        assertFalse(Boolean.TRUE.equals(rows.get(1).get("valid")));
    }

    @Test
    void validateStaticLinksRejectsMissingRequiredFieldsAndWrongRoomType() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of(
            "floor_id", 1L,
            "room_id", 2L,
            "normal_room", true,
            "wiring_room", true
        )));
        TemplateExcelImportService service = new TemplateExcelImportService(jdbcTemplate);

        Map<String, Object> result = service.validateStaticLinks(workbook("静态链路信息", TemplateExcelImportService.STATIC_LINK_HEADERS, List.of(
            List.of("一号楼", "一层", "弱电间101", "普通房间", "sw0001", "1", "1a", "一号楼", "一层", "弱电间101", "配线间", "panel_01", "", "一号楼", "一层", "办公室102", "普通房间", "TD1")
        )));

        assertEquals(1, result.get("total"));
        assertEquals(0, result.get("validCount"));
        assertEquals(1, result.get("invalidCount"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        @SuppressWarnings("unchecked")
        List<String> errors = (List<String>) rows.get(0).get("errors");
        assertTrue(errors.contains("交换机房间类型必须为配线间"));
        assertTrue(errors.contains("配线架端口不能为空"));
    }

    @Test
    void staticLinkTemplatePreservesOriginalHeadersAndAppendsRackCodes() throws Exception {
        TemplateExcelImportService service = new TemplateExcelImportService(mock(JdbcTemplate.class));

        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(service.staticLinkTemplate()))) {
            var header = workbook.getSheet("静态链路信息").getRow(0);
            assertEquals(21, header.getLastCellNum());
            assertEquals("配线架类型", header.getCell(20).getStringCellValue());
            assertEquals(1, workbook.getSheetAt(0).getDataValidations().size());
            assertTrue(workbook.getSheet("填写说明").getRow(3).getCell(0).getStringCellValue().contains("普通配线架"));
            assertEquals("交换机机柜编号",header.getCell(18).getStringCellValue());
            assertEquals("配线架机柜编号",header.getCell(19).getStringCellValue());
            assertEquals(TemplateExcelImportService.STATIC_LINK_HEADERS, rowValues(header, 18));
        }

        List<String> headersWithExtraColumn = new ArrayList<>(TemplateExcelImportService.STATIC_LINK_HEADERS);
        headersWithExtraColumn.add("额外字段");
        assertThrows(ResponseStatusException.class, () ->
            service.validateStaticLinks(workbook("静态链路信息", headersWithExtraColumn, List.of()))
        );
    }

    @Test
    void staticLinkImportRequiresEveryTemplateField() throws Exception {
        TemplateExcelImportService service = new TemplateExcelImportService(mock(JdbcTemplate.class));
        List<String> complete = List.of(
            "一号楼", "一层", "弱电间", "配线间", "SW-01", "1", "GE1",
            "一号楼", "一层", "弱电间", "配线间", "PP-01", "1",
            "一号楼", "一层", "办公室", "普通房间", "IP-001"
        );
        List<List<String>> rows = new ArrayList<>();
        for (int missing = 0; missing < complete.size(); missing++) {
            List<String> row = new ArrayList<>(complete);
            row.set(missing, "");
            rows.add(row);
        }

        Map<String, Object> result = service.validateStaticLinks(workbook(
            "静态链路信息",
            TemplateExcelImportService.STATIC_LINK_HEADERS,
            rows
        ));

        assertEquals(18, result.get("total"));
        assertEquals(0, result.get("validCount"));
        assertEquals(18, result.get("invalidCount"));
    }

    @Test
    void validStaticImportCreatesItsPlannedLinkThroughTopologyService() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = mock(PortTopologyService.class);
        when(jdbcTemplate.queryForList(contains("where b.name = ?"), any(Object[].class))).thenReturn(
            List.of(location(1L, 10L, true)),
            List.of(location(1L, 10L, true)),
            List.of(location(1L, 20L, false))
        );
        when(jdbcTemplate.queryForList(contains("from devices d"), any(Object[].class))).thenReturn(
            List.of(device(101L, 7L, "SWITCH")),
            List.of(device(202L, 7L, "ELECTRONIC_PATCH_PANEL"))
        );
        when(jdbcTemplate.queryForList(contains("from ports"), any(Object[].class))).thenReturn(
            List.of(port(11L, 1, "GE1")),
            List.of(port(22L, 1, "P1"))
        );
        when(jdbcTemplate.queryForList(contains("from info_points"), any(Object[].class))).thenReturn(
            List.of(Map.of("id", 33L, "status", "ACTIVE"))
        );
        when(jdbcTemplate.queryForList(contains("select p.id,d.rack_id,r.code"), any(Object[].class)))
            .thenReturn(List.of(Map.of("id",11L,"rack_id",7L),Map.of("id",22L,"rack_id",7L,"device_type","ELECTRONIC_PATCH_PANEL")));
        when(jdbcTemplate.queryForObject(contains("insert into static_links"), eq(Long.class), any(Object[].class))).thenReturn(44L);
        when(jdbcTemplate.queryForObject(contains("insert into static_link_nodes"), eq(Long.class), any(Object[].class))).thenReturn(51L, 52L, 53L);
        when(topologyService.createStaticPlannedLink(7L, 11L, 22L, 33L, 44L, "IP-001 配线链路"))
            .thenReturn(Map.of("id", 55L));
        TemplateExcelImportService service = new TemplateExcelImportService(jdbcTemplate, topologyService);

        Map<String, Object> preview = service.validateStaticLinks(workbook(
            "静态链路信息",
            TemplateExcelImportService.STATIC_LINK_HEADERS,
            List.of(List.of(
                "一号楼", "一层", "弱电间", "配线间", "SW-01", "1", "GE1",
                "一号楼", "一层", "弱电间", "配线间", "PP-01", "1",
                "一号楼", "一层", "办公室", "普通房间", "IP-001"
            ))
        ));
        Map<String, Object> committed = service.commitStaticLinks(Map.of("importId", preview.get("importId"), "onlyValid", true));

        assertEquals(1, preview.get("validCount"));
        assertEquals(1, committed.get("imported"));
        assertEquals(0, committed.get("failed"));
        verify(topologyService).validatePlannedLink(7L, 11L, 22L, 33L);
        verify(topologyService).createStaticPlannedLink(7L, 11L, 22L, 33L, 44L, "IP-001 配线链路");
    }

    @Test
    void importsCrossRackWithExplicitRackCodes() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PortTopologyService topologyService = mock(PortTopologyService.class);
        when(jdbcTemplate.queryForList(contains("where b.name = ?"), any(Object[].class))).thenReturn(
            List.of(location(1L, 10L, true)),
            List.of(location(1L, 10L, true)),
            List.of(location(1L, 20L, false))
        );
        when(jdbcTemplate.queryForList(contains("from devices d"), any(Object[].class))).thenReturn(
            List.of(device(101L, 7L, "SWITCH")),
            List.of(device(202L, 8L, "ELECTRONIC_PATCH_PANEL"))
        );
        when(jdbcTemplate.queryForList(contains("from ports"), any(Object[].class))).thenReturn(
            List.of(port(11L, 1, "GE1")),
            List.of(port(22L, 1, "P1"))
        );
        when(jdbcTemplate.queryForList(contains("from info_points"), any(Object[].class))).thenReturn(
            List.of(Map.of("id", 33L, "status", "ACTIVE"))
        );
        when(jdbcTemplate.queryForObject(contains("insert into static_links"), eq(Long.class), any(Object[].class))).thenReturn(44L);
        when(jdbcTemplate.queryForObject(contains("insert into static_link_nodes"), eq(Long.class), any(Object[].class))).thenReturn(51L, 52L, 53L);
        when(topologyService.createStaticPlannedLink(7L, 11L, 22L, 33L, 44L, "IP-001 配线链路"))
            .thenReturn(Map.of("id", 55L));
        when(jdbcTemplate.queryForList(contains("select p.id,d.rack_id,r.code"), any(Object[].class)))
            .thenReturn(List.of(Map.of("id",11L,"code","A","rack_id",7L),Map.of("id",22L,"code","B","rack_id",8L,"device_type","ELECTRONIC_PATCH_PANEL")));
        TemplateExcelImportService service = new TemplateExcelImportService(jdbcTemplate, topologyService);

        Map<String, Object> preview = service.validateStaticLinks(workbook(
            "静态链路信息",
            java.util.stream.Stream.concat(TemplateExcelImportService.STATIC_LINK_HEADERS.stream(), java.util.stream.Stream.of("交换机机柜编号","配线架机柜编号")).toList(),
            List.of(List.of(
                "一号楼", "一层", "弱电间", "配线间", "SW-01", "1", "GE1",
                "一号楼", "一层", "弱电间", "配线间", "PP-01", "1",
                "一号楼", "一层", "办公室", "普通房间", "IP-001","A","B"
            ))
        ));
        Map<String, Object> committed = service.commitStaticLinks(Map.of("importId", preview.get("importId"), "onlyValid", true));

        assertEquals(1, preview.get("validCount"));
        assertEquals(1, committed.get("imported"));
        assertEquals(0, committed.get("failed"));
        verify(topologyService).validatePlannedLink(7L, 11L, 22L, 33L);
        verify(topologyService).createStaticPlannedLink(7L, 11L, 22L, 33L, 44L, "IP-001 配线链路");
    }

    @Test
    void directRowImportsWithoutPanelNode() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var topology = mock(PortTopologyService.class);
        when(jdbc.queryForList(contains("where b.name = ?"), any(Object[].class)))
            .thenReturn(List.of(location(1L, 10L, true)), List.of(location(1L, 20L, false)));
        when(jdbc.queryForList(contains("from devices d"), any(Object[].class))).thenReturn(List.of(device(101L, 7L, "SWITCH")));
        when(jdbc.queryForList(contains("from ports"), any(Object[].class))).thenReturn(List.of(port(11L, 1, "GE1")));
        when(jdbc.queryForList(contains("from info_points"), any(Object[].class)))
            .thenReturn(List.of(Map.of("id", 33L, "status", "ACTIVE")));
        when(jdbc.queryForList(contains("select p.id,d.rack_id,r.code"), any(Object[].class)))
            .thenReturn(List.of(Map.of("id",11L,"rack_id",7L)));
        when(jdbc.queryForObject(contains("insert into static_links"), eq(Long.class), any(Object[].class))).thenReturn(44L);
        when(jdbc.queryForObject(contains("insert into static_link_nodes"), eq(Long.class), any(Object[].class))).thenReturn(51L, 52L);
        var service = new TemplateExcelImportService(jdbc, topology);
        var preview = service.validateStaticLinks(workbook("静态链路信息", TemplateExcelImportService.STATIC_LINK_HEADERS,
            List.of(List.of("一号楼", "一层", "弱电间", "配线间", "SW-01", "1", "GE1", "", "", "", "", "", "",
                "一号楼", "一层", "办公室", "普通房间", "IP-001"))));
        assertEquals(1, preview.get("validCount"));
        assertEquals(1, service.commitStaticLinks(Map.of("importId", preview.get("importId"), "onlyValid", true)).get("imported"));
        verify(topology).createStaticPlannedLink(7L, 11L, null, 33L, 44L, "IP-001 配线链路");
        verify(jdbc, org.mockito.Mockito.times(2)).queryForObject(contains("insert into static_link_nodes"), eq(Long.class), any(Object[].class));
    }

    @Test
    void validateInfoPointsAcceptsLegacyXlsWorkbook() throws Exception {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of(
            "floor_id", 1L,
            "room_id", 2L,
            "normal_room", false,
            "wiring_room", true
        )));
        TemplateExcelImportService service = new TemplateExcelImportService(jdbcTemplate);

        Map<String, Object> result = service.validateInfoPoints(legacyWorkbook(
            "信息点",
            TemplateExcelImportService.INFO_POINT_HEADERS,
            List.of(List.of(
                "一号楼", "一层", "1", "弱电间", "101", "配线间", "TD-XLS-1",
                "172.19.21.20", "d0:11:e5:82:37:98", "HostXls", "运维部", "张三",
                "021-82738123", "Data", "Important"
            ))
        ));

        assertEquals(1, result.get("validCount"));
        assertEquals(0, result.get("invalidCount"));
    }

    @Test
    void previewIncludesExpiryAndCannotBeCommittedTwiceEvenConcurrently() throws Exception {
        TemplateExcelImportService service = new TemplateExcelImportService(mock(JdbcTemplate.class));
        Map<String, Object> preview = service.validateInfoPoints(workbook(
            "信息点",
            TemplateExcelImportService.INFO_POINT_HEADERS,
            List.of()
        ));
        assertTrue(String.valueOf(preview.get("expiresAt")).endsWith("Z"));

        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var submit = (java.util.concurrent.Callable<String>) () -> {
                ready.countDown();
                start.await();
                try {
                    service.commitInfoPoints(Map.of("importId", preview.get("importId")));
                    return "committed";
                } catch (ResponseStatusException error) {
                    return error.getReason();
                }
            };
            var first = executor.submit(submit);
            var second = executor.submit(submit);
            ready.await();
            start.countDown();
            assertEquals(
                List.of("committed", "导入预校验结果不存在、已过期、正在提交或Backend已重启，请重新上传校验；已提交数据不会撤销"),
                java.util.stream.Stream.of(first.get(), second.get()).sorted().toList()
            );
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void expiredPreviewMustBeRevalidated() throws Exception {
        TemplateExcelImportService service = new TemplateExcelImportService(
            mock(JdbcTemplate.class), null, Duration.ofNanos(1), 10, 100
        );
        Map<String, Object> preview = service.validateInfoPoints(workbook(
            "信息点",
            TemplateExcelImportService.INFO_POINT_HEADERS,
            List.of()
        ));

        ResponseStatusException error = assertThrows(
            ResponseStatusException.class,
            () -> service.commitInfoPoints(Map.of("importId", preview.get("importId")))
        );

        assertTrue(error.getReason().contains("已过期"));
    }

    @Test
    void previewCapacityLimitReturnsAnActionableError() throws Exception {
        TemplateExcelImportService service = new TemplateExcelImportService(
            mock(JdbcTemplate.class), null, Duration.ofMinutes(30), 1, 100
        );
        service.validateInfoPoints(workbook("信息点", TemplateExcelImportService.INFO_POINT_HEADERS, List.of()));

        ResponseStatusException error = assertThrows(
            ResponseStatusException.class,
            () -> service.validateInfoPoints(workbook("信息点", TemplateExcelImportService.INFO_POINT_HEADERS, List.of()))
        );

        assertEquals(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, error.getStatusCode());
        assertTrue(error.getReason().contains("容量已满"));
    }

    private MockMultipartFile workbook(String sheetName, List<String> headers, List<List<String>> rows) throws Exception {
        try (Workbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet(sheetName);
            var headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                headerRow.createCell(i).setCellValue(headers.get(i));
            }
            for (int r = 0; r < rows.size(); r++) {
                var row = sheet.createRow(r + 1);
                List<String> values = rows.get(r);
                for (int c = 0; c < values.size(); c++) {
                    row.createCell(c).setCellValue(values.get(c));
                }
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            workbook.write(output);
            return new MockMultipartFile("file", "template.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", output.toByteArray());
        }
    }

    private MockMultipartFile legacyWorkbook(String sheetName, List<String> headers, List<List<String>> rows) throws Exception {
        try (Workbook workbook = new HSSFWorkbook()) {
            var sheet = workbook.createSheet(sheetName);
            var headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                headerRow.createCell(i).setCellValue(headers.get(i));
            }
            for (int r = 0; r < rows.size(); r++) {
                var row = sheet.createRow(r + 1);
                List<String> values = rows.get(r);
                for (int c = 0; c < values.size(); c++) {
                    row.createCell(c).setCellValue(values.get(c));
                }
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            workbook.write(output);
            return new MockMultipartFile("file", "template.xls", "application/vnd.ms-excel", output.toByteArray());
        }
    }

    private Map<String, Object> exportRecord(
        String buildingName,
        String floorName,
        int floorNo,
        String roomName,
        String roomCode,
        String roomType,
        String infoPointCode,
        String hostName,
        String serviceType,
        String importanceLevel
    ) {
        return Map.ofEntries(
            Map.entry("building_name", buildingName),
            Map.entry("floor_name", floorName),
            Map.entry("floor_no", floorNo),
            Map.entry("room_name", roomName),
            Map.entry("room_code", roomCode),
            Map.entry("room_type", roomType),
            Map.entry("info_point_code", infoPointCode),
            Map.entry("ip_address", "172.19.21.19"),
            Map.entry("mac_address", "d0:11:e5:82:37:99"),
            Map.entry("host_name", hostName),
            Map.entry("department", "开发部"),
            Map.entry("person_name", "张三"),
            Map.entry("phone", "021-82738123"),
            Map.entry("service_type", serviceType),
            Map.entry("importance_level", importanceLevel)
        );
    }

    private List<String> rowValues(org.apache.poi.ss.usermodel.Row row) {
        return rowValues(row, TemplateExcelImportService.INFO_POINT_HEADERS.size());
    }

    private List<String> rowValues(org.apache.poi.ss.usermodel.Row row, int size) {
        DataFormatter formatter = new DataFormatter();
        List<String> values = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            values.add(formatter.formatCellValue(row.getCell(index)));
        }
        return values;
    }

    private Map<String, Object> location(long buildingId, long roomId, boolean wiringRoom) {
        return Map.of(
            "building_id", buildingId,
            "floor_id", 2L,
            "room_id", roomId,
            "room_type", wiringRoom ? "WIRING" : "NORMAL",
            "normal_room", !wiringRoom,
            "wiring_room", wiringRoom
        );
    }

    private Map<String, Object> device(long deviceId, long rackId, String deviceType) {
        return Map.of(
            "device_id", deviceId,
            "rack_id", rackId,
            "device_type", deviceType,
            "status", "ACTIVE",
            "profile_status", "READY",
            "rack_status", "ACTIVE"
        );
    }

    private Map<String, Object> port(long id, int portId, String portName) {
        return Map.of(
            "id", id,
            "port_id", portId,
            "port_name", portName,
            "port_type", "RJ45", "port_purpose", "BUSINESS",
            "status", "FREE"
        );
    }
}
