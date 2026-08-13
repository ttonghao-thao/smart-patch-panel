package com.smartpatch.panel.controller;

import com.smartpatch.panel.phase2.CsvResponse;
import com.smartpatch.panel.service.TemplateExcelImportService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ImportExportController {

    private final JdbcTemplate jdbcTemplate;
    private final TemplateExcelImportService templateExcelImportService;

    /**
     * Formal export entry points retained by the information-point and command pages.
     * Legacy batch-operation imports/templates and raw asset exports were removed with
     * the batch-operation menu.
     */
    @GetMapping("/exports/{module}")
    public ResponseEntity<byte[]> export(@PathVariable String module) throws IOException {
        if ("info-points".equals(module)) {
            String filename = "info-points-export.xlsx";
            byte[] content = templateExcelImportService.exportInfoPoints();
            recordExport(module, filename);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
            return ResponseEntity.ok().headers(headers).body(content);
        }
        if ("commands".equals(module)) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("select * from commands order by id desc");
            StringBuilder csv = new StringBuilder();
            if (!rows.isEmpty()) {
                csv.append(String.join(",", rows.get(0).keySet())).append("\n");
                for (Map<String, Object> row : rows) {
                    csv.append(row.values().stream()
                        .map(value -> escape(value == null ? "" : String.valueOf(value)))
                        .reduce((a, b) -> a + "," + b)
                        .orElse(""))
                        .append("\n");
                }
            }
            String filename = "commands-export.csv";
            recordExport(module, filename);
            return CsvResponse.download(filename, csv.toString());
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该导出入口已下线，请使用对应业务页面");
    }

    private void recordExport(String module, String filename) {
        jdbcTemplate.update(
            "insert into export_jobs(module, status, file_name, operator_name) values (?, 'SUCCESS', ?, 'system')",
            module,
            filename
        );
    }

    private String escape(String value) {
        String escaped = value.replace("\"", "\"\"");
        return escaped.contains(",") || escaped.contains("\"") || escaped.contains("\n") || escaped.contains("\r")
            ? "\"" + escaped + "\""
            : escaped;
    }
}
