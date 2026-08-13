package com.smartpatch.panel.controller;

import com.smartpatch.panel.mapper.BuildingMapper;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.mapper.FloorMapper;
import com.smartpatch.panel.mapper.InfoPointMapper;
import com.smartpatch.panel.mapper.PortMapper;
import com.smartpatch.panel.mapper.RackMapper;
import com.smartpatch.panel.mapper.RoomMapper;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final BuildingMapper buildingMapper;
    private final FloorMapper floorMapper;
    private final RoomMapper roomMapper;
    private final RackMapper rackMapper;
    private final DeviceMapper deviceMapper;
    private final PortMapper portMapper;
    private final InfoPointMapper infoPointMapper;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/summary")
    @Cacheable(value = "dashboard", key = "'summary'")
    public Map<String, Long> summary() {
        return Map.of(
            "buildings", buildingMapper.selectCount(null),
            "floors", floorMapper.selectCount(null),
            "rooms", roomMapper.selectCount(null),
            "racks", rackMapper.selectCount(null),
            "devices", deviceMapper.selectCount(null),
            "ports", portMapper.selectCount(null),
            "infoPoints", infoPointMapper.selectCount(null),
            "links", plannedLinkCount()
        );
    }

    private long plannedLinkCount() {
        Long count = jdbcTemplate.queryForObject("select count(*) from planned_port_links where status = 'ACTIVE'", Long.class);
        return count == null ? 0 : count;
    }
}
