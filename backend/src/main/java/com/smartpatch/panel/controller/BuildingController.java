package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.BuildingMapper;
import com.smartpatch.panel.model.entity.Building;
import com.smartpatch.panel.validation.ResourceNameRules;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/buildings")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class BuildingController extends BaseCrudController<Building> {

    private static final DateTimeFormatter CODE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final BuildingMapper buildingMapper;
    private final JdbcTemplate jdbcTemplate;

    @Override
    protected BaseMapper<Building> getMapper() {
        return buildingMapper;
    }

    @Override
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Building create(@Valid @RequestBody Building entity) {
        entity.setName(normalizeName(entity.getName()));
        validateFloorCount(entity);
        validateUniqueName(entity.getName(), null);
        if (!StringUtils.hasText(entity.getCode())) {
            entity.setCode("BLD-" + CODE_FORMAT.format(LocalDateTime.now()));
        }
        return super.create(entity);
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Building update(@PathVariable Long id, @Valid @RequestBody Building entity) {
        entity.setName(normalizeName(entity.getName()));
        validateFloorCount(entity);
        validateExistingFloorCount(id, entity.getFloorCount());
        validateUniqueName(entity.getName(), id);
        if (!StringUtils.hasText(entity.getCode())) {
            Building existing = buildingMapper.selectById(id);
            if (existing == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
            }
            entity.setCode(existing.getCode());
        }
        return super.update(id, entity);
    }

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        if (buildingMapper.selectById(id) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        cleanBuildingResources(id);
        int deleted = buildingMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    private void validateFloorCount(Building entity) {
        if (entity.getFloorCount() == null || entity.getFloorCount() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼层数量必须填写且大于 0");
        }
    }

    @org.springframework.web.bind.annotation.GetMapping("/workbench-tree")
    public Map<String, Object> workbenchTree(
        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "") String buildingName,
        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "") String floorName,
        @org.springframework.web.bind.annotation.RequestParam(defaultValue = "") String roomType
    ) {
        String buildingFilter = buildingName.trim();
        String floorFilter = floorName.trim();
        String normalizedRoomType = roomType.trim().toUpperCase();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select b.id as "buildingId", b.code as "buildingCode", b.name as "buildingName",
                       b.floor_count as "floorCount", b.address as "buildingAddress", b.remark as "buildingRemark",
                       f.id as "floorId", f.name as "floorName", f.floor_no as "floorNo", f.remark as "floorRemark",
                       r.id as "roomId", r.code as "roomCode", r.name as "roomName", r.room_type as "roomType",
                       r.normal_room as "normalRoom", r.wiring_room as "wiringRoom", r.remark as "roomRemark"
                from buildings b
                left join floors f on f.building_id = b.id
                left join rooms r on r.floor_id = f.id
                where (? = '' or lower(b.name) like lower(?))
                  and (? = '' or lower(f.name) like lower(?))
                  and (? = ''
                       or (? = 'NORMAL' and r.normal_room = true)
                       or (? = 'WIRING' and r.wiring_room = true))
                order by b.name, f.floor_no, r.code, r.id
                """,
            buildingFilter,
            "%" + buildingFilter + "%",
            floorFilter,
            "%" + floorFilter + "%",
            normalizedRoomType,
            normalizedRoomType,
            normalizedRoomType
        );
        Map<Long, Map<String, Object>> buildingNodes = new LinkedHashMap<>();
        Map<Long, Map<String, Object>> floorNodes = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Long buildingId = ((Number) row.get("buildingId")).longValue();
            Map<String, Object> building = buildingNodes.computeIfAbsent(buildingId, ignored -> {
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("id", buildingId);
                node.put("code", row.get("buildingCode"));
                node.put("name", row.get("buildingName"));
                node.put("floorCount", row.get("floorCount"));
                node.put("address", row.get("buildingAddress"));
                node.put("remark", row.get("buildingRemark"));
                node.put("floors", new java.util.ArrayList<Map<String, Object>>());
                return node;
            });
            if (row.get("floorId") == null) {
                continue;
            }
            Long floorId = ((Number) row.get("floorId")).longValue();
            Map<String, Object> floor = floorNodes.computeIfAbsent(floorId, ignored -> {
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("id", floorId);
                node.put("buildingId", buildingId);
                node.put("name", row.get("floorName"));
                node.put("floorNo", row.get("floorNo"));
                node.put("remark", row.get("floorRemark"));
                node.put("rooms", new java.util.ArrayList<Map<String, Object>>());
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> buildingFloors = (List<Map<String, Object>>) building.get("floors");
                buildingFloors.add(node);
                return node;
            });
            if (row.get("roomId") != null) {
                Map<String, Object> room = new LinkedHashMap<>();
                room.put("id", row.get("roomId"));
                room.put("floorId", floorId);
                room.put("code", row.get("roomCode"));
                room.put("name", row.get("roomName"));
                room.put("roomType", row.get("roomType"));
                room.put("normalRoom", row.get("normalRoom"));
                room.put("wiringRoom", row.get("wiringRoom"));
                room.put("remark", row.get("roomRemark"));
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> floorRooms = (List<Map<String, Object>>) floor.get("rooms");
                floorRooms.add(room);
            }
        }
        return Map.of("records", new java.util.ArrayList<>(buildingNodes.values()), "total", buildingNodes.size());
    }

    private String normalizeName(String name) {
        return ResourceNameRules.validate(name, "楼栋名称");
    }

    private void validateExistingFloorCount(Long buildingId, Integer floorCount) {
        Long existing = jdbcTemplate.queryForObject("select count(*) from floors where building_id = ?", Long.class, buildingId);
        if (existing != null && existing > floorCount) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼层数量不能小于已创建楼层数 " + existing);
        }
    }

    private void validateUniqueName(String name, Long excludeId) {
        LambdaQueryWrapper<Building> wrapper = new LambdaQueryWrapper<Building>().eq(Building::getName, name);
        if (excludeId != null) {
            wrapper.ne(Building::getId, excludeId);
        }
        if (buildingMapper.selectCount(wrapper) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼栋名称已存在");
        }
    }

    private void cleanBuildingResources(Long buildingId) {
        jdbcTemplate.update(
            """
                delete from links
                where (source_type = 'INFO_POINT' and source_id in (
                    select ip.id
                    from info_points ip
                    join floors f on f.id = ip.floor_id
                    where f.building_id = ?
                ))
                   or (target_type = 'INFO_POINT' and target_id in (
                    select ip.id
                    from info_points ip
                    join floors f on f.id = ip.floor_id
                    where f.building_id = ?
                ))
                   or (source_type = 'PORT' and source_id in (
                    select p.id
                    from ports p
                    join devices d on d.id = p.device_id
                    join racks r on r.id = d.rack_id
                    join rooms rm on rm.id = r.room_id
                    join floors f on f.id = rm.floor_id
                    where f.building_id = ?
                ))
                   or (target_type = 'PORT' and target_id in (
                    select p.id
                    from ports p
                    join devices d on d.id = p.device_id
                    join racks r on r.id = d.rack_id
                    join rooms rm on rm.id = r.room_id
                    join floors f on f.id = rm.floor_id
                    where f.building_id = ?
                ))
                """,
            buildingId,
            buildingId,
            buildingId,
            buildingId
        );
        jdbcTemplate.update(
            """
                delete from ports
                where device_id in (
                    select d.id
                    from devices d
                    join racks r on r.id = d.rack_id
                    join rooms rm on rm.id = r.room_id
                    join floors f on f.id = rm.floor_id
                    where f.building_id = ?
                )
                """,
            buildingId
        );
        jdbcTemplate.update(
            """
                delete from devices
                where rack_id in (
                    select r.id
                    from racks r
                    join rooms rm on rm.id = r.room_id
                    join floors f on f.id = rm.floor_id
                    where f.building_id = ?
                )
                """,
            buildingId
        );
        jdbcTemplate.update(
            """
                delete from racks
                where room_id in (
                    select rm.id
                    from rooms rm
                    join floors f on f.id = rm.floor_id
                    where f.building_id = ?
                )
                """,
            buildingId
        );
        jdbcTemplate.update(
            """
                delete from info_points
                where floor_id in (select id from floors where building_id = ?)
                   or room_id in (
                    select rm.id
                    from rooms rm
                    join floors f on f.id = rm.floor_id
                    where f.building_id = ?
                )
                """,
            buildingId,
            buildingId
        );
        jdbcTemplate.update("delete from floor_plan_markers where floor_id in (select id from floors where building_id = ?)", buildingId);
        jdbcTemplate.update("delete from map_assets where floor_id in (select id from floors where building_id = ?)", buildingId);
        jdbcTemplate.update("delete from rooms where floor_id in (select id from floors where building_id = ?)", buildingId);
        jdbcTemplate.update("delete from floors where building_id = ?", buildingId);
    }
}
