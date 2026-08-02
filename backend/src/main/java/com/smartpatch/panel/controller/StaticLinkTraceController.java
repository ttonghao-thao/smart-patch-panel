package com.smartpatch.panel.controller;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/static-links")
@RequiredArgsConstructor
public class StaticLinkTraceController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/{id}/trace")
    public Map<String, Object> traceById(@PathVariable Long id) {
        try {
            return Map.of(
                "link",
                jdbcTemplate.queryForMap("select * from static_links where id = ?", id),
                "nodes",
                jdbcTemplate.queryForList("select * from static_link_nodes where static_link_id = ? order by node_order", id),
                "segments",
                jdbcTemplate.queryForList("select * from static_link_segments where static_link_id = ? order by id", id)
            );
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Static link not found");
        }
    }

    @GetMapping("/{id}/trace/detail")
    public Map<String, Object> traceDetail(@PathVariable Long id) {
        Map<String, Object> trace = traceById(id);
        @SuppressWarnings("unchecked")
        Map<String, Object> link = (Map<String, Object>) trace.get("link");
        Object infoPointId = link.get("info_point_id");
        var dynamic = infoPointId == null ? java.util.List.of() : jdbcTemplate.queryForList(
            """
                select dl.*, lc.result_type, lc.message
                from dynamic_links dl
                left join link_comparisons lc on lc.dynamic_link_id = dl.id
                where dl.source_type = 'INFO_POINT' and dl.source_id = ?
                order by dl.updated_at desc
                limit 10
                """,
            infoPointId
        );
        var highlightedPorts = jdbcTemplate.queryForList(
            """
                select p.*, d.device_id, d.rack_id
                from static_link_nodes n
                join ports p on p.id = n.ref_id
                left join devices d on d.id = p.device_id
                where n.static_link_id = ? and n.ref_id is not null
                order by n.node_order
                """,
            id
        );
        var mapTargets = infoPointId == null ? java.util.List.of() : jdbcTemplate.queryForList(
            "select id, code, name, floor_id, x_percent, y_percent from info_points where id = ?",
            infoPointId
        );
        return Map.of(
            "trace", trace,
            "dynamicLinks", dynamic,
            "highlightedPorts", highlightedPorts,
            "mapTargets", mapTargets
        );
    }

    @GetMapping("/trace")
    public Map<String, Object> traceByInfoPoint(@RequestParam Long infoPointId) {
        try {
            Long id = jdbcTemplate.queryForObject(
                "select id from static_links where info_point_id = ? and status = 'ACTIVE' order by id desc limit 1",
                Long.class,
                infoPointId
            );
            return traceById(id);
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Static link not found");
        }
    }
}
