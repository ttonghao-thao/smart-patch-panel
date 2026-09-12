package com.smartpatch.panel.service;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class NmsTopologyService {

    private final JdbcTemplate jdbcTemplate;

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
}
