package com.smartpatch.panel.controller;

import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.phase2.CsvResponse;
import com.smartpatch.panel.rack.RackVisualizationService;
import com.smartpatch.panel.service.StorageService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
public class WebPortalCompatibilityController {

    private final JdbcTemplate jdbcTemplate;
    private final StorageService storageService;
    private final RackVisualizationService rackVisualizationService;
    private final QrBatchController qrBatchController;

    @GetMapping("/api/dashboard/trends")
    public Map<String, Object> dashboardTrends() {
        return Map.of(
            "infoPointTrend",
            jdbcTemplate.queryForList("select date(created_at) as bucket, count(*) as value from info_points group by date(created_at) order by bucket desc limit 30"),
            "alarmTrend",
            jdbcTemplate.queryForList("select date(created_at) as bucket, count(*) as value from alerts group by date(created_at) order by bucket desc limit 30"),
            "portTrend",
            jdbcTemplate.queryForList("select date(created_at) as bucket, count(*) as value from ports group by date(created_at) order by bucket desc limit 30")
        );
    }

    @PostMapping("/api/files/upload")
    public Map<String, Object> uploadFile(
        @RequestPart("file") MultipartFile file,
        @RequestParam(defaultValue = "files") String folder
    ) throws IOException {
        StoredFile storedFile = storageService.store(file, folder);
        return Map.of(
            "fileName", storedFile.fileName(),
            "url", storedFile.url(),
            "contentType", storedFile.contentType() == null ? "" : storedFile.contentType(),
            "size", storedFile.size()
        );
    }

    @GetMapping("/api/buildings/{buildingId}/floors")
    public Map<String, Object> buildingFloors(@PathVariable Long buildingId) {
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            """
            select f.*, b.code as building_code, b.name as building_name
            from floors f
            left join buildings b on b.id = f.building_id
            where f.building_id = ?
            order by f.floor_no, f.id
            """,
            buildingId
        );
        return page(records);
    }

    @GetMapping("/api/floors/{floorId}/rooms")
    public Map<String, Object> floorRooms(@PathVariable Long floorId) {
        return page(jdbcTemplate.queryForList("select * from rooms where floor_id = ? order by room_type, code, id", floorId));
    }

    @GetMapping("/api/floors/{floorId}/map")
    public Map<String, Object> floorMap(@PathVariable Long floorId) {
        try {
            return jdbcTemplate.queryForMap("select * from map_assets where floor_id = ? order by id desc limit 1", floorId);
        } catch (EmptyResultDataAccessException ex) {
            return Map.of("floor_id", floorId, "file_url", "", "file_name", "");
        }
    }

    @PostMapping("/api/floors/{floorId}/map")
    public Map<String, Object> uploadFloorMap(@PathVariable Long floorId, @RequestPart("file") MultipartFile file) throws IOException {
        StoredFile storedFile = storageService.store(file, "maps");
        return jdbcTemplate.queryForMap(
            """
            insert into map_assets(floor_id, file_name, file_url, content_type, file_size)
            values (?, ?, ?, ?, ?)
            returning *
            """,
            floorId,
            storedFile.fileName(),
            storedFile.url(),
            storedFile.contentType(),
            storedFile.size()
        );
    }

    @GetMapping("/api/floors/{floorId}/map-objects")
    public Map<String, Object> floorMapObjects(@PathVariable Long floorId) {
        return Map.of(
            "infoPoints",
            jdbcTemplate.queryForList(
                """
                select p.*, r.code as room_code, r.name as room_name
                from info_points p
                left join rooms r on r.id = p.room_id
                where p.floor_id = ?
                order by p.code, p.id
                """,
                floorId
            ),
            "rooms",
            jdbcTemplate.queryForList("select * from rooms where floor_id = ? order by code, id", floorId)
        );
    }

    @PutMapping("/api/info-points/{id}/position")
    public Map<String, Object> updateInfoPointPosition(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        jdbcTemplate.update(
            """
            update info_points
            set x_percent = ?,
                y_percent = ?,
                map_asset_id = coalesce(?, map_asset_id),
                updated_at = now()
            where id = ?
            """,
            payload.get("x_percent"),
            payload.get("y_percent"),
            payload.get("map_asset_id"),
            id
        );
        return jdbcTemplate.queryForMap("select * from info_points where id = ?", id);
    }

    @PutMapping("/api/info-points/positions/batch")
    public Map<String, Object> updateInfoPointPositions(@RequestBody List<Map<String, Object>> positions) {
        int updated = 0;
        for (Map<String, Object> position : positions) {
            jdbcTemplate.update(
                "update info_points set x_percent = ?, y_percent = ?, map_asset_id = coalesce(?, map_asset_id), updated_at = now() where id = ?",
                position.get("x_percent"),
                position.get("y_percent"),
                position.get("map_asset_id"),
                position.get("id")
            );
            updated++;
        }
        return Map.of("updated", updated);
    }

    @GetMapping("/api/info-points/{id}/link")
    public Map<String, Object> infoPointLink(@PathVariable Long id) {
        return page(jdbcTemplate.queryForList("select * from nms_relation_status_view where info_point_id = ? order by id desc", id));
    }

    @GetMapping("/api/info-points/{id}/qrcode")
    public ResponseEntity<byte[]> infoPointQrcode(@PathVariable Long id) throws Exception {
        return qrBatchController.infoPointQr(id);
    }

    @GetMapping("/api/info-points/qrcodes/download")
    public ResponseEntity<byte[]> downloadInfoPointQrcodes() throws Exception {
        List<String> codes = jdbcTemplate.queryForList("select code from info_points order by id desc limit 500", String.class);
        return qrBatchController.download(Map.of("module", "info-points", "codes", codes));
    }

    @GetMapping("/api/wiring-rooms/{roomId}/cabinets")
    public Map<String, Object> cabinetsByWiringRoom(@PathVariable Long roomId) {
        return page(jdbcTemplate.queryForList("select * from racks where room_id = ? order by display_order nulls last, code, id", roomId));
    }

    @GetMapping("/api/cabinets")
    public Map<String, Object> cabinets(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) Long roomId
    ) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        if (roomId == null) {
            Long total = jdbcTemplate.queryForObject("select count(*) from racks", Long.class);
            return Map.of(
                "records",
                jdbcTemplate.queryForList("select * from racks order by id desc limit ? offset ?", safeSize, offset),
                "total",
                total == null ? 0 : total,
                "current",
                safeCurrent,
                "size",
                safeSize
            );
        }
        Long total = jdbcTemplate.queryForObject("select count(*) from racks where room_id = ?", Long.class, roomId);
        return Map.of(
            "records",
            jdbcTemplate.queryForList("select * from racks where room_id = ? order by id desc limit ? offset ?", roomId, safeSize, offset),
            "total",
            total == null ? 0 : total,
            "current",
            safeCurrent,
            "size",
            safeSize
        );
    }

    @PostMapping("/api/cabinets")
    public Map<String, Object> createCabinet(@RequestBody Map<String, Object> payload) {
        return jdbcTemplate.queryForMap(
            """
            insert into racks(room_id, code, name, capacity_u, status, remark)
            values (?, ?, ?, coalesce(?, 42), coalesce(?, 'ACTIVE'), ?)
            returning *
            """,
            payload.get("room_id"),
            payload.get("code"),
            payload.get("name"),
            payload.get("capacity_u"),
            payload.get("status"),
            payload.get("remark")
        );
    }

    @PutMapping("/api/cabinets/{id}")
    public Map<String, Object> updateCabinet(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        jdbcTemplate.update(
            """
            update racks
            set room_id = coalesce(?, room_id),
                code = coalesce(?, code),
                name = coalesce(?, name),
                capacity_u = coalesce(?, capacity_u),
                status = coalesce(?, status),
                remark = coalesce(?, remark),
                updated_at = now()
            where id = ?
            """,
            payload.get("room_id"),
            payload.get("code"),
            payload.get("name"),
            payload.get("capacity_u"),
            payload.get("status"),
            payload.get("remark"),
            id
        );
        return jdbcTemplate.queryForMap("select * from racks where id = ?", id);
    }

    @DeleteMapping("/api/cabinets/{id}")
    public Map<String, Object> deleteCabinet(@PathVariable Long id) {
        int deleted = jdbcTemplate.update("delete from racks where id = ?", id);
        return Map.of("deleted", deleted > 0, "id", id);
    }

    @GetMapping("/api/cabinets/{id}/rack-view")
    public Map<String, Object> cabinetRackView(@PathVariable Long id) {
        return rackVisualizationService.visualization(id);
    }

    @PutMapping("/api/devices/{id}/rack-position")
    public Map<String, Object> updateDeviceRackPosition(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        jdbcTemplate.update(
            "update devices set rack_id = ?, start_u = ?, u_height = coalesce(?, u_height), updated_at = now() where id = ?",
            payload.get("rack_id"),
            payload.get("start_u"),
            payload.get("u_height"),
            id
        );
        return jdbcTemplate.queryForMap("select * from devices where id = ?", id);
    }

    @GetMapping("/api/import-templates/{module}")
    public ResponseEntity<byte[]> importTemplate(@PathVariable String module) {
        return CsvResponse.download(module + "-template.csv", "code,name,remark\n");
    }

    @GetMapping("/api/imports/{taskId}")
    public Map<String, Object> importTask(@PathVariable Long taskId) {
        return jdbcTemplate.queryForMap("select * from import_jobs where id = ?", taskId);
    }

    @GetMapping("/api/imports/{taskId}/failed-rows")
    public Map<String, Object> importFailedRows(@PathVariable Long taskId) {
        return page(jdbcTemplate.queryForList("select * from import_failures where job_id = ? order by row_no", taskId));
    }

    private Map<String, Object> page(List<Map<String, Object>> records) {
        return Map.of("records", records, "total", records.size(), "current", 1, "size", records.size());
    }
}
