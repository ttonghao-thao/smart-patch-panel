package com.smartpatch.panel.rack;

import com.smartpatch.panel.model.entity.Device;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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

    private static final Set<String> SPECIALIZED_DEVICE_TYPES = Set.of("SWITCH", "ELECTRONIC_PATCH_PANEL", "DTU", "CABLE_MANAGER");

    private final JdbcTemplate jdbcTemplate;

    public void validate(Device device, Long excludedDeviceId) {
        if (device.getRackId() == null && device.getStartU() == null) {
            resolveDeviceModel(device, excludedDeviceId);
            return;
        }
        if (device.getRackId() == null || device.getStartU() == null) {
            throw badRequest("所属机柜和起始 U 必须同时填写或同时留空");
        }
        Long wiringRoomCount = jdbcTemplate.queryForObject(
            "select count(*) from racks rack join rooms room on room.id = rack.room_id where rack.id = ? and room.wiring_room = true and rack.status = 'ACTIVE'",
            Long.class,
            device.getRackId()
        );
        if (wiringRoomCount == null || wiringRoomCount == 0) {
            throw badRequest("设备只能安装在配线间的启用机柜中");
        }
        resolveDeviceModel(device, excludedDeviceId);
        Integer capacity;
        try {
            capacity = jdbcTemplate.queryForObject(
                "select capacity_u from racks where id = ? for update",
                Integer.class,
                device.getRackId()
            );
        } catch (EmptyResultDataAccessException exception) {
            throw badRequest("所选机柜不存在，请刷新后重新选择");
        }
        if (device.getCustomerId() != null && Boolean.TRUE.equals(jdbcTemplate.queryForObject(
            "select exists(select from rack_customers where rack_id=? and customer_id<>?)",
            Boolean.class, device.getRackId(), device.getCustomerId()))) {
            throw new RackConflictException("目标机柜与设备所属客户不一致，请核对安装位置");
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
            throw badRequest("请选择已完成配置的设备型号");
        }
        try {
            Map<String, Object> model = jdbcTemplate.queryForMap(
                "select panel_medium, model_code as \"modelCode\", device_category as \"deviceCategory\", u_height as \"uHeight\" from device_models where id = ? and configuration_status = 'READY' for share",
                device.getModelId()
            );
            if ("FIBER".equals(model.get("panel_medium"))) throw badRequest("光纤配线架暂仅支持型号配置，不能用于设备建档");
            String category = String.valueOf(model.get("deviceCategory"));
            if (!SPECIALIZED_DEVICE_TYPES.contains(category)) {
                var type = jdbcTemplate.queryForMap("select enabled, supports_ip, supports_rack from device_types where code = ? for share", category);
                if (excludedDeviceId == null && !Boolean.TRUE.equals(type.get("enabled"))) {
                    throw badRequest("设备类型已停用");
                }
                if (device.getRackId() != null && !Boolean.TRUE.equals(type.get("supports_rack"))) {
                    throw badRequest("该设备类型不支持机柜安装");
                }
                if (!Boolean.TRUE.equals(type.get("supports_ip"))) {
                    device.setIpAddress(null);
                }
            }
            device.setDeviceType(category);
            device.setModel(String.valueOf(model.get("modelCode")));
            device.setUHeight(Math.max(1, ((Number) model.get("uHeight")).intValue()));
            device.setProfileStatus("READY");
            normalizeManagementFields(device, category, excludedDeviceId);
        } catch (EmptyResultDataAccessException exception) {
            throw badRequest("所选设备型号不存在或尚未完成型号配置，请刷新后重新选择");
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
        if (StringUtils.hasText(device.getIpAddress())) {
            device.setIpAddress(device.getIpAddress().trim());
        } else {
            device.setIpAddress(null);
        }
        if ("CABLE_MANAGER".equals(category)) {
            device.setIpAddress(null);
        }
        if (!"SWITCH".equals(category)) {
            device.setSnmpVersion(null);
            device.setSnmpCommunity(null);
            return;
        }
        String version = StringUtils.hasText(device.getSnmpVersion())
            ? device.getSnmpVersion().trim().toLowerCase(Locale.ROOT) : null;
        if (version != null && !Set.of("v1", "v2c").contains(version)) {
            throw badRequest("当前采集器仅支持 SNMP v1 或 v2c，请选择支持的版本或清空版本后保存");
        }
        device.setSnmpVersion(version);
        device.setSnmpCommunity(StringUtils.hasText(device.getSnmpCommunity()) ? device.getSnmpCommunity().trim() : null);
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
            throw badRequest("安装失败：设备将占用 " + formatUnits(startU, endU) + "，超出机柜最大 U" + capacity);
        }
        Set<Integer> conflictingUnits = new TreeSet<>();
        occupied.forEach(range -> {
            int occupiedEnd = range.startU() + range.uHeight() - 1;
            int conflictStart = Math.max(startU, range.startU());
            int conflictEnd = Math.min(endU, occupiedEnd);
            for (int unit = conflictStart; unit <= conflictEnd; unit++) {
                conflictingUnits.add(unit);
            }
        });
        if (!conflictingUnits.isEmpty()) {
            throw badRequest("安装失败：" + conflictingUnits.stream()
                .map(unit -> "U" + unit)
                .collect(java.util.stream.Collectors.joining(" / ")) + " 已被其他设备占用");
        }
    }

    private String formatUnits(int startU, int endU) {
        List<String> units = new ArrayList<>();
        for (int unit = startU; unit <= endU; unit++) {
            units.add("U" + unit);
        }
        return String.join(" / ", units);
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public record OccupiedRange(int startU, int uHeight) {
    }
}
