package com.smartpatch.panel.controller;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/mobile")
@RequiredArgsConstructor
public class MobileInfoPointController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/info-points/{code}")
    public Map<String, Object> detail(@PathVariable String code) {
        try {
            Map<String, Object> point = jdbcTemplate.queryForMap(
                """
                    select ip.*, f.name as floor_name, b.name as building_name, r.name as room_name, rt.name as room_type_name,
                           coalesce(pt.name, ip.service_type) as service_type_name, pt.icon_key as "iconKey", pt.color,
                           p.person_name, p.phone, p.department, p.ip_address, p.mac_address
                    from info_points ip
                    left join floors f on f.id = ip.floor_id
                    left join buildings b on b.id = f.building_id
                    left join rooms r on r.id = ip.room_id
                    left join room_types rt on rt.code = r.classification_code
                    left join info_point_types pt on pt.code = ip.service_type
                    left join info_point_profiles p on p.info_point_id = ip.id
                    where ip.code = ?
                    """,
                code
            );
            var staticLinks = jdbcTemplate.queryForList("select * from static_links where info_point_id = ? order by id desc", point.get("id"));
            var passiveLinks = jdbcTemplate.queryForList("""
                select loc.switch_code, loc.switch_port, loc.panel_code, loc.panel_port,
                       l.static_link_id, l.wiring_confirmed_at
                from rack_link_locations loc join planned_port_links l on l.id=loc.id
                where loc.info_point_id=? and is_passive_panel_type(loc.panel_type)
                """, point.get("id"));
            var routedLinks = jdbcTemplate.queryForList("""
                select loc.id, loc.switch_code, loc.switch_port, d.device_id as route_device_code, d.start_u as route_start_u
                from rack_link_locations loc join planned_port_links l on l.id=loc.id
                join devices d on d.id=l.route_device_id where loc.info_point_id=?
                """, point.get("id"));
            return Map.of("point", point, "staticLinks", staticLinks, "passiveLinks", passiveLinks, "routedLinks", routedLinks);
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Info point not found");
        }
    }
}
