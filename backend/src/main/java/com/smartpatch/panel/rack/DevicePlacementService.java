package com.smartpatch.panel.rack;

import com.smartpatch.panel.model.entity.Device;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class DevicePlacementService {

    private static final Set<String> SUPPORTED_DEVICE_TYPES = Set.of("SWITCH", "ELECTRONIC_PATCH_PANEL", "DTU");

    private final JdbcTemplate jdbcTemplate;

    public void validate(Device device, Long excludedDeviceId) {
        if (device.getRackId() == null) {
            throw badRequest("请选择设备所属机柜");
        }
        Long wiringRoomCount = jdbcTemplate.queryForObject(
            "select count(*) from racks rack join rooms room on room.id = rack.room_id where rack.id = ? and room.wiring_room = true",
            Long.class,
            device.getRackId()
        );
        if (wiringRoomCount == null || wiringRoomCount == 0) {
            throw badRequest("设备只能安装在配线间的机柜中");
        }
        resolveDeviceModel(device, excludedDeviceId);
        Integer capacity;
        try {
            capacity = jdbcTemplate.queryForObject(
                "select capacity_u from racks where id = ?",
                Integer.class,
                device.getRackId()
            );
        } catch (EmptyResultDataAccessException exception) {
            throw badRequest("所选机柜不存在，请刷新后重新选择");
        }
        List<Object> args = new ArrayList<>();
        args.add(device.getRackId());
        String sql = """
            select d.start_u, coalesce(dm.u_height, d.u_height) as u_height
            from devices d
            left join device_models dm on dm.id = d.model_id
            where d.rack_id = ?
            """;
        if (excludedDeviceId != null) {
            sql += " and d.id <> ?";
            args.add(excludedDeviceId);
        }
        List<OccupiedRange> occupied = jdbcTemplate.query(
            sql,
            (resultSet, rowNum) -> new OccupiedRange(
                resultSet.getInt("start_u"),
                resultSet.getInt("u_height")
            ),
            args.toArray()
        );
        validatePlacement(
            capacity == null ? 42 : capacity,
            device.getStartU() == null ? 1 : device.getStartU(),
            device.getUHeight() == null ? 1 : device.getUHeight(),
            occupied
        );
    }

    private void resolveDeviceModel(Device device, Long excludedDeviceId) {
        if (device.getModelId() == null) {
            throw badRequest("请选择交换机、配线架或DTU设备型号");
        }
        try {
            Map<String, Object> model = jdbcTemplate.queryForMap(
                "select model_code as \"modelCode\", device_category as \"deviceCategory\", u_height as \"uHeight\" from device_models where id = ?",
                device.getModelId()
            );
            String category = String.valueOf(model.get("deviceCategory")).toUpperCase();
            if (!SUPPORTED_DEVICE_TYPES.contains(category)) {
                throw badRequest("机柜仅支持交换机、配线架和DTU设备");
            }
            device.setDeviceType(category);
            device.setModel(String.valueOf(model.get("modelCode")));
            device.setUHeight(Math.max(1, ((Number) model.get("uHeight")).intValue()));
            normalizeManagementFields(device, category, excludedDeviceId);
        } catch (EmptyResultDataAccessException exception) {
            throw badRequest("所选设备型号不存在，请刷新后重新选择");
        }
    }

    private void normalizeManagementFields(Device device, String category, Long excludedDeviceId) {
        device.setDeviceId(device.getDeviceId() == null ? null : device.getDeviceId().trim());
        if (!StringUtils.hasText(device.getDeviceId())) {
            throw badRequest("设备ID不能为空");
        }
        Long duplicateCount = jdbcTemplate.queryForObject(
            "select count(*) from devices where device_id = ? and id <> coalesce(?, -1)",
            Long.class,
            device.getDeviceId(),
            excludedDeviceId
        );
        if (duplicateCount != null && duplicateCount > 0) {
            throw badRequest("设备ID已存在：" + device.getDeviceId());
        }
        if ("ELECTRONIC_PATCH_PANEL".equals(category)) {
            device.setIpAddress(null);
        } else if (StringUtils.hasText(device.getIpAddress())) {
            device.setIpAddress(device.getIpAddress().trim());
        } else {
            device.setIpAddress(null);
        }
        if (!"SWITCH".equals(category)) {
            device.setSnmpVersion(null);
            device.setSnmpCommunity(null);
            return;
        }
        if (!StringUtils.hasText(device.getSnmpVersion())) {
            throw badRequest("交换机必须选择 SNMP 版本");
        }
        String version = device.getSnmpVersion().trim().toLowerCase(java.util.Locale.ROOT);
        if (!Set.of("v1", "v2c", "v3").contains(version)) {
            throw badRequest("SNMP 版本只能是 v1、v2c 或 v3");
        }
        if (!StringUtils.hasText(device.getSnmpCommunity())) {
            throw badRequest("交换机必须填写 SNMP 团体字");
        }
        device.setSnmpVersion(version);
        device.setSnmpCommunity(device.getSnmpCommunity().trim());
    }

    public void validatePlacement(int capacity, int startU, int uHeight, List<OccupiedRange> occupied) {
        if (startU < 1) {
            throw badRequest("起始 U 位必须大于等于 1");
        }
        if (uHeight < 1) {
            throw badRequest("设备高度必须大于等于 1U");
        }
        int endU = startU + uHeight - 1;
        if (endU > capacity) {
            throw badRequest("设备超出机柜容量，最大允许 U 位为 " + capacity);
        }
        boolean overlaps = occupied.stream().anyMatch(range -> {
            int occupiedEnd = range.startU() + range.uHeight() - 1;
            return startU <= occupiedEnd && endU >= range.startU();
        });
        if (overlaps) {
            throw badRequest("所选 U 位已被其他设备占用");
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public record OccupiedRange(int startU, int uHeight) {
    }
}
