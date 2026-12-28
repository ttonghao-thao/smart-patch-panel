package com.smartpatch.panel.controller;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private static final Set<String> CURRENT_REPORTS = Set.of(
        "info-point-usage", "patch-port-usage", "department-info-points", "links", "assets", "devices"
    );
    private static final Set<String> EVENT_REPORTS = Set.of("commands", "port-alerts");
    private static final Set<String> KEYWORD_REPORTS = Set.of(
        "info-point-usage", "patch-port-usage", "department-info-points", "commands", "port-alerts", "links", "devices"
    );
    private static final Set<String> DRILLDOWN_REPORTS = Set.of(
        "info-point-usage", "patch-port-usage", "department-info-points", "commands", "port-alerts", "links"
    );

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/{type}")
    public Map<String, Object> report(
        @PathVariable String type,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String startDate,
        @RequestParam(required = false) String endDate
    ) {
        ReportFilter filter = validateFilter(type, keyword, startDate, endDate);
        List<Map<String, Object>> rows = rows(type, filter);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("semantics", CURRENT_REPORTS.contains(type) ? "CURRENT_INVENTORY" : "PERIOD_EVENTS");
        result.put("dateField", dateField(type));
        result.put("keywordEnabled", KEYWORD_REPORTS.contains(type));
        result.put("dateEnabled", EVENT_REPORTS.contains(type));
        result.put("drilldownEnabled", DRILLDOWN_REPORTS.contains(type));
        result.put("filters", filter.toMap());
        result.put("rows", rows);
        result.put("chart", rows.stream().limit(20).toList());
        return result;
    }

    @GetMapping("/{type}/export")
    public ResponseEntity<byte[]> export(
        @PathVariable String type,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String startDate,
        @RequestParam(required = false) String endDate
    ) throws Exception {
        ReportFilter filter = validateFilter(type, keyword, startDate, endDate);
        List<Map<String, Object>> rows = rows(type, filter);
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
        @RequestParam String value,
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String startDate,
        @RequestParam(required = false) String endDate,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        ReportFilter filter = validateFilter(type, keyword, startDate, endDate);
        if (!DRILLDOWN_REPORTS.contains(type) || !expectedDimension(type).equals(dimension)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该报表不支持此下钻维度");
        }
        if (page < 1 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "页码必须大于等于1，每页数量必须为1到100");
        }
        DrilldownPage drilldownPage = drilldownRows(type, value, filter, page, size);
        return Map.of(
            "type", type,
            "dimension", dimension,
            "value", value,
            "filters", filter.toMap(),
            "total", drilldownPage.total(),
            "page", page,
            "size", size,
            "pages", drilldownPage.total() == 0 ? 0 : (drilldownPage.total() + size - 1) / size,
            "rows", drilldownPage.rows()
        );
    }

    private List<Map<String, Object>> rows(String type, ReportFilter filter) {
        String like = filter.like();
        return switch (type) {
            case "info-point-usage" -> jdbcTemplate.queryForList(
                "select ip.status, count(*) as count from info_points ip where lower(concat_ws(' ', ip.code, ip.name, ip.location, ip.service_type, (select t.name from info_point_types t where t.code = ip.service_type))) like ? group by ip.status order by ip.status",
                like
            );
            case "patch-port-usage" -> jdbcTemplate.queryForList(
                "select p.status, count(*) as count from ports p join devices d on d.id = p.device_id where d.device_type in ('ELECTRONIC_PATCH_PANEL','PASSIVE_PATCH_PANEL') and lower(concat_ws(' ', d.device_id, p.port_name, p.port_id::text)) like ? group by p.status order by p.status",
                like
            );
            case "department-info-points" -> jdbcTemplate.queryForList(
                "select coalesce(nullif(btrim(profile.department), ''), '未设置') as department, count(*) as count from info_points ip left join info_point_profiles profile on profile.info_point_id = ip.id where lower(concat_ws(' ', ip.code, ip.name, profile.search_text, profile.department, ip.service_type, (select t.name from info_point_types t where t.code = ip.service_type))) like ? group by coalesce(nullif(btrim(profile.department), ''), '未设置') order by department",
                like
            );
            case "commands" -> queryEventRows(
                "select c.status, count(*) as count from commands c where lower(concat_ws(' ', c.command_no, c.command_type, c.issued_by, c.dtu_code)) like ?",
                "c.created_at", " group by c.status order by c.status", filter
            );
            case "port-alerts" -> queryEventRows(
                "select a.alert_type, count(*) as count from alerts a where a.source_type in ('PATCH_PANEL_PORT', 'DEVICE_PORT') and lower(concat_ws(' ', a.alert_no, a.alert_type, a.severity, a.title, a.content)) like ?",
                "a.first_seen_at", " group by a.alert_type order by a.alert_type", filter
            );
            case "links" -> jdbcTemplate.queryForList(
                "select sl.status, count(*) as count from static_links sl where lower(concat_ws(' ', sl.link_code, sl.name, sl.owner_department)) like ? group by sl.status order by sl.status",
                like
            );
            case "assets" -> jdbcTemplate.queryForList(
                "select 'buildings' as asset, count(*) as count from buildings "
                    + "union all select 'rooms', count(*) from rooms "
                    + "union all select 'racks', count(*) from racks "
                    + "union all select 'devices', count(*) from devices "
                    + "union all select 'ports', count(*) from ports"
            );
            case "devices" -> jdbcTemplate.queryForList(
                "select id, device_id, device_type, vendor, model, ip_address, serial_no, status from devices where lower(concat_ws(' ', device_id, device_type, ip_address, model, serial_no)) like ? order by id desc",
                like
            );
            default -> throw unsupportedType(type);
        };
    }

    private DrilldownPage drilldownRows(String type, String value, ReportFilter filter, int page, int size) {
        String like = filter.like();
        DrilldownQuery query = switch (type) {
            case "info-point-usage" -> new DrilldownQuery(
                "select ip.* from info_points ip where lower(ip.status) = lower(?) and lower(concat_ws(' ', ip.code, ip.name, ip.location, ip.service_type, (select t.name from info_point_types t where t.code = ip.service_type))) like ?",
                "ip.id desc",
                List.of(value, like)
            );
            case "patch-port-usage" -> new DrilldownQuery(
                "select p.* from ports p join devices d on d.id = p.device_id where d.device_type in ('ELECTRONIC_PATCH_PANEL','PASSIVE_PATCH_PANEL') and lower(p.status) = lower(?) and lower(concat_ws(' ', d.device_id, p.port_name, p.port_id::text)) like ?",
                "p.id desc",
                List.of(value, like)
            );
            case "department-info-points" -> new DrilldownQuery(
                "select ip.*, profile.department, profile.person_name, profile.phone from info_points ip left join info_point_profiles profile on profile.info_point_id = ip.id where coalesce(nullif(btrim(profile.department), ''), '未设置') = ? and lower(concat_ws(' ', ip.code, ip.name, profile.search_text, profile.department, ip.service_type, (select t.name from info_point_types t where t.code = ip.service_type))) like ?",
                "ip.id desc",
                List.of(value, like)
            );
            case "commands" -> eventDrilldownQuery(
                "select c.* from commands c where lower(c.status) = lower(?) and lower(concat_ws(' ', c.command_no, c.command_type, c.issued_by, c.dtu_code)) like ?",
                "c.created_at", "c.created_at desc, c.id desc", filter, value
            );
            case "port-alerts" -> eventDrilldownQuery(
                "select a.* from alerts a where a.source_type in ('PATCH_PANEL_PORT', 'DEVICE_PORT') and lower(a.alert_type) = lower(?) and lower(concat_ws(' ', a.alert_no, a.alert_type, a.severity, a.title, a.content)) like ?",
                "a.first_seen_at", "a.first_seen_at desc, a.id desc", filter, value
            );
            case "links" -> new DrilldownQuery(
                "select sl.* from static_links sl where lower(sl.status) = lower(?) and lower(concat_ws(' ', sl.link_code, sl.name, sl.owner_department)) like ?",
                "sl.id desc",
                List.of(value, like)
            );
            default -> throw unsupportedType(type);
        };
        Object[] args = query.args().toArray();
        Long totalValue = jdbcTemplate.queryForObject(
            "select count(*) from (" + query.sql() + ") report_drilldown",
            Long.class,
            args
        );
        List<Object> pageArgs = new ArrayList<>(query.args());
        pageArgs.add(size);
        pageArgs.add((long) (page - 1) * size);
        List<Map<String, Object>> pageRows = jdbcTemplate.queryForList(
            query.sql() + " order by " + query.orderBy() + " limit ? offset ?",
            pageArgs.toArray()
        );
        return new DrilldownPage(totalValue == null ? 0 : totalValue, pageRows);
    }

    private DrilldownQuery eventDrilldownQuery(
        String prefix, String timeColumn, String orderBy, ReportFilter filter, Object... leadingArgs
    ) {
        StringBuilder sql = new StringBuilder(prefix);
        List<Object> args = new ArrayList<>();
        for (Object leadingArg : leadingArgs) {
            args.add(leadingArg);
        }
        args.add(filter.like());
        if (filter.startDate() != null) {
            sql.append(" and ").append(timeColumn).append(" >= ?::date");
            args.add(filter.startDate().toString());
        }
        if (filter.endDate() != null) {
            sql.append(" and ").append(timeColumn).append(" < (?::date + interval '1 day')");
            args.add(filter.endDate().toString());
        }
        return new DrilldownQuery(sql.toString(), orderBy, args);
    }

    private List<Map<String, Object>> queryEventRows(
        String prefix, String timeColumn, String suffix, ReportFilter filter, Object... leadingArgs
    ) {
        StringBuilder sql = new StringBuilder(prefix);
        List<Object> args = new ArrayList<>();
        for (Object leadingArg : leadingArgs) {
            args.add(leadingArg);
        }
        args.add(filter.like());
        if (filter.startDate() != null) {
            sql.append(" and ").append(timeColumn).append(" >= ?::date");
            args.add(filter.startDate().toString());
        }
        if (filter.endDate() != null) {
            sql.append(" and ").append(timeColumn).append(" < (?::date + interval '1 day')");
            args.add(filter.endDate().toString());
        }
        sql.append(suffix);
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    private ReportFilter validateFilter(String type, String keyword, String startDate, String endDate) {
        if (!CURRENT_REPORTS.contains(type) && !EVENT_REPORTS.contains(type)) {
            throw unsupportedType(type);
        }
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        if (!KEYWORD_REPORTS.contains(type) && StringUtils.hasText(normalizedKeyword)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该报表不支持关键词筛选");
        }
        LocalDate start = parseDate(startDate, "开始日期");
        LocalDate end = parseDate(endDate, "结束日期");
        if (CURRENT_REPORTS.contains(type) && (start != null || end != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前存量报表不支持日期筛选");
        }
        if (start != null && end != null && end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "结束日期不能早于开始日期");
        }
        return new ReportFilter(normalizedKeyword, start, end);
    }

    private LocalDate parseDate(String value, String label) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "格式必须为 YYYY-MM-DD", error);
        }
    }

    private String expectedDimension(String type) {
        return switch (type) {
            case "info-point-usage", "patch-port-usage", "commands", "links" -> "status";
            case "department-info-points" -> "department";
            case "port-alerts" -> "alert_type";
            default -> "";
        };
    }

    private String dateField(String type) {
        return switch (type) {
            case "commands" -> "created_at";
            case "port-alerts" -> "first_seen_at";
            default -> "";
        };
    }

    private ResponseStatusException unsupportedType(String type) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的报表类型: " + type);
    }

    private record ReportFilter(String keyword, LocalDate startDate, LocalDate endDate) {
        String like() {
            return "%" + keyword.toLowerCase(java.util.Locale.ROOT) + "%";
        }

        Map<String, Object> toMap() {
            return Map.of(
                "keyword", keyword,
                "startDate", startDate == null ? "" : startDate.toString(),
                "endDate", endDate == null ? "" : endDate.toString()
            );
        }
    }

    private record DrilldownQuery(String sql, String orderBy, List<Object> args) {
    }

    private record DrilldownPage(long total, List<Map<String, Object>> rows) {
    }
}
