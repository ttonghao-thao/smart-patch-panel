package com.smartpatch.panel.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.TemplateExcelImportService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

class ImportExportControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final TemplateExcelImportService templateExcelImportService = org.mockito.Mockito.mock(TemplateExcelImportService.class);
    private final ImportExportController controller = new ImportExportController(
        jdbcTemplate,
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
    void exportsCommandsAsCsvForTheFormalCommandPage() throws Exception {
        when(jdbcTemplate.queryForList("select * from commands order by id desc"))
            .thenReturn(java.util.List.of(java.util.Map.of("id", 1L, "status", "SUCCESS")));

        var response = controller.export("commands");

        Assertions.assertEquals("commands-export.csv", response.getHeaders().getContentDisposition().getFilename());
        Assertions.assertEquals(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8), response.getHeaders().getContentType());
        verify(jdbcTemplate).update(
            eq("insert into export_jobs(module, status, file_name, operator_name) values (?, 'SUCCESS', ?, 'system')"),
            eq("commands"),
            eq("commands-export.csv")
        );
    }
}
