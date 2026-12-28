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
import com.smartpatch.panel.rack.RackConflictException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/racks")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class RackController extends BaseCrudController<Rack> {

    private final RackMapper rackMapper;
    private final RackVisualizationService rackVisualizationService;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/snapshots")
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Map<String,Object>> snapshots(@RequestParam List<Long> rackIds) {
        if (rackIds.isEmpty() || rackIds.size()>8 || rackIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择 1–8 个机柜");
        }
        var ids=rackIds.stream().distinct().toList();
        var valid=jdbcTemplate.queryForObject("""
            select count(*) from rack_location where rack_id=any(?) and status='ACTIVE'
            and building_id=(select building_id from rack_location where rack_id=?)
            """,Integer.class,ids.toArray(Long[]::new),ids.get(0));
        if (valid==null || valid!=ids.size()) throw new RackConflictException("仅可选择同楼栋有效机柜");
        var emittedLinks = new java.util.HashSet<Object>();
        return ids.stream().map(id -> rackVisualizationService.visualization(id, emittedLinks)).toList();
    }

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
                       coalesce(stats.total,0) as "plannedLinkCount",
                       coalesce(stats.errors,0) as "errorLinkCount",
                       coalesce(stats.unknown_count,0) as "unknownLinkCount",
                       coalesce(stats.pending,0) as "pendingLinkCount"
                from racks rack
                left join (
                    select endpoint.rack_id, count(*) total,
                           count(*) filter (where v.state='ERROR') errors,
                           count(*) filter (where v.state='UNKNOWN') unknown_count,
                           count(*) filter (where l.port_b_id is not null and not is_passive_panel(l.port_b_id) and coalesce(v.state,'PENDING')='PENDING') pending
                    from planned_port_links l
                    left join ports p on p.id=l.port_b_id
                    left join devices d on d.id=p.device_id
                    left join planned_link_verifications v on v.planned_link_id=l.id
                    cross join lateral (values (l.rack_id),(nullif(d.rack_id,l.rack_id))) endpoint(rack_id)
                    where l.status='ACTIVE' and endpoint.rack_id is not null group by endpoint.rack_id
                ) stats on stats.rack_id=rack.id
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
                  (select count(*) from planned_port_links link where ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE') as "plannedLinkCount",
                  (select count(*) from planned_port_links link where ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE' and link.source = 'STATIC') as "staticLinkCount",
                  (select count(distinct link.id)
                     from planned_port_links link
                     join ports panel_port on panel_port.id = link.port_b_id
                     join dtu_panels panel_binding on panel_binding.device_id = panel_port.device_id and panel_binding.active = true
                     join nms_patch_panel_ports nms_port
                       on nms_port.dtu_id = panel_binding.dtu_id
                      and nms_port.panel_id = panel_binding.panel_id
                      and nms_port.port_no = panel_port.port_id
                    where ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE'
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
    @Transactional
    public Rack update(@PathVariable Long id, @Valid @RequestBody Rack rack) {
        validateWiringRoom(rack.getRoomId());
        validateCapacity(rack, id);
        var affected = jdbcTemplate.queryForList("""
            select r.id from racks r join rack_location old on old.rack_id=r.id
            join rooms m on m.id=? join floors f on f.id=m.floor_id
            where r.id=? and (old.building_id is distinct from f.building_id
                or (r.status='ACTIVE' and coalesce(?,'ACTIVE')<>'ACTIVE'))
            for update of r
            """, Long.class, rack.getRoomId(), id, rack.getStatus());
        if (!affected.isEmpty()) {
            var links = jdbcTemplate.queryForList("""
                select id from planned_port_links where status='ACTIVE' and ? in (rack_id,port_rack(port_b_id))
                """, Long.class, id);
            if (!links.isEmpty()) throw new RackConflictException("请先处理受影响规划链路 ID " + links);
            com.smartpatch.panel.rack.RackDeletionGuard.check(jdbcTemplate, "Rack", id);
        }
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
        com.smartpatch.panel.rack.RackDeletionGuard.check(jdbcTemplate, "Rack", rackId);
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
