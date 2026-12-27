package com.smartpatch.panel.service;

import static com.smartpatch.panel.service.CadRecognitionData.*;

import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.rack.DevicePlacementService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import com.smartpatch.panel.rack.PortTopologyService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class CadPlanPublication {
    private final JdbcTemplate jdbc;
    private final CadRecognitionData data;
    private final PortTopologyService topology;
    private final DevicePlacementService placement;
    private final DeviceMapper devices;
    private final DevicePortProvisioningService ports;
    private final SwitchSnmpBindingService switchBinding;

    void review(long jobId, Object decisions) {
        for (var row : rows(decisions)) {
            String kind = text(row.get("kind"));
            String table = CANDIDATE_TABLES.get(kind);
            Long candidate = id(row.get("id"));
            String action = text(row.get("action"));
            Set<String> actions = switch (kind) {
                case "CABINET", "DEVICE" -> Set.of("SKIP", "PLAN", "MATCH", "CREATE");
                case "TOPOLOGY" -> Set.of("SKIP", "PLAN", "CREATE");
                case "ROUTE" -> Set.of("SKIP", "PLAN");
                default -> Set.of();
            };
            if (table == null || candidate == null || !actions.contains(action)) {
                throw bad("CAD 资产或规划复核操作无效");
            }
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from %s c join cad_import_sheets s on s.id=c.sheet_id
                    join cad_entity_bindings b on b.job_id=s.job_id and b.candidate_type='FLOOR'
                    where s.job_id=? and c.id=? and (b.candidate_id=%s or b.candidate_id=?))
                """.formatted(table, OWNER), Boolean.class, jobId, candidate, id(row.get("floorCandidateId"))))) {
                throw conflict("不能更改已更新楼层的规划归属");
            }
            Map<String, Object> decision = new LinkedHashMap<>();
            decision.put("action", action);
            for (String key : List.of("floorCandidateId", "roomCandidateId", "targetId", "rackId", "modelId")) {
                if (row.get(key) != null) {
                    Long value = id(row.get(key));
                    if (value == null) {
                        throw bad("无效的资源引用");
                    }
                    decision.put(key, value);
                }
            }
            for (String key : List.of("code", "name", "capacityU", "startU")) {
                if (row.get(key) != null) {
                    decision.put(key, bounded(row.get(key), 128));
                }
            }
            Long floorCandidateId = id(decision.get("floorCandidateId"));
            if (!"SKIP".equals(action) && floorCandidateId != null && !Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from cad_floor_candidates where id = ? and job_id = ?)
                """, Boolean.class, floorCandidateId, jobId))) {
                throw bad("规划归属楼层不在当前任务");
            }
            if (jdbc.update("update " + table + """
                 set decision = ?::jsonb where id = ? and sheet_id in (select id from cad_import_sheets where job_id = ?)
                """, data.json(decision), candidate, jobId) != 1) {
                throw conflict("CAD 复核对象已变化");
            }
        }
    }

    boolean roomCreatesCabinet(long jobId, long candidateId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from cad_cabinet_candidates c join cad_import_sheets s on s.id = c.sheet_id
                where s.job_id = ? and c.decision->>'action' = 'CREATE' and c.decision->>'roomCandidateId' = ?)
            """, Boolean.class, jobId, Long.toString(candidateId)));
    }

    void detachRoom(long jobId, long candidateId) {
        if (roomCreatesCabinet(jobId, candidateId)) {
            throw conflict("该房间已用于新建机柜，请先调整机柜归属或处理方式并保存复核");
        }
        for (String table : CANDIDATE_TABLES.values()) {
            jdbc.update("update " + table + """
                 c set decision = c.decision - 'roomCandidateId' from cad_import_sheets s
                 where s.id = c.sheet_id and s.job_id = ? and c.decision->>'roomCandidateId' = ?
                """, jobId, Long.toString(candidateId));
        }
    }

    // Use the same explicit owner / unique drawing label resolution for preview and writes.
    private static final String OWNER = """
        coalesce((c.decision->>'floorCandidateId')::bigint,
            (select case when count(*)=1 then min(f.id) end from cad_floor_candidates f
             where f.job_id=s.job_id and f.detected_label=s.floor_label and f.selected and f.action<>'SKIP'))
        """;

    // A floor with no confirmed rooms is map-only. Keep unresolved owners for the final integrity check.
    private static final String INCLUDE_PLAN = """
        (%1$s is null or exists(select 1 from cad_room_candidates r
            where r.floor_candidate_id=%1$s and r.selected and r.confirmed and r.action<>'SKIP'))
        """.formatted(OWNER);

    Map<String, Object> preview(long jobId) {
        return preview(jobId, null);
    }

    Map<String, Object> preview(long jobId, Long floor) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cad_floor_candidates", jdbc.queryForList("""
            select case when selected then action else 'SKIP' end as action, count(*) as count
            from cad_floor_candidates where job_id = ? and (?::bigint is null or id=?) group by 1 order by 1
            """, jobId, floor, floor));
        for (String table : List.of("cad_room_candidates", "cad_info_point_candidates")) {
            result.put(table, jdbc.queryForList("""
                select case when not f.selected or f.action='SKIP' or not c.selected or c.action='SKIP' then 'SKIP'
                            when not c.confirmed then 'PENDING' else c.action end as action,
                       count(*) as count
                from %s c join cad_floor_candidates f on f.id = c.floor_candidate_id
                where c.job_id = ? and (?::bigint is null or f.id=?) group by 1 order by 1
                """.formatted(table), jobId, floor, floor));
        }
        CANDIDATE_TABLES.forEach((kind, table) -> result.put(kind, jdbc.queryForList("""
            select case when s.selected and %s then coalesce(c.decision->>'action', 'PENDING') else 'SKIP' end as action, count(*) as count
            from %s c join cad_import_sheets s on s.id = c.sheet_id where s.job_id = ?
            and (?::bigint is null or %s=?) group by 1 order by 1
            """.formatted(INCLUDE_PLAN, table, OWNER), jobId, floor, floor)));
        return result;
    }

    List<Map<String, Object>> switches(long jobId, Long floor) {
        return jdbc.queryForList("""
            select c.id, coalesce(nullif(c.decision->>'code', ''), c.payload->>'label', '交换机') as label
            from cad_device_candidates c join cad_import_sheets s on s.id = c.sheet_id
            where s.job_id = ? and s.selected and c.payload->>'category' = 'SWITCH'
                and c.decision->>'action' = 'CREATE' and %s and (?::bigint is null or %s=?) order by c.id
            """.formatted(INCLUDE_PLAN, OWNER), jobId, floor, floor);
    }

    void roomGeometry(long jobId, long candidate, long floor, long target) {
        var rows = jdbc.query("""
            select g.coordinate_sheet_id, g.geometry::text, g.space_type, g.source_geometry::text, g.transform_version from cad_room_geometries g
                where g.room_candidate_id = ? and g.geometry is not null
                  and not exists (select 1 from cad_floor_plan_features f
                      where f.floor_id=? and f.feature_type='ROOM' and f.target_id=?)
            """, (rs, index) -> {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("sheet", rs.getLong(1));
                entry.put("geometry", data.object(rs.getString(2)));
                entry.put("spaceType", rs.getString(3));
                if (rs.getString(4) != null) entry.put("sourceGeometry", data.object(rs.getString(4)));
                entry.put("transformVersion", rs.getInt(5));
                return entry;
            }, candidate, floor, target);
        for (var row : rows) {
            data.validateRoomPolygon(row.get("geometry"));
            long sheet = id(row.remove("sheet"));
            feature(jobId, floor, sheet, "ROOM", candidate, target, row);
        }
    }

    Map<String, Integer> publish(long jobId, Map<Long, Long> floors, Map<Long, Long> rooms, Map<String, Object> credentials, boolean complete) {
        Map<String, Integer> totals = new LinkedHashMap<>();
        Map<Long, PlanCoordinates> geometryFrames = new LinkedHashMap<>();
        for (String kind : List.of("CABINET", "DEVICE", "ROUTE", "TOPOLOGY")) {
            String table = CANDIDATE_TABLES.get(kind);
            var rows = jdbc.query("""
                select c.id, s.id, c.payload::text, c.decision::text, s.floor_label,
                    s.recognition_metadata->'calibration' as calibration, %s as owner
                from %s c join cad_import_sheets s on s.id = c.sheet_id
                where s.job_id = ? and s.selected and c.decision is not null and c.decision->>'action' <> 'SKIP' and %s order by c.id
                """.formatted(OWNER, table, INCLUDE_PLAN), (rs, index) -> new PublicationRow(
                    rs.getLong(1), rs.getLong(2), data.object(rs.getString(3)), data.object(rs.getString(4)),
                    rs.getObject(7, Long.class), rs.getString(6) == null ? Map.of() : data.object(rs.getString(6))), jobId);
            for (var row : rows) {
                Long fc = row.owner();
                Long floor = floors.get(fc);
                if (floor == null) {
                    if (!complete || (fc != null && Boolean.TRUE.equals(jdbc.queryForObject("""
                        select exists(select 1 from cad_entity_bindings where job_id=?
                            and candidate_type='FLOOR' and candidate_id=?)
                        """, Boolean.class, jobId, fc)))) continue;
                    throw conflict("已复核的" + kind + "成果缺少本次发布的目标楼层");
                }
                String action = text(row.decision().get("action"));
                Long target = switch (kind) {
                    case "CABINET" -> cabinet(jobId, floor, row, rooms, action);
                    case "DEVICE" -> device(jobId, floor, row, action, credentials);
                    case "TOPOLOGY" -> "CREATE".equals(action) ? link(floor, row) : null;
                    default -> null;
                };
                var payload = new LinkedHashMap<>(row.payload());
                if ("ROUTE".equals(kind)) {
                    estimate(payload, row.calibration());
                }
                payload.put("review", row.decision());
                long displaySheet = geometryFrames.computeIfAbsent(fc, candidate -> planCoordinates(jobId, candidate))
                    .project(row.sheet(), payload);
                feature(jobId, floor, displaySheet, kind, row.id(), target, payload);
                if (target != null) {
                    String targetType = kind.equals("CABINET") ? "RACK" : kind.equals("TOPOLOGY") ? "PLANNED_LINK" : kind;
                    jdbc.update("""
                        insert into cad_entity_bindings(job_id, candidate_type, candidate_id, target_type,
                            target_id, source_entity_handle) values (?, ?, ?, ?, ?, ?)
                        """, jobId, kind, row.id(), targetType, target, bounded(row.payload().get("handle"), 128));
                }
                totals.merge(kind, 1, Integer::sum);
            }
        }
        return totals;
    }

    private PlanCoordinates planCoordinates(long jobId, long floor) {
        var frames = jdbc.queryForList("""
            select s.id, s.sheet_key, s.bounds_json::text as bounds, s.registration_json::text as registration, f.primary_sheet_id
                from cad_import_sheets s join cad_floor_candidates f on f.job_id = s.job_id and f.detected_label = s.floor_label
                where f.job_id = ? and f.id = ? order by (s.registration_json->>'transformVersion')::bigint desc nulls last, s.id
            """, jobId, floor);
        Long main = frames.isEmpty() ? null : id(frames.get(0).get("primary_sheet_id"));
        Map<String, Object> bounds = frames.stream().filter(frame -> id(frame.get("id")).equals(main)).findFirst()
            .map(frame -> data.object(text(frame.get("bounds")))).orElse(Map.of());
        return new PlanCoordinates(main, bounds, data.projection(frames));
    }

    private record PlanCoordinates(Long main, Map<String, Object> bounds, CadCoordinateProjection projection) {
        @SuppressWarnings("unchecked")
        long project(long source, Map<String, Object> payload) {
            payload.put("sourceSheetId", source);
            var transform = main == null ? null : projection.between(source, main);
            if (transform == null) {
                payload.put("coordinateStatus", "SOURCE_ONLY");
                return source;
            }
            Map<String, Object> display = new LinkedHashMap<>();
            try {
                for (String key : List.of("geometry", "plannedPath")) {
                    if (payload.get(key) instanceof Map<?, ?> geometry) {
                        display.put(key, CadCoordinateProjection.geometry((Map<String, Object>) geometry, transform));
                    }
                }
                if (payload.get("xPercent") instanceof Number x && payload.get("yPercent") instanceof Number y) {
                    double[] point = transform.apply(new double[]{x.doubleValue(), y.doubleValue()});
                    display.put("xPercent", point[0]);
                    display.put("yPercent", point[1]);
                    if (bounds.get("minX") instanceof Number minX && bounds.get("maxX") instanceof Number maxX
                        && bounds.get("minY") instanceof Number minY && bounds.get("maxY") instanceof Number maxY) {
                        display.put("floorX", minX.doubleValue() + point[0] / 100 * (maxX.doubleValue() - minX.doubleValue()));
                        display.put("floorY", maxY.doubleValue() - point[1] / 100 * (maxY.doubleValue() - minY.doubleValue()));
                    }
                }
                if (payload.get("position") instanceof List<?> point && point.size() == 2
                    && point.get(0) instanceof Number x && point.get(1) instanceof Number y) {
                    double[] position = transform.apply(new double[]{x.doubleValue(), y.doubleValue()});
                    display.put("position", List.of(position[0], position[1]));
                }
            } catch (IllegalArgumentException outside) {
                payload.put("coordinateStatus", "SOURCE_ONLY");
                return source;
            }
            payload.putAll(display);
            payload.put("coordinateStatus", "PRIMARY");
            return main;
        }
    }

    private Long cabinet(long jobId, long floor, PublicationRow row, Map<Long, Long> rooms, String action) {
        if ("PLAN".equals(action)) {
            return null;
        }
        if ("MATCH".equals(action)) {
            Long target = id(row.decision().get("targetId"));
            return exactlyOne("select r.id from racks r join rooms a on a.id = r.room_id where r.id = ? and a.floor_id = ?",
                "机柜必须关联当前楼层的已有机柜", target, floor);
        }
        Long room = rooms.get(id(row.decision().get("roomCandidateId")));
        exactlyOne("select id from rooms where id = ? and floor_id = ? and wiring_room",
            "创建机柜必须选择本楼层已确认的机房或配线间", room, floor);
        String code = text(row.decision().getOrDefault("code", row.payload().get("code")));
        String name = text(row.decision().getOrDefault("name", row.payload().get("label")));
        int capacity = intField(row.decision().getOrDefault("capacityU", row.payload().get("capacityU")), "机柜容量", 60);
        if (code.isBlank() || code.length() > 64 || name.isBlank() || name.length() > 128) {
            throw bad("请明确填写机柜编号和名称");
        }
        return jdbc.queryForObject("""
            insert into racks(room_id, code, name, capacity_u, remark) values (?, ?, ?, ?, ?) returning id
            """, Long.class, room, code, name, capacity, "CAD 来源任务 " + jobId);
    }

    private Long device(long jobId, long floor, PublicationRow row, String action, Map<String, Object> credentials) {
        if ("PLAN".equals(action)) {
            return null;
        }
        String category = text(row.payload().get("category"));
        String deviceType = "PATCH_PANEL".equals(category) ? "ELECTRONIC_PATCH_PANEL" : category;
        if ("MATCH".equals(action)) {
            return exactlyOne("""
                select d.id from devices d join racks rack on rack.id = d.rack_id join rooms room on room.id = rack.room_id
                    where d.id = ? and room.floor_id = ? and d.device_type = ?
                """, "设备必须关联同楼层和同类型的已有资产", id(row.decision().get("targetId")), floor, deviceType);
        }
        if (!"SWITCH".equals(category)) {
            throw bad("该类型请发布为规划成果或关联已有登记设备");
        }
        Long rack = id(row.decision().get("rackId"));
        exactlyOne("select r.id from racks r join rooms room on room.id = r.room_id where r.id = ? and room.floor_id = ?",
            "设备机柜必须在目标楼层", rack, floor);
        String code = text(row.decision().getOrDefault("code", row.payload().get("code")));
        if (code.isBlank() || code.length() > 32) {
            throw bad("请填写真实设备 ID");
        }
        Object supplied = credentials.get(Long.toString(row.id()));
        if (!(supplied instanceof Map<?, ?> snmp)) {
            throw bad("创建交换机需要提交实际型号和 SNMP 配置");
        }
        Device device = new Device();
        device.setDeviceId(code);
        device.setModelId(id(row.decision().get("modelId")));
        device.setRackId(rack);
        device.setStartU(intField(row.decision().getOrDefault("startU", row.payload().get("uPosition")), "起始 U 位", 60));
        device.setSnmpVersion(text(snmp.get("version")));
        device.setSnmpCommunity(text(snmp.get("community")));
        device.setIpAddress(text(snmp.get("ipAddress")));
        device.setSourceType("MANUAL");
        device.setStatus("ACTIVE");
        device.setRemark("CAD 来源任务 " + jobId);
        placement.validate(device, null);
        if (!"SWITCH".equals(device.getDeviceType())) {
            throw bad("型号与交换机候选类型不一致");
        }
        devices.insert(device);
        ports.provisionMissingPorts(device);
        switchBinding.syncDevice(device.getId());
        return device.getId();
    }

    private Long link(long floor, PublicationRow row) {
        if (!(row.payload().get("evidence") instanceof Map<?, ?> evidence)
            || !"EXPLICIT_TWO_PORT_ANNOTATION".equals(evidence.get("connection"))) {
            throw bad("生成业务规划关系须有图纸两端端口的明确证据");
        }
        var a = explicitPort(row.payload().get("sourceDevice"), row.payload().get("sourcePort"), floor);
        var b = explicitPort(row.payload().get("targetDevice"), row.payload().get("targetPort"), floor);
        Long rack = id(a.get("rack_id"));
        if (rack == null || !rack.equals(id(b.get("rack_id")))) {
            throw bad("现有规划链路只支持同机柜交换机和配线架");
        }
        var link = topology.createPlannedLink(rack, id(a.get("id")), id(b.get("id")), null,
            bounded(row.payload().get("label"), 128));
        return id(link.get("id"));
    }

    private Map<String, Object> explicitPort(Object device, Object port, long floor) {
        var rows = jdbc.queryForList("""
            select p.id, d.rack_id from ports p join devices d on d.id = p.device_id
                join racks r on r.id = d.rack_id join rooms room on room.id = r.room_id
                where d.device_id = ? and p.port_id = ? and room.floor_id = ?
            """, device, port, floor);
        if (rows.size() != 1) {
            throw conflict("图纸标注的设备和端口无法唯一关联到目标楼层台账");
        }
        return rows.get(0);
    }

    private Long exactlyOne(String sql, String message, Object... args) {
        var rows = jdbc.queryForList(sql, Long.class, args);
        if (rows.size() != 1) {
            throw bad(message);
        }
        return rows.get(0);
    }

    private int intField(Object raw, String label, int max) {
        try {
            int value = Integer.parseInt(text(raw).replaceFirst("^[uU]", "").replaceFirst("[uU]$", ""));
            if (value > 0 && value <= max) {
                return value;
            }
        } catch (NumberFormatException invalid) {
            // Report the invalid field to the reviewer.
        }
        throw bad(label + "须为 1–" + max + " 的整数");
    }

    private void estimate(Map<String, Object> payload, Map<String, Object> calibration) {
        if (!(calibration.get("metersPerDrawingUnit") instanceof Number scale)
            || !(payload.get("sourceGeometry") instanceof Map<?, ?> geometry)
            || !(geometry.get("coordinates") instanceof List<?> points)) {
            return;
        }
        double length = 0.;
        for (int i = 1; i < points.size(); i++) {
            List<?> from = (List<?>) points.get(i-1), to = (List<?>) points.get(i);
            length += Math.hypot(((Number) to.get(0)).doubleValue() - ((Number) from.get(0)).doubleValue(),
                ((Number) to.get(1)).doubleValue() - ((Number) from.get(1)).doubleValue());
        }
        payload.put("lengthState", "CALIBRATED");
        payload.put("estimatedMeters", length * scale.doubleValue());
        payload.put("calibration", calibration);
    }

    private void feature(long job, long floor, Long sheet, String kind, long candidate, Long target, Map<String, Object> payload) {
        jdbc.update("""
            insert into cad_floor_plan_features(floor_id, job_id, sheet_id, feature_type, candidate_id, target_id, payload)
                values (?, ?, ?, ?, ?, ?, ?::jsonb)
            """, floor, job, sheet, kind, candidate, target, data.json(payload));
    }

    private record PublicationRow(long id, long sheet, Map<String, Object> payload, Map<String, Object> decision,
                                  Long owner, Map<String, Object> calibration) {}
}
