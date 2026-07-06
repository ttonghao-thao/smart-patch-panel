package com.smartpatch.panel.controller;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
public class ThreeRoomController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/{id}/three-scene")
    public Map<String, Object> scene(@PathVariable Long id) {
        Map<String, Object> room = jdbcTemplate.queryForMap("select * from rooms where id = ?", id);
        var layouts = jdbcTemplate.queryForList("select * from room_layouts where room_id = ? order by id desc limit 1", id);
        Map<String, Object> layout = layouts.isEmpty()
            ? Map.of("room_id", id, "layout_name", room.get("name"), "width", 12, "depth", 8, "height", 3)
            : layouts.get(0);
        Object layoutId = layout.get("id");
        var racks = layoutId == null
            ? jdbcTemplate.queryForList(
                """
                    select r.id, r.code, r.name, r.status, 0 as x, 0 as y, 0 as z, 0 as rotation_y, 0.8 as width, 1.1 as depth, 2.1 as height,
                           0 as alert_count, count(d.id) as device_count
                    from racks r
                    left join devices d on d.rack_id = r.id
                    where r.room_id = ?
                    group by r.id
                    order by r.id
                    """,
                id
            )
            : jdbcTemplate.queryForList(
                """
                    select r.id, r.code, r.name, r.status,
                           rl.x, rl.y, rl.z, rl.rotation_y, rl.width, rl.depth, rl.height,
                           coalesce(rl.visual_status, r.status) as visual_status,
                           (select count(*) from alerts a where a.source_type = 'RACK' and a.source_id = r.id and a.status not in ('ignored', 'resolved')) as alert_count,
                           (select count(*) from devices d where d.rack_id = r.id) as device_count
                    from rack_layouts rl
                    join racks r on r.id = rl.rack_id
                    where rl.room_layout_id = ?
                    order by rl.id
                    """,
                layoutId
            );
        return Map.of("room", room, "layout", layout, "racks", racks);
    }
}
