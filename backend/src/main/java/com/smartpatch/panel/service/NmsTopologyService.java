package com.smartpatch.panel.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class NmsTopologyService {

    private final JdbcTemplate jdbcTemplate;

    public Map<String, Object> relationStatus(int current, int size, String keyword, String status) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        List<Object> params = new ArrayList<>();
        String where = buildRelationWhere(keyword, status, params);
        Long total = jdbcTemplate.queryForObject(
            "select count(*) from nms_relation_status_view" + where,
            Long.class,
            params.toArray()
        );
        params.add(safeSize);
        params.add(offset);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            """
            select *
            from nms_relation_status_view
            """ + where + " order by updated_at desc, id desc limit ? offset ?",
            params.toArray()
        );
        return Map.of("records", records, "total", total == null ? 0 : total, "current", safeCurrent, "size", safeSize);
    }

    public List<Map<String, Object>> rs485Topology(Long dtuId) {
        if (dtuId == null) {
            return jdbcTemplate.queryForList(
                """
                select n.*, d.code as dtu_code, d.name as dtu_name, r.code as rack_code, r.name as rack_name, p.panel_code, p.panel_name
                from nms_dtu_rs485_nodes n
                join dtu_controllers d on d.id = n.dtu_id
                left join racks r on r.id = n.cabinet_id
                left join nms_patch_panels p on p.id = n.patch_panel_id
                order by d.code, n.bus_no, n.chain_position
                """
            );
        }
        return jdbcTemplate.queryForList(
            """
            select n.*, d.code as dtu_code, d.name as dtu_name, r.code as rack_code, r.name as rack_name, p.panel_code, p.panel_name
            from nms_dtu_rs485_nodes n
            join dtu_controllers d on d.id = n.dtu_id
            left join racks r on r.id = n.cabinet_id
            left join nms_patch_panels p on p.id = n.patch_panel_id
            where n.dtu_id = ?
            order by n.bus_no, n.chain_position
            """,
            dtuId
        );
    }

    public Map<String, Object> overview() {
        Long customers = count("nms_customers");
        Long dtus = count("dtu_controllers");
        Long panels = count("nms_patch_panels");
        Long panelPorts = count("nms_patch_panel_ports");
        Long switches = count("nms_switches");
        Long switchPorts = count("nms_switch_ports");
        Long relations = count("nms_port_relations");
        Long abnormalRelations = jdbcTemplate.queryForObject(
            """
            select count(*)
            from nms_relation_status_view
            where computed_status not in ('NORMAL', 'PLANNED')
            """,
            Long.class
        );
        List<Map<String, Object>> relationStatuses = jdbcTemplate.queryForList(
            """
            select computed_status as status, count(*) as count
            from nms_relation_status_view
            group by computed_status
            order by count desc
            """
        );
        return Map.of(
            "customers", customers,
            "dtus", dtus,
            "patchPanels", panels,
            "patchPanelPorts", panelPorts,
            "switches", switches,
            "switchPorts", switchPorts,
            "relations", relations,
            "abnormalRelations", abnormalRelations == null ? 0 : abnormalRelations,
            "relationStatuses", relationStatuses
        );
    }

    private String buildRelationWhere(String keyword, String status, List<Object> params) {
        List<String> clauses = new ArrayList<>();
        if (StringUtils.hasText(status)) {
            clauses.add("computed_status = ?");
            params.add(status.trim());
        }
        if (StringUtils.hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            clauses.add("""
                (relation_code ilike ? or info_point_code ilike ? or info_point_name ilike ?
                 or panel_code ilike ? or panel_name ilike ? or switch_code ilike ?
                 or switch_name ilike ? or if_name ilike ? or actual_jumper_uid ilike ?
                 or expected_jumper_uid ilike ?)
                """);
            for (int i = 0; i < 10; i++) {
                params.add(like);
            }
        }
        return clauses.isEmpty() ? "" : " where " + String.join(" and ", clauses);
    }

    private Long count(String tableName) {
        Long value = jdbcTemplate.queryForObject("select count(*) from " + tableName, Long.class);
        return value == null ? 0 : value;
    }
}
