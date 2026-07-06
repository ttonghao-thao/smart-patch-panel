package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.FloorMapper;
import com.smartpatch.panel.mapper.RoomMapper;
import com.smartpatch.panel.model.entity.Room;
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
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
public class RoomController extends BaseCrudController<Room> {

    private static final DateTimeFormatter CODE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final RoomMapper roomMapper;
    private final FloorMapper floorMapper;
    private final JdbcTemplate jdbcTemplate;

    @Override
    protected BaseMapper<Room> getMapper() {
        return roomMapper;
    }

    @Override
    @PostMapping
    @CacheEvict(value = "dashboard", allEntries = true)
    public Room create(@Valid @RequestBody Room entity) {
        prepareRoom(entity, null);
        return super.create(entity);
    }

    @Override
    @PutMapping("/{id}")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Room update(@PathVariable Long id, @Valid @RequestBody Room entity) {
        prepareRoom(entity, id);
        return super.update(id, entity);
    }

    @Override
    @DeleteMapping("/{id}")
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
            entity.setCode(existing.getCode());
        }
        validateFloor(entity.getFloorId());
        normalizeRoomFlags(entity);
        if (!Boolean.TRUE.equals(entity.getNormalRoom()) && !Boolean.TRUE.equals(entity.getWiringRoom())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "房间至少需要选择普通房间或配线间");
        }
        entity.setRoomType(roomType(entity));
        if (!StringUtils.hasText(entity.getCode())) {
            entity.setCode("ROOM-" + CODE_FORMAT.format(LocalDateTime.now()));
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
        if (Boolean.TRUE.equals(entity.getNormalRoom()) && Boolean.TRUE.equals(entity.getWiringRoom())) {
            return "NORMAL,WIRING";
        }
        return Boolean.TRUE.equals(entity.getWiringRoom()) ? "WIRING" : "NORMAL";
    }

    private void cleanRoomResources(Long roomId) {
        jdbcTemplate.update(
            """
                delete from links
                where (source_type = 'INFO_POINT' and source_id in (
                    select id from info_points where room_id = ?
                ))
                   or (target_type = 'INFO_POINT' and target_id in (
                    select id from info_points where room_id = ?
                ))
                   or (source_type = 'PORT' and source_id in (
                    select p.id
                    from ports p
                    join devices d on d.id = p.device_id
                    join racks r on r.id = d.rack_id
                    where r.room_id = ?
                ))
                   or (target_type = 'PORT' and target_id in (
                    select p.id
                    from ports p
                    join devices d on d.id = p.device_id
                    join racks r on r.id = d.rack_id
                    where r.room_id = ?
                ))
                """,
            roomId,
            roomId,
            roomId,
            roomId
        );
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
