package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.FloorMapper;
import com.smartpatch.panel.mapper.RoomMapper;
import com.smartpatch.panel.model.entity.Room;
import com.smartpatch.panel.validation.ResourceNameRules;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class RoomController extends BaseCrudController<Room> {

    private static final DateTimeFormatter CODE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final RoomMapper roomMapper;
    private final FloorMapper floorMapper;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/options")
    public Map<String, Object> options() {
        var records = jdbcTemplate.queryForList("""
            select id, code, name, floor_id as "floorId", room_type as "roomType", wiring_room as "wiringRoom"
            from rooms order by id desc
            """);
        return Map.of("records", records, "total", records.size(), "current", 1, "size", records.size());
    }

    @Override
    protected BaseMapper<Room> getMapper() {
        return roomMapper;
    }

    @Override
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    @Transactional
    public Room create(@Valid @RequestBody Room entity) {
        prepareRoom(entity, null);
        return super.create(entity);
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    @Transactional
    public Room update(@PathVariable Long id, @Valid @RequestBody Room entity) {
        prepareRoom(entity, id);
        return super.update(id, entity);
    }

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        if (roomMapper.selectById(id) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        cleanRoomResources(id);
        int deleted = roomMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    private void prepareRoom(Room entity, Long id) {
        Room existing = null;
        if (id != null) {
            existing = roomMapper.selectById(id);
            if (existing == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
            }
            entity.setFloorId(existing.getFloorId());
        }
        validateFloor(entity.getFloorId());
        entity.setCode(validateCode(entity.getCode()));
        entity.setName(ResourceNameRules.validate(entity.getName(), "房间名称"));
        validateUniqueCode(entity.getFloorId(), entity.getCode(), id);
        String classification = entity.getClassificationCode();
        if (!StringUtils.hasText(classification) && existing != null
            && StringUtils.hasText(existing.getClassificationCode())
            && !java.util.Set.of("NORMAL", "WIRING").contains(existing.getClassificationCode())) {
            classification = existing.getClassificationCode();
        }
        if (StringUtils.hasText(classification)) {
            var types = jdbcTemplate.queryForList("select base_category, enabled from room_types where code = ? for share", classification);
            if (types.isEmpty() || (!Boolean.TRUE.equals(types.get(0).get("enabled"))
                && (existing == null || !classification.equals(existing.getClassificationCode())))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "房间分类不存在或已停用");
            }
            boolean wiring = "WIRING".equals(types.get(0).get("base_category"));
            entity.setClassificationCode(classification);
            entity.setWiringRoom(wiring);
            entity.setNormalRoom(!wiring);
        } else {
            normalizeRoomFlags(entity);
            entity.setClassificationCode(roomType(entity));
        }
        if (Boolean.TRUE.equals(entity.getNormalRoom()) == Boolean.TRUE.equals(entity.getWiringRoom())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "房间类型必须且只能选择普通房间或配线间其中一种");
        }
        if (id != null && existing != null && Boolean.TRUE.equals(existing.getWiringRoom()) && !Boolean.TRUE.equals(entity.getWiringRoom())) {
            Long rackCount = jdbcTemplate.queryForObject("select count(*) from racks where room_id = ?", Long.class, id);
            if (rackCount != null && rackCount > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该配线间已包含机柜，不能改为普通房间");
            }
        }
        entity.setRoomType(roomType(entity));
    }

    private String validateCode(String code) {
        if (!StringUtils.hasText(code)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "房间号不能为空");
        }
        if (!code.equals(code.trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "房间号首尾不能包含空格");
        }
        return code;
    }

    private void validateUniqueCode(Long floorId, String code, Long excludeId) {
        String sql = "select count(*) from rooms where floor_id = ? and lower(code) = lower(?)" + (excludeId == null ? "" : " and id <> ?");
        Long count = excludeId == null
            ? jdbcTemplate.queryForObject(sql, Long.class, floorId, code)
            : jdbcTemplate.queryForObject(sql, Long.class, floorId, code, excludeId);
        if (count != null && count > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "同一楼层下房间号不能重复");
        }
    }

    private void validateFloor(Long floorId) {
        if (floorId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择所属楼层");
        }
        if (floorMapper.selectById(floorId) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所属楼层不存在，请刷新后重新选择");
        }
    }

    private void normalizeRoomFlags(Room entity) {
        if (entity.getNormalRoom() == null && entity.getWiringRoom() == null) {
            String roomType = entity.getRoomType() == null ? "" : entity.getRoomType().toUpperCase();
            entity.setNormalRoom(!roomType.contains("WIRING") || roomType.contains("NORMAL"));
            entity.setWiringRoom(roomType.contains("WIRING"));
        } else {
            entity.setNormalRoom(Boolean.TRUE.equals(entity.getNormalRoom()));
            entity.setWiringRoom(Boolean.TRUE.equals(entity.getWiringRoom()));
        }
    }

    private String roomType(Room entity) {
        return Boolean.TRUE.equals(entity.getWiringRoom()) ? "WIRING" : "NORMAL";
    }

    private void cleanRoomResources(Long roomId) {
        com.smartpatch.panel.rack.RackDeletionGuard.check(jdbcTemplate, "Room", roomId);
        jdbcTemplate.update(
            """
                delete from ports
                where device_id in (
                    select d.id
                    from devices d
                    join racks r on r.id = d.rack_id
                    where r.room_id = ?
                )
                """,
            roomId
        );
        jdbcTemplate.update(
            """
                delete from devices
                where rack_id in (select id from racks where room_id = ?)
                """,
            roomId
        );
        jdbcTemplate.update("delete from racks where room_id = ?", roomId);
        jdbcTemplate.update("delete from info_points where room_id = ?", roomId);
        jdbcTemplate.update("delete from floor_plan_markers where target_type = 'ROOM' and target_id = ?", roomId);
    }
}
