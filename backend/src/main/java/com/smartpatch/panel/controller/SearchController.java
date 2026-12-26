package com.smartpatch.panel.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class SearchController {

    private final JdbcTemplate jdbcTemplate;

    public record Query(String keyword, String type, int page, int size) {}

    @PostMapping("/global")
    public Map<String,Object> resources(@RequestBody Query request) {
        String keyword = request.keyword() == null ? "" : request.keyword().strip();
        String type = request.type() == null ? "" : request.type();
        if (keyword.isEmpty() || keyword.length()>128 || request.page()<1 || request.size()<1 || request.size()>100
            || !List.of("", "ALL", "INFO_POINT", "ROOM", "RACK", "DEVICE", "SCAN_RESULT").contains(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请检查搜索词、类型与分页范围");
        }
        return ResourceSearch.find(jdbcTemplate,keyword,type,request.page(),request.size());
    }

    @GetMapping
    public Map<String, Object> search(@RequestParam(name = "q", required = false) String q, @RequestParam(name = "keyword", required = false) String keyword) {
        return global(q == null || q.isBlank() ? keyword : q);
    }

    @GetMapping("/global")
    public Map<String, Object> global(@RequestParam String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return Map.of("records", List.of());
        }
        String like = "%" + keyword + "%";
        List<Map<String, Object>> results = new ArrayList<>();
        results.addAll(jdbcTemplate.queryForList(
            """
                select 'INFO_POINT' as type, p.id, p.code as code, p.name as label, p.floor_id, p.x_percent, p.y_percent, p.service_type, coalesce(ipt.name, p.service_type) as service_type_name
                from info_points p
                left join info_point_types ipt on ipt.code = p.service_type
                left join info_point_profiles profile on profile.info_point_id = p.id
                where p.code ilike ? or p.name ilike ? or concat_ws(' ', profile.search_text, p.service_type, ipt.name) ilike ?
                limit 20
                """,
            like,
            like,
            like
        ));
        results.addAll(jdbcTemplate.queryForList(
            "select 'DEVICE' as type, id, device_id as code, device_id as label, null as floor_id, null as x_percent, null as y_percent from devices where device_id ilike ? or coalesce(ip_address, '') ilike ? or coalesce(model, '') ilike ? limit 20",
            like,
            like,
            like
        ));
        results.addAll(jdbcTemplate.queryForList(
            "select 'SCAN_RESULT' as type, id, ip_address as code, coalesce(hostname, mac_address) as label, null as floor_id, null as x_percent, null as y_percent from scan_results where coalesce(ip_address, '') ilike ? or coalesce(mac_address, '') ilike ? or coalesce(hostname, '') ilike ? limit 20",
            like,
            like,
            like
        ));
        return Map.of("records", results);
    }
}
