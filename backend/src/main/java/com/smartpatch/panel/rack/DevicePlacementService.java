package com.smartpatch.panel.rack;

import com.smartpatch.panel.model.entity.Device;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class DevicePlacementService {

    private final JdbcTemplate jdbcTemplate;

    public void validate(Device device, Long excludedDeviceId) {
        if (device.getRackId() == null) {
            return;
        }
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
            resolveUHeight(device),
            occupied
        );
    }

    private int resolveUHeight(Device device) {
        int fallback = device.getUHeight() == null ? 1 : device.getUHeight();
        if (device.getModelId() == null) {
            return fallback;
        }
        try {
            Integer templateHeight = jdbcTemplate.queryForObject(
                "select u_height from device_models where id = ?",
                Integer.class,
                device.getModelId()
            );
            int resolved = templateHeight == null ? fallback : templateHeight;
            device.setUHeight(resolved);
            return resolved;
        } catch (EmptyResultDataAccessException exception) {
            return fallback;
        }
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
