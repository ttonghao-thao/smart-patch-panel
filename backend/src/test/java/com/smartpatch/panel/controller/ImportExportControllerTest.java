package com.smartpatch.panel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.NmsPortRelationImportService;
import com.smartpatch.panel.service.TemplateExcelImportService;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class ImportExportControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final TemplateExcelImportService templateExcelImportService = org.mockito.Mockito.mock(TemplateExcelImportService.class);
    private final ImportExportController controller = new ImportExportController(
        jdbcTemplate,
        org.mockito.Mockito.mock(NmsPortRelationImportService.class),
        templateExcelImportService
    );

    @Test
    void exportsInfoPointsAsImportCompatibleWorkbook() throws Exception {
        byte[] workbook = new byte[] {1, 2, 3};
        when(templateExcelImportService.exportInfoPoints()).thenReturn(workbook);

        var response = controller.export("info-points");

        Assertions.assertArrayEquals(workbook, response.getBody());
        Assertions.assertEquals(
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            response.getHeaders().getContentType()
        );
        Assertions.assertEquals("info-points-export.xlsx", response.getHeaders().getContentDisposition().getFilename());
        verify(jdbcTemplate).update(
            any(String.class),
            eq("info-points"),
            eq("info-points-export.xlsx")
        );
    }

    @Test
    void importsInfoPointByChineseHeadersAndLocationPath() throws Exception {
        when(jdbcTemplate.queryForMap(any(String.class), eq("研发楼"), eq("1F"), eq("办公室"), eq("办公室")))
            .thenReturn(Map.of("floor_id", 2L, "room_id", 3L));
        when(jdbcTemplate.queryForMap(any(String.class), eq("IP-001"), eq("IP-001"), eq("研发楼｜1F｜办公室"), eq(2L), eq(3L), eq("IMPORTANT"), eq("DATA")))
            .thenReturn(Map.of("id", 9L));

        invokeInsert("info-points", Map.of(
            "编号", "IP-001",
            "位置", "研发楼｜1F｜办公室",
            "MAC地址", "AA:BB:CC:DD:EE:FF",
            "IP地址", "192.168.1.10",
            "归属部门", "研发部",
            "联系人", "小陈",
            "电话", "13800000000",
            "等级（重要/普通）", "重要",
            "类型（数据/语音）", "数据"
        ));

        verify(jdbcTemplate).update(
            any(String.class),
            eq(9L),
            eq("小陈"),
            eq("13800000000"),
            eq("研发部"),
            eq("192.168.1.10"),
            eq("AA:BB:CC:DD:EE:FF"),
            eq("IP-001 研发楼｜1F｜办公室 AA:BB:CC:DD:EE:FF 192.168.1.10 研发部 小陈 13800000000 IMPORTANT DATA")
        );
    }

    @Test
    void rejectsLegacyStaticLinkTemplateImportAndExportPath() {
        Assertions.assertThrows(ResponseStatusException.class, () -> controller.template("static-links"));
        Assertions.assertThrows(ResponseStatusException.class, () -> controller.export("static-links"));
    }

    private void invokeInsert(String module, Map<String, String> row) throws Exception {
        Method method = ImportExportController.class.getDeclaredMethod("insertImportedRow", String.class, Map.class);
        method.setAccessible(true);
        method.invoke(controller, module, row);
    }
}
