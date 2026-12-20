package com.smartpatch.panel.rack;

import org.springframework.jdbc.core.JdbcTemplate;

public final class RackDeletionGuard {
    private RackDeletionGuard() {}

    public static void check(JdbcTemplate jdbc, String level, Long id) {
        String field = switch (level) {
            case "Rack" -> "r.id";
            case "Room" -> "r.room_id";
            case "Floor" -> "room.floor_id";
            case "Building" -> "f.building_id";
            default -> throw new IllegalArgumentException(level);
        };
        var racks = jdbc.queryForList("""
            select r.id from racks r left join rooms room on room.id=r.room_id left join floors f on f.id=room.floor_id
            where %s=? order by r.id for update of r
            """.formatted(field),Long.class,id);
        for (Long rack : racks) {
            jdbc.queryForList("select id from devices where rack_id=? order by id for update",rack);
            var links = jdbc.queryForList("""
                select id from planned_port_links where status='ACTIVE' and port_rack(port_b_id)<>rack_id
                and ? in (rack_id,port_rack(port_b_id))
                """,Long.class,rack);
            if (!links.isEmpty()) throw new RackConflictException("请先解除跨柜规划链路 ID " + links);
            var configured = jdbc.queryForList("""
                select m.dtu_id from dtu_rack_relations m join dtu_controllers c on c.id=m.dtu_id
                join devices d on d.id=c.device_id where ? in (m.rack_id,d.rack_id)
                """,Long.class,rack);
            if (!configured.isEmpty()) throw new RackConflictException("请先处理人工关联及默认域 DTU ID " + configured);
        }
    }
}
