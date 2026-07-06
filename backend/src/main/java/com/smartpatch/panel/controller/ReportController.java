package com.smartpatch.panel.controller;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/{type}")
    public Map<String, Object> report(
        @PathVariable String type,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String startDate,
        @RequestParam(required = false) String endDate
    ) {
        List<Map<String, Object>> rows = rows(type, keyword, startDate, endDate);
        return Map.of(
            "type", type,
            "filters", Map.of("keyword", keyword == null ? "" : keyword, "startDate", startDate == null ? "" : startDate, "endDate", endDate == null ? "" : endDate),
            "rows", rows,
            "chart", rows.stream().limit(20).toList()
        );
    }

    @GetMapping("/{type}/export")
    public ResponseEntity<byte[]> export(
        @PathVariable String type,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String startDate,
        @RequestParam(required = false) String endDate
    ) throws Exception {
        List<Map<String, Object>> rows = rows(type, keyword, startDate, endDate);
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet(type);
            if (!rows.isEmpty()) {
                var keys = List.copyOf(rows.get(0).keySet());
                var header = sheet.createRow(0);
                for (int i = 0; i < keys.size(); i++) {
                    header.createCell(i).setCellValue(keys.get(i));
                }
                for (int r = 0; r < rows.size(); r++) {
                    var row = sheet.createRow(r + 1);
                    for (int c = 0; c < keys.size(); c++) {
                        Object value = rows.get(r).get(keys.get(c));
                        row.createCell(c).setCellValue(value == null ? "" : String.valueOf(value));
                    }
                }
                for (int i = 0; i < keys.size(); i++) {
                    sheet.autoSizeColumn(i);
                }
            }
            workbook.write(out);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDisposition(ContentDisposition.attachment().filename(type + "-report.xlsx").build());
            return ResponseEntity.ok().headers(headers).body(out.toByteArray());
        }
    }

    @GetMapping("/{type}/drilldown")
    public Map<String, Object> drilldown(
        @PathVariable String type,
        @RequestParam String dimension,
        @RequestParam String value
    ) {
        String like = "%" + value.toLowerCase() + "%";
        List<Map<String, Object>> rows = switch (type) {
            case "info-point-usage" -> jdbcTemplate.queryForList("select * from info_points where lower(status) = lower(?) order by id desc limit 100", value);
            case "patch-port-usage" -> jdbcTemplate.queryForList("select * from ports where lower(status) = lower(?) order by id desc limit 100", value);
            case "department-info-points" -> jdbcTemplate.queryForList("select ip.*, p.department, p.person_name, p.phone from info_point_profiles p join info_points ip on ip.id = p.info_point_id where lower(coalesce(p.department, '')) like ? order by ip.id desc limit 100", like);
            case "commands" -> jdbcTemplate.queryForList("select * from commands where lower(status) = lower(?) order by id desc limit 100", value);
            case "port-alerts" -> jdbcTemplate.queryForList("select * from alerts where lower(alert_type) = lower(?) or lower(severity) = lower(?) order by last_seen_at desc limit 100", value, value);
            case "links" -> jdbcTemplate.queryForList("select * from static_links where lower(status) = lower(?) order by id desc limit 100", value);
            default -> jdbcTemplate.queryForList("select ? as dimension, ? as value", dimension, value);
        };
        return Map.of("type", type, "dimension", dimension, "value", value, "rows", rows);
    }

    private List<Map<String, Object>> rows(String type, String keyword, String startDate, String endDate) {
        String like = "%" + (keyword == null ? "" : keyword.toLowerCase()) + "%";
        return switch (type) {
            case "info-point-usage" -> jdbcTemplate.queryForList("select status, count(*) as count from info_points group by status");
            case "patch-port-usage" -> jdbcTemplate.queryForList("select status, count(*) as count from ports group by status");
            case "department-info-points" -> jdbcTemplate.queryForList("select coalesce(department, '未设置') as department, count(*) as count from info_point_profiles where lower(coalesce(search_text, '')) like ? group by department", like);
            case "commands" -> jdbcTemplate.queryForList("select status, command_type, count(*) as count from commands where lower(coalesce(command_no, '') || ' ' || coalesce(command_type, '') || ' ' || coalesce(issued_by, '')) like ? group by status, command_type", like);
            case "port-alerts" -> jdbcTemplate.queryForList("select alert_type, severity, status, count(*) as count from alerts where lower(coalesce(title, '') || ' ' || coalesce(content, '')) like ? group by alert_type, severity, status", like);
            case "links" -> jdbcTemplate.queryForList("select status, owner_department, count(*) as count from static_links where lower(coalesce(link_code, '') || ' ' || coalesce(name, '') || ' ' || coalesce(owner_department, '')) like ? group by status, owner_department", like);
            case "assets" -> jdbcTemplate.queryForList(
                """
                    select 'buildings' as asset, count(*) as count from buildings
                    union all select 'rooms', count(*) from rooms
                    union all select 'racks', count(*) from racks
                    union all select 'devices', count(*) from devices
                    union all select 'ports', count(*) from ports
                    """
            );
            case "devices" -> jdbcTemplate.queryForList("select id, name, device_type, vendor, model, ip_address, serial_no, asset_no, status from devices where lower(coalesce(name, '') || ' ' || coalesce(ip_address, '') || ' ' || coalesce(model, '') || ' ' || coalesce(serial_no, '')) like ? order by id desc", like);
            default -> jdbcTemplate.queryForList("select report_type, title, created_at from report_snapshots order by id desc");
        };
    }
}
