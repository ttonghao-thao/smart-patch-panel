package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

class TemplateExcelImportServiceTest {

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
            List.of("一号楼", "一层", "1F", "办公室", "102", "普通房间", "TD1", "172.19.21.19", "d0:11:e5:82:37:99", "Hostname1", "开发部", "聂文", "021-82738123,13234234123", "Data", "Common"),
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
}
