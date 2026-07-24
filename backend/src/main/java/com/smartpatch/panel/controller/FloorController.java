package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.BuildingMapper;
import com.smartpatch.panel.mapper.FloorMapper;
import com.smartpatch.panel.model.entity.Floor;
import com.smartpatch.panel.model.entity.Building;
import com.smartpatch.panel.validation.ResourceNameRules;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
@RequestMapping("/api/floors")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class FloorController extends BaseCrudController<Floor> {

    private static final Set<String> MARKER_TYPES = Set.of("INFO_POINT", "NORMAL_ROOM", "WIRING_ROOM");

    private final FloorMapper floorMapper;
    private final BuildingMapper buildingMapper;
    private final JdbcTemplate jdbcTemplate;

    @Override
    protected BaseMapper<Floor> getMapper() {
        return floorMapper;
    }

    @GetMapping("/options")
    public Map<String, Object> options() {
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            """
                select f.id,
                       f.name,
                       f.floor_no as "floorNo",
                       f.building_id as "buildingId",
                       b.code as "buildingCode",
                       b.name as "buildingName"
                from floors f
                left join buildings b on b.id = f.building_id
                order by b.code, f.floor_no, f.id
                """
        );
        return Map.of("records", records, "total", records.size(), "current", 1, "size", records.size());
    }

    @Override
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Floor create(@Valid @RequestBody Floor entity) {
        entity.setName(normalizeName(entity.getName()));
        validateBuilding(entity.getBuildingId());
        validateFloorCapacity(entity.getBuildingId());
        validateFloorNo(entity.getFloorNo());
        validateUniqueFloorNo(entity.getBuildingId(), entity.getFloorNo(), null);
        return super.create(entity);
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Floor update(@PathVariable Long id, @Valid @RequestBody Floor entity) {
        Floor existing = floorMapper.selectById(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        entity.setName(normalizeName(entity.getName()));
        entity.setBuildingId(existing.getBuildingId());
        entity.setFloorNo(existing.getFloorNo());
        return super.update(id, entity);
    }

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        validateFloor(id);
        cleanFloorResources(id);
        int deleted = floorMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    @GetMapping("/{floorId}/markers")
    public List<Map<String, Object>> markers(@PathVariable Long floorId) {
        validateFloor(floorId);
        return jdbcTemplate.queryForList(
            """
                select m.id,
                       m.floor_id as "floorId",
                       m.marker_type as "markerType",
                       m.label,
                       m.x_percent as "xPercent",
                       m.y_percent as "yPercent",
                       m.target_type as "targetType",
                       m.target_id as "targetId",
                       r.code as "targetCode",
                       r.name as "targetName",
                       r.normal_room as "targetNormalRoom",
                       r.wiring_room as "targetWiringRoom",
                       m.created_at as "createdAt",
                       m.updated_at as "updatedAt"
                from floor_plan_markers m
                left join rooms r on m.target_type = 'ROOM' and r.id = m.target_id
                where m.floor_id = ?
                order by m.id
                """,
            floorId
        );
    }

    @PostMapping("/{floorId}/markers")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> createMarker(@PathVariable Long floorId, @RequestBody Map<String, Object> payload) {
        validateFloor(floorId);
        validateFloorPlanUploaded(floorId);
        String markerType = String.valueOf(payload.getOrDefault("markerType", "")).trim().toUpperCase();
        if (!MARKER_TYPES.contains(markerType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "标记类型必须是信息点、普通房间或配线间");
        }
        double xPercent = percent(payload.get("xPercent"), "X 坐标");
        double yPercent = percent(payload.get("yPercent"), "Y 坐标");
        Long roomId = requiredRoomId(payload);
        Map<String, Object> room = validateMarkerRoom(floorId, roomId, markerType);
        validateUniqueRoomMarker(floorId, roomId, markerType);
        String label = String.valueOf(payload.getOrDefault("label", roomMarkerLabel(markerType, room))).trim();
        Map<String, Object> marker = new LinkedHashMap<>(jdbcTemplate.queryForMap(
            """
                insert into floor_plan_markers(floor_id, marker_type, label, x_percent, y_percent, target_type, target_id)
                values (?, ?, ?, ?, ?, ?, ?)
                returning id,
                          floor_id as "floorId",
                          marker_type as "markerType",
                          label,
                          x_percent as "xPercent",
                          y_percent as "yPercent",
                          target_type as "targetType",
                          target_id as "targetId"
                """,
            floorId,
            markerType,
            label,
            xPercent,
            yPercent,
            "ROOM",
            roomId
        ));
        marker.put("targetCode", stringOrBlank(room.get("code")));
        marker.put("targetName", stringOrBlank(room.get("name")));
        marker.put("targetNormalRoom", booleanValue(room.get("normalRoom")));
        marker.put("targetWiringRoom", booleanValue(room.get("wiringRoom")));
        return marker;
    }

    @PutMapping("/{floorId}/markers/{markerId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> updateMarkerPosition(
        @PathVariable Long floorId,
        @PathVariable Long markerId,
        @RequestBody Map<String, Object> payload
    ) {
        validateFloor(floorId);
        double xPercent = percent(payload.get("xPercent"), "X 坐标");
        double yPercent = percent(payload.get("yPercent"), "Y 坐标");
        int updated = jdbcTemplate.update(
            "update floor_plan_markers set x_percent = ?, y_percent = ?, updated_at = now() where id = ? and floor_id = ?",
            xPercent,
            yPercent,
            markerId,
            floorId
        );
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "户型图标记不存在");
        }
        return Map.of("id", markerId, "floorId", floorId, "xPercent", xPercent, "yPercent", yPercent);
    }

    @DeleteMapping("/{floorId}/markers/{markerId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> deleteMarker(@PathVariable Long floorId, @PathVariable Long markerId) {
        validateFloor(floorId);
        int deleted = jdbcTemplate.update("delete from floor_plan_markers where id = ? and floor_id = ?", markerId, floorId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "户型图标记不存在");
        }
        return Map.of("deleted", true, "id", markerId);
    }

    @GetMapping("/{floorId}/rooms/{roomId}/info-point-detail")
    public Map<String, Object> infoPointDetail(@PathVariable Long floorId, @PathVariable Long roomId) {
        validateFloor(floorId);
        validateMarkerRoom(floorId, roomId, "INFO_POINT");
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            """
                select ip.id,
                       ip.code,
                       ip.name,
                       profile.department,
                       profile.person_name as "personName",
                       profile.mac_address as "macAddress",
                       profile.ip_address as "ipAddress",
                       profile.phone
                from info_points ip
                left join info_point_profiles profile on profile.info_point_id = ip.id
                where ip.floor_id = ?
                  and ip.room_id = ?
                order by ip.id
                limit 1
                """,
            floorId,
            roomId
        );
        if (records.isEmpty()) {
            return new LinkedHashMap<>(Map.of("floorId", floorId, "roomId", roomId));
        }
        return records.get(0);
    }

    private void validateBuilding(Long buildingId) {
        if (buildingId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择所属楼栋");
        }
        if (buildingMapper.selectById(buildingId) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所属楼栋不存在，请刷新后重新选择");
        }
    }

    private void validateFloorCapacity(Long buildingId) {
        Building building = buildingMapper.selectById(buildingId);
        Long existing = floorMapper.selectCount(new LambdaQueryWrapper<Floor>().eq(Floor::getBuildingId, buildingId));
        if (building != null && building.getFloorCount() != null && existing >= building.getFloorCount()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该楼栋最多只能创建 " + building.getFloorCount() + " 个楼层");
        }
    }

    private void validateFloor(Long floorId) {
        if (floorId == null || floorMapper.selectById(floorId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "楼层不存在");
        }
    }

    private void validateFloorPlanUploaded(Long floorId) {
        Long count = jdbcTemplate.queryForObject("select count(*) from map_assets where floor_id = ?", Long.class, floorId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先上传楼层户型图，上传失败或未选择底图时不能标记");
        }
    }

    private void validateFloorNo(Integer floorNo) {
        if (floorNo == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼层号不能为空");
        }
        if (floorNo == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼层号不能为 0");
        }
    }

    private String normalizeName(String name) {
        return ResourceNameRules.validate(name, "楼层名称");
    }

    private void validateUniqueFloorNo(Long buildingId, Integer floorNo, Long excludeId) {
        if (buildingId == null || floorNo == null) {
            return;
        }
        LambdaQueryWrapper<Floor> wrapper = new LambdaQueryWrapper<Floor>()
            .eq(Floor::getBuildingId, buildingId)
            .eq(Floor::getFloorNo, floorNo);
        if (excludeId != null) {
            wrapper.ne(Floor::getId, excludeId);
        }
        if (floorMapper.selectCount(wrapper) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "同一楼栋下该楼层号已存在");
        }
    }

    private double percent(Object value, String label) {
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "不能为空");
        }
        double number = value instanceof Number numeric ? numeric.doubleValue() : Double.parseDouble(String.valueOf(value));
        if (number < 0 || number > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "必须在 0 到 100 之间");
        }
        return number;
    }

    private Long longOrNull(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private Long requiredRoomId(Map<String, Object> payload) {
        String targetType = payload.get("targetType") == null ? "ROOM" : String.valueOf(payload.get("targetType")).trim().toUpperCase();
        Object rawTargetId = payload.getOrDefault("targetId", payload.get("roomId"));
        Long roomId = longOrNull(rawTargetId);
        if (!"ROOM".equals(targetType) || roomId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "新增户型图标记前必须选择房间号/房间名称");
        }
        return roomId;
    }

    private Map<String, Object> validateMarkerRoom(Long floorId, Long roomId, String markerType) {
        List<Map<String, Object>> rooms = jdbcTemplate.queryForList(
            """
                select id,
                       code,
                       name,
                       normal_room as "normalRoom",
                       wiring_room as "wiringRoom"
                from rooms
                where id = ? and floor_id = ?
                """,
            roomId,
            floorId
        );
        if (rooms.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "选择的房间不属于当前楼层，请刷新后重新选择");
        }
        Map<String, Object> room = rooms.get(0);
        boolean normalRoom = booleanValue(room.get("normalRoom"));
        boolean wiringRoom = booleanValue(room.get("wiringRoom"));
        if ("NORMAL_ROOM".equals(markerType) && !normalRoom) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "普通房间标记只能绑定普通房间");
        }
        if ("WIRING_ROOM".equals(markerType) && !wiringRoom) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "配线间标记只能绑定配线间房间");
        }
        return room;
    }

    private void validateUniqueRoomMarker(Long floorId, Long roomId, String markerType) {
        if ("INFO_POINT".equals(markerType)) {
            return;
        }
        Long count = jdbcTemplate.queryForObject(
            """
                select count(*)
                from floor_plan_markers
                where floor_id = ?
                  and marker_type in ('NORMAL_ROOM', 'WIRING_ROOM')
                  and target_type = 'ROOM'
                  and target_id = ?
                """,
            Long.class,
            floorId,
            roomId
        );
        if (count != null && count > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "同一房间只能标记一次房间类型");
        }
    }

    private String roomMarkerLabel(String markerType, Map<String, Object> room) {
        String roomLabel = roomLabel(room);
        return StringUtils.hasText(roomLabel) ? defaultMarkerLabel(markerType) + " · " + roomLabel : defaultMarkerLabel(markerType);
    }

    private String roomLabel(Map<String, Object> room) {
        String code = stringOrBlank(room.get("code"));
        String name = stringOrBlank(room.get("name"));
        if (StringUtils.hasText(code) && StringUtils.hasText(name)) {
            return code + " / " + name;
        }
        return StringUtils.hasText(code) ? code : name;
    }

    private String stringOrBlank(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        return value != null && ("true".equalsIgnoreCase(String.valueOf(value)) || "1".equals(String.valueOf(value)));
    }

    private String defaultMarkerLabel(String markerType) {
        return switch (markerType) {
            case "INFO_POINT" -> "信息点";
            case "NORMAL_ROOM" -> "普通房间";
            case "WIRING_ROOM" -> "配线间";
            default -> "标记";
        };
    }

    private void cleanFloorResources(Long floorId) {
        jdbcTemplate.update(
            """
                delete from links
                where (source_type = 'INFO_POINT' and source_id in (
                    select id from info_points where floor_id = ?
                ))
                   or (target_type = 'INFO_POINT' and target_id in (
                    select id from info_points where floor_id = ?
                ))
                   or (source_type = 'PORT' and source_id in (
                    select p.id
                    from ports p
                    join devices d on d.id = p.device_id
                    join racks r on r.id = d.rack_id
                    join rooms rm on rm.id = r.room_id
                    where rm.floor_id = ?
                ))
                   or (target_type = 'PORT' and target_id in (
                    select p.id
                    from ports p
                    join devices d on d.id = p.device_id
                    join racks r on r.id = d.rack_id
                    join rooms rm on rm.id = r.room_id
                    where rm.floor_id = ?
                ))
                """,
            floorId,
            floorId,
            floorId,
            floorId
        );
        jdbcTemplate.update(
            """
                delete from ports
                where device_id in (
                    select d.id
                    from devices d
                    join racks r on r.id = d.rack_id
                    join rooms rm on rm.id = r.room_id
                    where rm.floor_id = ?
                )
                """,
            floorId
        );
        jdbcTemplate.update(
            """
                delete from devices
                where rack_id in (
                    select r.id
                    from racks r
                    join rooms rm on rm.id = r.room_id
                    where rm.floor_id = ?
                )
                """,
            floorId
        );
        jdbcTemplate.update(
            """
                delete from racks
                where room_id in (select id from rooms where floor_id = ?)
                """,
            floorId
        );
        jdbcTemplate.update(
            """
                delete from info_points
                where floor_id = ?
                   or room_id in (select id from rooms where floor_id = ?)
                """,
            floorId,
            floorId
        );
        jdbcTemplate.update("delete from floor_plan_markers where floor_id = ?", floorId);
        jdbcTemplate.update("delete from map_assets where floor_id = ?", floorId);
        jdbcTemplate.update("delete from rooms where floor_id = ?", floorId);
    }
}
