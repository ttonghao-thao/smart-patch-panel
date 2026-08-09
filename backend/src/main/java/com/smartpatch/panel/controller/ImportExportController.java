package com.smartpatch.panel.controller;

import com.smartpatch.panel.phase2.CsvResponse;
import com.smartpatch.panel.importing.CsvParser;
import com.smartpatch.panel.importing.ImportModule;
import com.smartpatch.panel.service.NmsPortRelationImportService;
import com.smartpatch.panel.service.TemplateExcelImportService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ImportExportController {

    private final JdbcTemplate jdbcTemplate;
    private final NmsPortRelationImportService nmsPortRelationImportService;
    private final TemplateExcelImportService templateExcelImportService;

    @GetMapping("/imports/templates/{module}")
    public ResponseEntity<byte[]> template(@PathVariable String module) {
        rejectLegacyStaticLinkOperation(module);
        ImportModule importModule = requireImportModule(module);
        return CsvResponse.download(module + "-template.csv", String.join(",", importModule.headers()) + "\n");
    }

    @PostMapping("/imports/{module}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> importFile(@PathVariable String module, @RequestParam("file") MultipartFile file) throws IOException {
        rejectLegacyStaticLinkOperation(module);
        List<String> headers = requireImportModule(module).headers();
        Map<String, Object> job = jdbcTemplate.queryForMap(
            "insert into import_jobs(module, file_name, status) values (?, ?, 'RUNNING') returning *",
            module,
            file.getOriginalFilename()
        );
        long jobId = ((Number) job.get("id")).longValue();

        int total = 0;
        int success = 0;
        int failure = 0;
        for (Map<String, String> row : readRows(file, headers)) {
            total++;
            try {
                insertImportedRow(module, row);
                success++;
            } catch (RuntimeException ex) {
                failure++;
                jdbcTemplate.update(
                    "insert into import_failures(job_id, row_no, source_payload, error_message) values (?, ?, ?, ?)",
                    jobId,
                    total + 1,
                    row.toString(),
                    ex.getMessage()
                );
            }
        }

        String status = failure == 0 ? "SUCCESS" : success == 0 ? "FAILED" : "PARTIAL_SUCCESS";
        return jdbcTemplate.queryForMap(
            """
                update import_jobs
                set status = ?, total_count = ?, success_count = ?, failure_count = ?, updated_at = now()
                where id = ?
                returning *
                """,
            status,
            total,
            success,
            failure,
            jobId
        );
    }

    @GetMapping("/imports/jobs/{id}/failures")
    public Map<String, Object> failures(@PathVariable Long id) {
        return Map.of("records", jdbcTemplate.queryForList("select * from import_failures where job_id = ? order by row_no", id));
    }

    @GetMapping("/exports/{module}")
    public ResponseEntity<byte[]> export(@PathVariable String module) throws IOException {
        rejectLegacyStaticLinkOperation(module);
        if ("info-points".equals(module)) {
            String filename = "info-points-export.xlsx";
            byte[] content = templateExcelImportService.exportInfoPoints();
            recordExport(module, filename);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
            return ResponseEntity.ok().headers(headers).body(content);
        }
        List<Map<String, Object>> rows = queryExportRows(module);
        StringBuilder csv = new StringBuilder();
        if (!rows.isEmpty()) {
            csv.append(String.join(",", rows.get(0).keySet())).append("\n");
            for (Map<String, Object> row : rows) {
                csv.append(row.values().stream().map(value -> escape(value == null ? "" : String.valueOf(value))).reduce((a, b) -> a + "," + b).orElse("")).append("\n");
            }
        }
        String filename = module + "-export.csv";
        recordExport(module, filename);
        return CsvResponse.download(filename, csv.toString());
    }

    private List<Map<String, String>> readRows(MultipartFile file, List<String> headers) throws IOException {
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (filename.endsWith(".xlsx")) {
            return readXlsxRows(file, headers);
        }
        return readCsvRows(file, headers);
    }

    private List<Map<String, String>> readCsvRows(MultipartFile file, List<String> headers) throws IOException {
        String content = new String(file.getBytes(), StandardCharsets.UTF_8);
        List<Map<String, String>> rows = new ArrayList<>();
        List<List<String>> csvRows = CsvParser.parse(content);
        List<String> actualHeaders = !csvRows.isEmpty() && csvRows.get(0).stream().anyMatch(StringUtils::hasText)
            ? csvRows.get(0)
            : headers;
        for (int i = 1; i < csvRows.size(); i++) {
            List<String> values = csvRows.get(i);
            if (values.stream().noneMatch(StringUtils::hasText)) {
                continue;
            }
            rows.add(toMap(actualHeaders, values));
        }
        return rows;
    }

    private List<Map<String, String>> readXlsxRows(MultipartFile file, List<String> headers) throws IOException {
        List<Map<String, String>> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (var workbook = WorkbookFactory.create(file.getInputStream())) {
            var sheet = workbook.getSheetAt(0);
            List<String> actualHeaders = readXlsxHeaders(sheet.getRow(0), formatter, headers);
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) {
                    continue;
                }
                String[] values = new String[actualHeaders.size()];
                for (int j = 0; j < actualHeaders.size(); j++) {
                    Cell cell = row.getCell(j);
                    values[j] = cell == null ? "" : formatter.formatCellValue(cell);
                }
                if (Arrays.stream(values).noneMatch(StringUtils::hasText)) {
                    continue;
                }
                rows.add(toMap(actualHeaders, List.of(values)));
            }
        }
        return rows;
    }

    private List<String> readXlsxHeaders(Row headerRow, DataFormatter formatter, List<String> fallbackHeaders) {
        if (headerRow == null || headerRow.getLastCellNum() <= 0) {
            return fallbackHeaders;
        }
        List<String> headers = new ArrayList<>();
        for (int i = 0; i < headerRow.getLastCellNum(); i++) {
            Cell cell = headerRow.getCell(i);
            headers.add(cell == null ? "" : formatter.formatCellValue(cell).trim());
        }
        return headers.stream().anyMatch(StringUtils::hasText) ? headers : fallbackHeaders;
    }

    private Map<String, String> toMap(List<String> headers, List<String> values) {
        LinkedHashMap<String, String> row = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            row.put(headers.get(i), i < values.size() ? values.get(i).trim() : "");
        }
        return row;
    }

    private void insertImportedRow(String module, Map<String, String> row) {
        switch (module) {
            case "info-points" -> {
                String code = value(row, "编号", "code");
                String macAddress = value(row, "MAC地址", "MAC 地址", "mac_address");
                if (!StringUtils.hasText(code) || !StringUtils.hasText(macAddress)) {
                    throw new IllegalArgumentException("编号 and MAC地址 are required");
                }
                String location = normalizePath(value(row, "位置", "location"));
                LocationRef locationRef = resolveRoomLocation(location);
                String importanceLevel = normalizeImportance(value(row, "等级（重要/普通）", "importance_level"));
                String serviceType = normalizeServiceType(value(row, "类型（数据/语音）", "等级（数据/语音）", "service_type"));
                Map<String, Object> point = jdbcTemplate.queryForMap(
                    """
                        insert into info_points(code, name, location, floor_id, room_id, importance_level, service_type, status)
                        values (?, ?, ?, ?, ?, ?, ?, 'ACTIVE')
                        returning *
                        """,
                    code,
                    StringUtils.hasText(value(row, "名称", "name")) ? value(row, "名称", "name") : code,
                    location,
                    locationRef.floorId(),
                    locationRef.roomId(),
                    importanceLevel,
                    serviceType
                );
                String ipAddress = value(row, "IP地址", "IP 地址", "ip_address");
                String department = value(row, "归属部门", "department");
                String personName = value(row, "联系人", "person_name");
                String phone = value(row, "电话", "phone");
                jdbcTemplate.update(
                    """
                        insert into info_point_profiles(info_point_id, person_name, phone, department, ip_address, mac_address, search_text)
                        values (?, ?, ?, ?, ?, ?, ?)
                        """,
                    point.get("id"),
                    personName,
                    phone,
                    department,
                    ipAddress,
                    macAddress,
                    buildSearchText(code, location, macAddress, ipAddress, department, personName, phone, importanceLevel, serviceType)
                );
            }
            case "devices" -> jdbcTemplate.update(
                """
                    insert into devices(device_id, rack_id, device_type, vendor, model, ip_address, start_u, u_height, status)
                    values (?, nullif(?, '')::bigint, ?, ?, ?, ?, coalesce(nullif(?, '')::int, 1), coalesce(nullif(?, '')::int, 1), coalesce(nullif(?, ''), 'ACTIVE'))
                    """,
                row.get("device_id"),
                row.get("rack_id"),
                row.get("device_type"),
                row.get("vendor"),
                row.get("model"),
                row.get("ip_address"),
                row.get("start_u"),
                row.get("u_height"),
                row.get("status")
            );
            case "nms-port-relations" -> nmsPortRelationImportService.importRow(row);
            default -> throw new IllegalArgumentException("Unsupported import module: " + module);
        }
    }

    private LocationRef resolveRoomLocation(String location) {
        List<String> parts = splitPath(location);
        if (parts.size() < 3) {
            throw new IllegalArgumentException("位置 must use 楼栋名称｜楼层名称｜房间名称");
        }
        Map<String, Object> result = jdbcTemplate.queryForMap(
            """
                select f.id as floor_id, r.id as room_id
                from buildings b
                join floors f on f.building_id = b.id
                join rooms r on r.floor_id = f.id
                where b.name = ? and f.name = ? and (r.name = ? or r.code = ?)
                order by r.id
                limit 1
                """,
            parts.get(0),
            parts.get(1),
            parts.get(2),
            parts.get(2)
        );
        return new LocationRef(((Number) result.get("floor_id")).longValue(), ((Number) result.get("room_id")).longValue());
    }

    private String value(Map<String, String> row, String... keys) {
        for (String key : keys) {
            String value = row.get(key);
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private String normalizePath(String value) {
        return splitPath(value).isEmpty() ? "" : String.join("｜", splitPath(value));
    }

    private List<String> splitPath(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        return Arrays.stream(value.split("[｜|]"))
            .map(String::trim)
            .filter(StringUtils::hasText)
            .toList();
    }

    private String normalizeImportance(String value) {
        if (!StringUtils.hasText(value)) {
            return "NORMAL";
        }
        String text = value.trim().toUpperCase(Locale.ROOT);
        return switch (text) {
            case "重要", "IMPORTANT", "HIGH" -> "IMPORTANT";
            default -> "NORMAL";
        };
    }

    private String normalizeServiceType(String value) {
        if (!StringUtils.hasText(value)) {
            return "DATA";
        }
        String text = value.trim().toUpperCase(Locale.ROOT);
        return switch (text) {
            case "语音", "VOICE", "PHONE" -> "VOICE";
            default -> "DATA";
        };
    }

    private String buildSearchText(String... values) {
        return Arrays.stream(values)
            .filter(StringUtils::hasText)
            .reduce((left, right) -> left + " " + right)
            .orElse("");
    }

    private List<Map<String, Object>> queryExportRows(String module) {
        return switch (module) {
            case "devices" -> jdbcTemplate.queryForList("select * from devices order by id desc");
            case "alerts" -> jdbcTemplate.queryForList("select * from alerts order by id desc");
            case "commands" -> jdbcTemplate.queryForList("select * from commands order by id desc");
            case "nms-port-relations" -> jdbcTemplate.queryForList("select * from nms_relation_status_view order by updated_at desc");
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported export module: " + module);
        };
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
        return escaped.contains(",") || escaped.contains("\"") || escaped.contains("\n") || escaped.contains("\r") ? "\"" + escaped + "\"" : escaped;
    }

    private ImportModule requireImportModule(String module) {
        return ImportModule.find(module)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported import module: " + module));
    }

    private void rejectLegacyStaticLinkOperation(String module) {
        if ("static-links".equals(module)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "静态链路请使用机柜管理中的静态链路模板和静态链路导入"
            );
        }
    }

    private record LocationRef(Long floorId, Long roomId) {
    }
}
