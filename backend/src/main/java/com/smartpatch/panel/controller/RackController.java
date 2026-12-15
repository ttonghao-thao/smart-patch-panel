package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.RackMapper;
import com.smartpatch.panel.model.entity.Rack;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.smartpatch.panel.rack.RackVisualizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/racks")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class RackController extends BaseCrudController<Rack> {

    private final RackMapper rackMapper;
    private final RackVisualizationService rackVisualizationService;
    private final JdbcTemplate jdbcTemplate;

    @Override
    protected BaseMapper<Rack> getMapper() {
        return rackMapper;
    }

    @Override
    @GetMapping
    public IPage<Rack> page(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "10") long size
    ) {
        HttpServletRequest request = currentRequest();
        Long roomId = longParam(request, "roomId");
        String keyword = request == null ? null : request.getParameter("keyword");
        QueryWrapper<Rack> wrapper = new QueryWrapper<Rack>().orderByDesc("id");
        if (roomId != null) {
            wrapper.eq("room_id", roomId);
        }
        if (StringUtils.hasText(keyword)) {
            String like = keyword.trim();
            wrapper.and(query -> query
                .like("code", like)
                .or()
                .like("name", like)
                .or()
                .like("remark", like)
            );
        }
        return rackMapper.selectPage(new Page<>(current, size), wrapper);
    }

    @GetMapping("/overview")
    public Map<String, Object> overview(
        @RequestParam(required = false) Long buildingId,
        @RequestParam(required = false) Long floorId,
        @RequestParam(required = false) Long roomId,
        @RequestParam(required = false) String keyword
    ) {
        String search = StringUtils.hasText(keyword) ? "%" + keyword.trim() + "%" : null;
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            """
                select rack.id,
                       rack.room_id as "roomId",
                       rack.code,
                       rack.name,
                       rack.capacity_u as "capacityU",
                       rack.status,
                       rack.width_mm as "widthMm",
                       rack.depth_mm as "depthMm",
                       rack.height_mm as "heightMm",
                       rack.remark,
                       room.name as "roomName",
                       room.code as "roomCode",
                       floor.id as "floorId",
                       floor.name as "floorName",
                       building.id as "buildingId",
                       building.name as "buildingName",
                       (select count(*) from devices device where device.rack_id = rack.id) as "deviceCount",
                       (select coalesce(sum(device.u_height), 0) from devices device where device.rack_id = rack.id) as "occupiedU",
                       (select count(*) from planned_port_links link
                         where link.rack_id = rack.id and link.status = 'ACTIVE') as "plannedLinkCount",
                       (select count(*) from planned_port_links link
                         join planned_link_verifications verification on verification.planned_link_id = link.id
                         where link.rack_id = rack.id and link.status = 'ACTIVE' and verification.state = 'ERROR') as "errorLinkCount",
                       (select count(*) from planned_port_links link
                         join planned_link_verifications verification on verification.planned_link_id = link.id
                         where link.rack_id = rack.id and link.status = 'ACTIVE' and verification.state = 'UNKNOWN') as "unknownLinkCount",
                       (select count(*) from planned_port_links link
                         left join planned_link_verifications verification on verification.planned_link_id = link.id
                         where link.rack_id = rack.id and link.status = 'ACTIVE'
                           and link.port_b_id is not null and coalesce(verification.state, 'PENDING') = 'PENDING') as "pendingLinkCount"
                from racks rack
                join rooms room on room.id = rack.room_id and room.wiring_room = true
                join floors floor on floor.id = room.floor_id
                join buildings building on building.id = floor.building_id
                where (?::bigint is null or building.id = ?)
                  and (?::bigint is null or floor.id = ?)
                  and (?::bigint is null or room.id = ?)
                  and (?::varchar is null or rack.code ilike ? or rack.name ilike ?)
                order by building.name, floor.floor_no, room.code, rack.display_order, rack.id
                """,
            buildingId,
            buildingId,
            floorId,
            floorId,
            roomId,
            roomId,
            search,
            search,
            search
        );
        Map<String, Object> result = new HashMap<>();
        result.put("records", records);
        result.put("total", records.size());
        return result;
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private Long longParam(HttpServletRequest request, String name) {
        if (request == null || !StringUtils.hasText(request.getParameter(name))) {
            return null;
        }
        return Long.parseLong(request.getParameter(name));
    }

    @GetMapping("/{id}/visualization")
    public Map<String, Object> visualization(@PathVariable Long id) {
        findById(id);
        return rackVisualizationService.visualization(id);
    }

    @GetMapping("/{id}/delete-impact")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> deleteImpact(@PathVariable Long id) {
        if (rackMapper.selectById(id) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        Map<String, Object> impact = new HashMap<>(jdbcTemplate.queryForMap(
            """
                select
                  (select count(*) from devices device where device.rack_id = ?) as "deviceCount",
                  (select count(*) from ports port join devices device on device.id = port.device_id where device.rack_id = ?) as "portCount",
                  (select count(*) from planned_port_links link where link.rack_id = ? and link.status = 'ACTIVE') as "plannedLinkCount",
                  (select count(*) from planned_port_links link where link.rack_id = ? and link.status = 'ACTIVE' and link.source = 'STATIC') as "staticLinkCount",
                  (select count(distinct link.id)
                     from planned_port_links link
                     join ports panel_port on panel_port.id = link.port_b_id
                     join dtu_panels panel_binding on panel_binding.device_id = panel_port.device_id and panel_binding.active = true
                     join nms_patch_panel_ports nms_port
                       on nms_port.dtu_id = panel_binding.dtu_id
                      and nms_port.panel_id = panel_binding.panel_id
                      and nms_port.port_no = panel_port.port_id
                    where link.rack_id = ? and link.status = 'ACTIVE'
                      and (nullif(nms_port.expected_jumper_uid, '') is not null
                        or nullif(nms_port.pending_expected_jumper_uid, '') is not null
                        or nullif(nms_port.applied_expected_jumper_uid, '') is not null)) as "managedMappingCount"
                """,
            id,
            id,
            id,
            id,
            id
        ));
        impact.put("rackId", id);
        impact.put("deviceAction", "UNMOUNT");
        impact.put("deviceAssetsPreserved", true);
        return impact;
    }

    @Override
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Rack create(@Valid @RequestBody Rack rack) {
        validateWiringRoom(rack.getRoomId());
        validateCapacity(rack, null);
        return super.create(rack);
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Rack update(@PathVariable Long id, @Valid @RequestBody Rack rack) {
        validateWiringRoom(rack.getRoomId());
        validateCapacity(rack, id);
        return super.update(id, rack);
    }

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        if (rackMapper.selectById(id) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        cleanRackResources(id);
        int deleted = rackMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    private void cleanRackResources(Long rackId) {
        jdbcTemplate.update(
            """
                delete from static_links
                where id in (
                    select distinct node.static_link_id
                    from static_link_nodes node
                    where node.node_type in ('SWITCH_PORT', 'PATCH_PANEL_PORT', 'IDF_PATCH_PORT', 'SWITCH_PATCH_PORT')
                      and node.ref_id in (
                        select port.id
                        from ports port
                        join devices device on device.id = port.device_id
                        where device.rack_id = ?
                      )
                )
                """,
            rackId
        );
        jdbcTemplate.update("delete from planned_port_links where rack_id = ?", rackId);
        jdbcTemplate.update(
            """
                update devices
                set rack_id = null, start_u = null, updated_at = now()
                where rack_id = ?
                """,
            rackId
        );
        jdbcTemplate.update("update dtu_controllers set rack_id = null, u_position = null, updated_at = now() where rack_id = ?", rackId);
        jdbcTemplate.update("update nms_patch_panels set rack_id = null, u_position = null, updated_at = now() where rack_id = ?", rackId);
    }

    private void validateWiringRoom(Long roomId) {
        if (roomId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择配线间");
        }
        Long count = jdbcTemplate.queryForObject(
            "select count(*) from rooms where id = ? and wiring_room = true",
            Long.class,
            roomId
        );
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "机柜只能创建在配线间");
        }
    }

    private void validateCapacity(Rack rack, Long rackId) {
        Integer capacity = rack.getCapacityU();
        if (capacity == null || capacity < 1 || capacity > 60) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "机柜U位必须是1至60之间的整数");
        }
        if (rackId == null) {
            return;
        }
        Integer highestOccupiedU = jdbcTemplate.queryForObject(
            "select coalesce(max(start_u + u_height - 1), 0) from devices where rack_id = ?",
            Integer.class,
            rackId
        );
        if (highestOccupiedU != null && highestOccupiedU > capacity) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "机柜高度不能小于当前已安装设备占用的最高U位");
        }
    }
}
