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
        return jdbcTemplate.queryForList("""
            select n.id,n.customer_id,b.dtu_id,b.management_port as bus_no,n.patch_panel_id,b.panel_id,n.panel_uid,
                   b.address as modbus_address,b.confirmed_position as chain_position,n.cabinet_id,n.u_position,
                   b.communication='ONLINE' as online,b.last_success_at as last_poll_time,b.communication as status,
                   n.remark,n.created_at,n.updated_at,d.code as dtu_code,d.name as dtu_name,
                   r.code as rack_code,r.name as rack_name,p.panel_code,p.panel_name
            from panel_runtime b join dtu_controllers d on d.id=b.dtu_id and not d.archived
            left join lateral (select * from nms_dtu_rs485_nodes node
                where node.dtu_id=b.dtu_id and node.panel_id=b.panel_id
                order by (node.bus_no=b.management_port) desc,node.updated_at desc limit 1) n on true
            left join racks r on r.id=n.cabinet_id
            left join nms_patch_panels p on p.id=n.patch_panel_id
            where b.active and (?::bigint is null or b.dtu_id=?)
            order by d.code,b.management_port,b.confirmed_position
            """,dtuId,dtuId);
    }
}
