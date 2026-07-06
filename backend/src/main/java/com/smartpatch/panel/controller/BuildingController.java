package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.BuildingMapper;
import com.smartpatch.panel.model.entity.Building;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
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
    @CacheEvict(value = "dashboard", allEntries = true)
    public Building update(@PathVariable Long id, @Valid @RequestBody Building entity) {
        entity.setName(normalizeName(entity.getName()));
        validateFloorCount(entity);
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

    private String normalizeName(String name) {
        if (!StringUtils.hasText(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼栋名称不能为空");
        }
        return name.trim();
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
