package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.model.dto.StoredFile;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CadImportService {

    private static final DateTimeFormatter JOB_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final Pattern INFO_POINT_CODE = Pattern.compile("^[A-Za-z0-9-]+$");
    private static final Pattern ASCII_DXF_HEADER = Pattern.compile(
        "\\uFEFF?(?:[ \\t]*999[ \\t]*\\R[^\\r\\n]*\\R)*+[ \\t]*0[ \\t]*\\R[ \\t]*SECTION[ \\t]*\\R[ \\t]*2[ \\t]*\\R[ \\t]*\\w+",
        Pattern.CASE_INSENSITIVE
    );
    private static final Set<String> JOB_REVIEWABLE = Set.of("NEEDS_REVIEW", "READY_TO_PUBLISH");
    private static final Set<String> ACTIONS = Set.of("CREATE", "MATCH", "SKIP");
    private static final Set<String> SERVICE_TYPES = Set.of(
        "DATA", "VOICE", "ACCESS_CONTROL", "SURVEILLANCE", "AP", "PRINTER", "OTHER"
    );

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final StorageService storageService;
    private final StorageProperties storageProperties;
    private final CadImportProperties properties;
    private final NmsOperationAuditService auditService;

    @Transactional
    public Map<String, Object> create(Long buildingId, MultipartFile file, String operator) throws IOException {
        validateBuilding(buildingId);
        validateDxf(file);
        String jobNo = "CAD-" + JOB_TIME.format(LocalDateTime.now()) + "-"
            + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String checksum = sha256(file);
        StoredFile stored = storageService.store(file, "cad-" + jobNo.toLowerCase(Locale.ROOT));
        Long id = jdbcTemplate.queryForObject(
            """
                insert into cad_import_jobs(
                    job_no, building_id, original_file_name, source_file_url, file_size,
                    checksum_sha256, status, progress, uploaded_by
                ) values (?, ?, ?, ?, ?, ?, 'UPLOADED', 5, ?)
                returning id
                """,
            Long.class,
            jobNo,
            buildingId,
            safe(stored.fileName()),
            stored.url(),
            stored.size(),
            checksum,
            safe(operator)
        );
        Map<String, Object> result = findJob(id);
        auditService.log(operator, "CAD_IMPORT_UPLOAD", "CAD_IMPORT_JOB", id, result, "SUCCESS", "整栋 DXF 已上传，等待解析");
        return result;
    }

    public List<Map<String, Object>> list(Long buildingId) {
        List<Object> args = new ArrayList<>();
        String where = "";
        if (buildingId != null) {
            where = " where job.building_id = ?";
            args.add(buildingId);
        }
        return jdbcTemplate.queryForList(
            """
                select job.id, job.job_no as "jobNo", job.building_id as "buildingId",
                       b.name as "buildingName", job.original_file_name as "originalFileName",
                       job.file_size as "fileSize", job.status, job.progress,
                       job.drawing_scope as "drawingScope", job.error_message as "errorMessage",
                       job.uploaded_by as "uploadedBy", job.reviewed_by as "reviewedBy",
                       job.published_by as "publishedBy", job.created_at as "createdAt",
                       job.updated_at as "updatedAt", job.published_at as "publishedAt"
                from cad_import_jobs job
                join buildings b on b.id = job.building_id
                """ + where + " order by job.id desc",
            args.toArray()
        );
    }

    public List<Map<String, Object>> recognitionRules(Long jobId) {
        return jdbcTemplate.queryForList(
            """
            select rule.source_pattern as "sourcePattern", rule.service_type as "serviceType"
            from cad_recognition_rules rule
            join cad_import_jobs job on job.building_id = rule.building_id
            where job.id = ? and rule.enabled = true
            order by rule.id
            """,
            jobId
        );
    }

    public Map<String, Object> detail(Long id) {
        Map<String, Object> result = new LinkedHashMap<>(findJob(id));
        try { result.put("summary", objectMapper.readValue(jsonValue(result.get("summary")), Map.class)); }
        catch (JsonProcessingException error) { throw new IllegalStateException("CAD 摘要格式错误", error); }
        result.put("layers", jdbcTemplate.queryForList(
            """
                select id, layer_name as "layerName", entity_count as "entityCount",
                       entity_types_json as "entityTypes", visible, selected
                from cad_import_layers where job_id = ? order by id
                """, id
        ));
        result.put("sheets", jdbcTemplate.queryForList(
            """
                select id, sheet_key as "sheetKey", sheet_title as "sheetTitle",
                       floor_label as "floorLabel", professional_type as "professionalType",
                       bounds_json as bounds, preview_url as "previewUrl", entity_count as "entityCount",
                       selected, primary_floor_plan as "primaryFloorPlan", confidence
                from cad_import_sheets where job_id = ? order by id
                """, id
        ));
        for (var sheet : list(result.get("sheets"))) {
            try { sheet.put("bounds", objectMapper.readValue(jsonValue(sheet.get("bounds")), Map.class)); }
            catch (JsonProcessingException error) { throw new IllegalStateException("图框范围格式错误", error); }
        }
        List<Map<String, Object>> floors = jdbcTemplate.queryForList(
            """
                select fc.id, fc.floor_key as "floorKey", fc.detected_label as "detectedLabel",
                       fc.proposed_name as "proposedName", fc.proposed_floor_no as "proposedFloorNo",
                       fc.floor_type as "floorType", fc.display_order as "displayOrder", fc.action,
                       fc.target_floor_id as "targetFloorId", f.name as "targetFloorName",
                       fc.primary_sheet_id as "primarySheetId", fc.selected, fc.confidence,
                       fc.issue_message as "issueMessage"
                from cad_floor_candidates fc
                left join floors f on f.id = fc.target_floor_id
                where fc.job_id = ? order by fc.display_order, fc.id
                """, id
        );
        for (Map<String, Object> floor : floors) {
            Long floorCandidateId = number(floor.get("id"));
            floor.put("rooms", jdbcTemplate.queryForList(
                """
                    select rc.id, rc.source_text as "sourceText", rc.proposed_code as "proposedCode",
                           rc.proposed_name as "proposedName", rc.proposed_room_type as "proposedRoomType",
                           rc.x_percent as "xPercent", rc.y_percent as "yPercent", rc.action,
                           rc.target_room_id as "targetRoomId", r.name as "targetRoomName",
                           rc.selected, rc.confidence, rc.issue_message as "issueMessage", rc.confirmed,
                           rc.source_sheet_id as "sourceSheetId", rc.coordinate_sheet_id as "coordinateSheetId"
                    from cad_room_candidates rc
                    left join rooms r on r.id = rc.target_room_id
                    where rc.floor_candidate_id = ? order by rc.id
                    """, floorCandidateId
            ));
            floor.put("points", jdbcTemplate.queryForList(
                """
                    select pc.id, pc.room_candidate_id as "roomCandidateId",
                           pc.cad_local_id as "cadLocalId", pc.proposed_code as "proposedCode",
                           pc.service_type as "serviceType", pc.x_percent as "xPercent",
                           pc.y_percent as "yPercent", pc.action,
                           pc.target_info_point_id as "targetInfoPointId", pc.selected,
                           pc.confidence, pc.issue_message as "issueMessage", pc.confirmed,
                           pc.source_sheet_id as "sourceSheetId", pc.coordinate_sheet_id as "coordinateSheetId",
                           pc.merged_into_id as "mergedIntoId"
                    from cad_info_point_candidates pc
                    where pc.floor_candidate_id = ? order by pc.id
                    """, floorCandidateId
            ));
        }
        result.put("floors", floors);
        result.put("existingFloors", existingFloors(number(result.get("buildingId"))));
        result.put("existingRooms", existingRooms(number(result.get("buildingId"))));
        result.put("floorCapacity", floorCapacity(id, number(result.get("buildingId"))));
        result.put("symbolMappings", jdbcTemplate.queryForList(
            """
                select id, source_pattern as "sourcePattern", service_type as "serviceType", enabled
                from cad_symbol_mappings where job_id = ? order by id
                """, id
        ));
        return result;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> assistance(Long id, Map<String, Object> payload) {
        Map<String, Object> job = detail(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能进行复核辅助");
        if (!java.util.Objects.equals(number(payload.get("reviewVersion")), number(job.get("reviewVersion")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新后重试");
        }
        Object draftValue = payload.get("draft");
        if (!(draftValue instanceof Map<?, ?> draft)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少复核草稿");
        Set<String> codes = new HashSet<>();
        for (var floor : list(job.get("floors"))) for (var point : list(floor.get("points"))) codes.add(safe(point.get("proposedCode")));
        for (var point : list(draft.get("points"))) codes.add(safe(point.get("proposedCode")));
        Set<String> existingCodes = new HashSet<>(jdbcTemplate.queryForList(
            "select code from info_points where code in (select jsonb_array_elements_text(?::jsonb))", String.class, json(codes)));
        return CadReviewAssistance.preview(job, payload, list(job.get("existingFloors")), list(job.get("existingRooms")), existingCodes);
    }

    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> adjustFloorCapacity(Long id, Map<String, Object> payload, String operator) {
        Map<String, Object> job = lockJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能调整楼栋层数");
        if (!java.util.Objects.equals(number(payload.get("reviewVersion")), number(job.get("reviewVersion")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新后重试");
        }
        Long buildingId = number(job.get("buildingId"));
        var capacity = floorCapacity(id, buildingId);
        if (!java.util.Objects.equals(number(payload.get("expectedFloorCount")), number(capacity.get("configured")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "楼栋层数已变化，请刷新后重新确认");
        }
        Object value = payload.get("floorCount");
        if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() != n.intValue()
            || n.intValue() < Math.max(1, capacity.get("required"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼栋层数必须为整数且不少于发布后所需的 " + capacity.get("required") + " 层");
        }
        jdbcTemplate.update("update buildings set floor_count = ?, updated_at = now() where id = ?", n.intValue(), buildingId);
        jdbcTemplate.update("update cad_import_jobs set review_version = review_version + 1, updated_at = now() where id = ?", id);
        auditService.log(operator, "CAD_BUILDING_FLOOR_COUNT", "BUILDING", buildingId,
            Map.of("jobId", id, "previousFloorCount", capacity.get("configured"), "floorCount", n.intValue()), "SUCCESS", "管理员明确调整楼栋层数");
        List<String> issues = validatePublishReadiness(id, buildingId);
        jdbcTemplate.update("update cad_import_jobs set status = ?, progress = ?, summary_json = jsonb_set(summary_json, '{reviewIssues}', ?::jsonb, true) where id = ?",
            issues.isEmpty() ? "READY_TO_PUBLISH" : "NEEDS_REVIEW", issues.isEmpty() ? 80 : 70, json(issues), id);
        return detail(id);
    }

    private List<Map<String, Object>> existingFloors(Long buildingId) {
        return jdbcTemplate.queryForList("select id, building_id as \"buildingId\", name, floor_no as \"floorNo\" from floors where building_id = ? order by floor_no, id", buildingId);
    }

    private List<Map<String, Object>> existingRooms(Long buildingId) {
        return jdbcTemplate.queryForList("select r.id, r.floor_id as \"floorId\", r.code, r.name, case when r.wiring_room then 'WIRING' else 'NORMAL' end as \"candidateRoomType\" from rooms r join floors f on f.id = r.floor_id where f.building_id = ? order by f.floor_no, r.id", buildingId);
    }

    private Map<String, Integer> floorCapacity(Long jobId, Long buildingId) {
        int configured = count("select floor_count from buildings where id = ?", buildingId);
        int existing = count("select count(*) from floors where building_id = ?", buildingId);
        int creating = count("select count(*) from cad_floor_candidates where job_id = ? and selected = true and action = 'CREATE'", jobId);
        return Map.of("configured", configured, "existing", existing, "creating", creating, "required", existing + creating);
    }

    @Transactional
    public Map<String, Object> review(Long id, Map<String, Object> payload, String operator) {
        Map<String, Object> job = lockJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务状态不能复核");
        if (!java.util.Objects.equals(number(payload.get("reviewVersion")), number(job.get("reviewVersion")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "其他用户已更新复核，请刷新后再保存");
        }
        updateSheets(id, list(payload.get("sheets")));
        updateFloors(id, list(payload.get("floors")));
        updateRooms(id, list(payload.get("rooms")));
        updatePoints(id, list(payload.get("points")));
        List<String> issues = validatePublishReadiness(id, number(job.get("buildingId")));
        String status = issues.isEmpty() ? "READY_TO_PUBLISH" : "NEEDS_REVIEW";
        jdbcTemplate.update(
            "update cad_import_jobs set status = ?, progress = ?, reviewed_by = ?, reviewed_at = now(), review_version = review_version + 1, "
                + "summary_json = jsonb_set(summary_json, '{reviewIssues}', ?::jsonb, true), updated_at = now() where id = ?",
            status, issues.isEmpty() ? 80 : 70, safe(operator), json(issues), id
        );
        Map<String, Object> result = detail(id);
        auditService.log(operator, "CAD_IMPORT_REVIEW", "CAD_IMPORT_JOB", id,
            Map.of("status", status, "issues", issues), "SUCCESS", "DXF 识别候选已复核");
        return result;
    }

    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> publish(Long id, Long reviewVersion, String operator) {
        Map<String, Object> job = lockJob(id);
        if (!java.util.Objects.equals(number(job.get("reviewVersion")), reviewVersion)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新后确认发布");
        }
        requireStatus(job, Set.of("READY_TO_PUBLISH"), "任务尚未达到可发布状态，请先完成复核");
        Long buildingId = number(job.get("buildingId"));
        List<String> issues = validatePublishReadiness(id, buildingId);
        if (!issues.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, String.join("；", issues));
        }
        String batchNo = "CADPUB-" + JOB_TIME.format(LocalDateTime.now()) + "-"
            + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        Long batchId = jdbcTemplate.queryForObject(
            "insert into cad_publish_batches(job_id, batch_no, status, published_by) values (?, ?, 'PUBLISHING', ?) returning id",
            Long.class, id, batchNo, safe(operator)
        );
        jdbcTemplate.update("update cad_import_jobs set status = 'PUBLISHING', progress = 90, updated_at = now() where id = ?", id);

        int floorsCreated = 0;
        int roomsCreated = 0;
        int pointsCreated = 0;
        int mapsCreated = 0;
        Map<Long, Long> floorBindings = new LinkedHashMap<>();
        Map<Long, Long> roomBindings = new LinkedHashMap<>();

        List<Map<String, Object>> floors = jdbcTemplate.queryForList(
            """
                select * from cad_floor_candidates
                where job_id = ? and selected = true and action <> 'SKIP'
                order by display_order, id
                """, id
        );
        for (Map<String, Object> floor : floors) {
            Long candidateId = number(floor.get("id"));
            Long floorId = number(floor.get("target_floor_id"));
            if ("CREATE".equals(floor.get("action"))) {
                floorId = jdbcTemplate.queryForObject(
                    "insert into floors(building_id, name, floor_no, remark) values (?, ?, ?, ?) returning id",
                    Long.class, buildingId, floor.get("proposed_name"), floor.get("proposed_floor_no"),
                    "由 " + job.get("jobNo") + " DXF 识别发布创建"
                );
                floorsCreated++;
            }
            floorBindings.put(candidateId, floorId);
            bind(id, "FLOOR", candidateId, "FLOOR", floorId, null);
            Long sheetId = number(floor.get("primary_sheet_id"));
            if (sheetId != null) {
                Map<String, Object> sheet = one(
                    "select preview_url, sheet_title, bounds_json from cad_import_sheets where id = ? and job_id = ?",
                    sheetId, id
                );
                if (StringUtils.hasText((String) sheet.get("preview_url"))) {
                    int version = count("select coalesce(max(version_no), 0) + 1 from map_assets where floor_id = ?", floorId);
                    jdbcTemplate.update(
                        "update map_assets set is_active = false, updated_at = now() where floor_id = ? and source_type = 'CAD_IMPORT'",
                        floorId
                    );
                    jdbcTemplate.update(
                        """
                            insert into map_assets(
                                floor_id, file_name, file_url, content_type, file_size,
                                asset_type, source_type, source_job_id, source_sheet_id,
                                version_no, is_active, bounds_json, render_url, checksum_sha256
                            ) values (?, ?, ?, 'image/svg+xml', 0, 'CAD_SVG', 'CAD_IMPORT', ?, ?, ?, true, ?::jsonb, ?, ?)
                            """,
                        floorId, safe(sheet.get("sheet_title")) + ".svg", sheet.get("preview_url"), id, sheetId,
                        version, jsonValue(sheet.get("bounds_json")), sheet.get("preview_url"), job.get("checksumSha256")
                    );
                    mapsCreated++;
                }
            }
        }

        List<Map<String, Object>> rooms = jdbcTemplate.queryForList(
            """
                select rc.*, fc.action as floor_action
                from cad_room_candidates rc
                join cad_floor_candidates fc on fc.id = rc.floor_candidate_id
                where rc.job_id = ? and rc.selected = true and rc.action <> 'SKIP'
                  and fc.selected = true and fc.action <> 'SKIP'
                order by rc.id
                """, id
        );
        for (Map<String, Object> room : rooms) {
            Long candidateId = number(room.get("id"));
            Long floorId = floorBindings.get(number(room.get("floor_candidate_id")));
            Long roomId = number(room.get("target_room_id"));
            if ("CREATE".equals(room.get("action"))) {
                boolean wiring = "WIRING".equals(room.get("proposed_room_type"));
                roomId = jdbcTemplate.queryForObject(
                    """
                        insert into rooms(floor_id, code, name, room_type, normal_room, wiring_room, remark)
                        values (?, ?, ?, ?, ?, ?, ?) returning id
                        """,
                    Long.class, floorId, room.get("proposed_code"), room.get("proposed_name"),
                    wiring ? "WIRING_ROOM" : "NORMAL_ROOM", !wiring, wiring,
                    "由 " + job.get("jobNo") + " DXF 识别发布创建"
                );
                roomsCreated++;
            }
            if ("MATCH".equals(room.get("action"))) {
                var existingRoom = one("select name, wiring_room from rooms where id = ?", roomId);
                room.put("proposed_name", existingRoom.get("name"));
                room.put("proposed_room_type", Boolean.TRUE.equals(existingRoom.get("wiring_room")) ? "WIRING" : "NORMAL");
            }
            roomBindings.put(candidateId, roomId);
            bind(id, "ROOM", candidateId, "ROOM", roomId, (String) room.get("source_entity_handle"));
            if (room.get("x_percent") != null && room.get("y_percent") != null) {
                Integer markerExists = jdbcTemplate.queryForObject(
                    "select count(*) from floor_plan_markers where floor_id = ? and target_type = 'ROOM' and target_id = ?",
                    Integer.class, floorId, roomId
                );
                if (markerExists != null && markerExists == 0) {
                    boolean wiring = "WIRING".equals(room.get("proposed_room_type"));
                    jdbcTemplate.update(
                        """
                            insert into floor_plan_markers(
                                floor_id, marker_type, label, x_percent, y_percent, target_type, target_id
                            ) values (?, ?, ?, ?, ?, 'ROOM', ?)
                            """,
                        floorId, wiring ? "WIRING_ROOM" : "NORMAL_ROOM", room.get("proposed_name"),
                        room.get("x_percent"), room.get("y_percent"), roomId
                    );
                }
            }
        }

        List<Map<String, Object>> points = jdbcTemplate.queryForList(
            """
                select pc.* from cad_info_point_candidates pc
                join cad_floor_candidates fc on fc.id = pc.floor_candidate_id
                where pc.job_id = ? and pc.selected = true and pc.action = 'CREATE'
                  and fc.selected = true and fc.action <> 'SKIP'
                order by pc.id
                """, id
        );
        for (Map<String, Object> point : points) {
            Long floorId = floorBindings.get(number(point.get("floor_candidate_id")));
            Long roomId = roomBindings.get(number(point.get("room_candidate_id")));
            Long mapAssetId = jdbcTemplate.query(
                "select id from map_assets where floor_id = ? and is_active = true order by version_no desc, id desc limit 1",
                rs -> rs.next() ? rs.getLong(1) : null, floorId
            );
            Long pointId = jdbcTemplate.queryForObject(
                """
                    insert into info_points(
                        floor_id, room_id, map_asset_id, code, name, point_type,
                        x_percent, y_percent, location, service_type, remark
                    ) values (?, ?, ?, ?, '', ?, ?, ?, ?, ?, ?) returning id
                    """,
                Long.class, floorId, roomId, mapAssetId, point.get("proposed_code"),
                point.get("cad_local_id"), point.get("x_percent"), point.get("y_percent"),
                location(buildingId, floorId, roomId), point.get("service_type"),
                "CAD原始点位ID: " + safe(point.get("cad_local_id")) + "；来源任务: " + job.get("jobNo")
            );
            bind(id, "INFO_POINT", number(point.get("id")), "INFO_POINT", pointId,
                (String) point.get("source_entity_handle"));
            pointsCreated++;
        }
        jdbcTemplate.update("""
            insert into cad_entity_bindings(job_id, candidate_type, candidate_id, target_type, target_id, source_entity_handle)
            select p.job_id, 'INFO_POINT', p.id, 'INFO_POINT', b.target_id, p.source_entity_handle
            from cad_info_point_candidates p join cad_entity_bindings b
              on b.job_id = p.job_id and b.candidate_type = 'INFO_POINT' and b.candidate_id = p.merged_into_id
            where p.job_id = ? and p.action = 'SKIP'
            on conflict do nothing
            """, id);

        Map<String, Object> resultSummary = Map.of(
            "floorsCreated", floorsCreated,
            "roomsCreated", roomsCreated,
            "infoPointsCreated", pointsCreated,
            "mapsCreated", mapsCreated
        );
        jdbcTemplate.update(
            "update cad_publish_batches set status = 'PUBLISHED', result_json = ?::jsonb, updated_at = now() where id = ?",
            json(resultSummary), batchId
        );
        jdbcTemplate.update(
            """
                update cad_import_jobs set status = 'PUBLISHED', progress = 100,
                    published_by = ?, published_at = now(), error_message = null,
                    summary_json = summary_json || ?::jsonb, updated_at = now()
                where id = ?
                """,
            safe(operator), json(Map.of("publishResult", resultSummary)), id
        );
        auditService.log(operator, "CAD_IMPORT_PUBLISH", "CAD_IMPORT_JOB", id, resultSummary,
            "SUCCESS", "DXF 识别成果已发布到楼栋资源台账");
        return detail(id);
    }

    @Transactional
    public String markParsing(Long id) {
        String token = UUID.randomUUID().toString();
        int updated = jdbcTemplate.update(
            "update cad_import_jobs set status = 'PARSING', parse_token = ?, progress = 15, error_message = null, "
                + "review_version = review_version + 1, reviewed_by = null, reviewed_at = null, updated_at = now() "
                + "where id = ? and status in ('UPLOADED', 'FAILED', 'NEEDS_REVIEW', 'READY_TO_PUBLISH')", token, id
        );
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前任务状态不能重新解析");
        }
        jdbcTemplate.update("delete from cad_import_layers where job_id = ?", id);
        jdbcTemplate.update("delete from cad_floor_candidates where job_id = ?", id);
        jdbcTemplate.update("delete from cad_import_sheets where job_id = ?", id);
        jdbcTemplate.update("delete from cad_symbol_mappings where job_id = ?", id);
        return token;
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000)
    public void expireAbandonedParses() {
        jdbcTemplate.update("update cad_import_jobs set status = 'FAILED', error_message = '解析任务超时或服务中断，请重新解析', updated_at = now() where status = 'PARSING' and updated_at < now() - interval '15 minutes'");
    }

    @Transactional
    public void saveParseResult(Long id, String token, Map<String, Object> parsed) {
        Map<String, Object> job = lockJob(id);
        if (!"PARSING".equals(job.get("status")) || !token.equals(job.get("parseToken"))) {
            return;
        }
        for (Map<String, Object> layer : list(parsed.get("layers"))) {
            jdbcTemplate.update(
                "insert into cad_import_layers(job_id, layer_name, entity_count, entity_types_json) values (?, ?, ?, ?::jsonb)",
                id, safe(layer.get("name")), integer(layer.get("entityCount")), json(layer.get("entityTypes"))
            );
        }
        Map<String, Long> floorIds = new LinkedHashMap<>();
        Map<String, Long> primarySheetIds = new LinkedHashMap<>();
        Set<String> floorsWithDeclaredPrimary = new HashSet<>();
        for (Map<String, Object> sheet : list(parsed.get("sheets"))) {
            String sheetKey = safe(sheet.get("key"));
            String floorKey = safe(sheet.get("floorKey"));
            Long sheetId = jdbcTemplate.queryForObject(
                """
                    insert into cad_import_sheets(
                        job_id, sheet_key, sheet_title, floor_label, professional_type,
                        bounds_json, preview_url, entity_count, selected, primary_floor_plan, confidence
                    ) values (?, ?, ?, ?, ?, ?::jsonb, ?, ?, true, ?, ?) returning id
                    """,
                Long.class, id, sheetKey, sheet.get("title"), sheet.get("floorLabel"),
                safe(sheet.get("professionalType")), json(sheet.get("bounds")), sheet.get("previewUrl"),
                integer(sheet.get("entityCount")), bool(sheet.get("primary")), decimal(sheet.get("confidence"))
            );
            if (bool(sheet.get("primary")) && floorsWithDeclaredPrimary.add(floorKey)) {
                primarySheetIds.put(floorKey, sheetId);
            } else {
                primarySheetIds.putIfAbsent(floorKey, sheetId);
            }
            if (!floorIds.containsKey(floorKey)) {
                Long floorId = jdbcTemplate.queryForObject(
                    """
                        insert into cad_floor_candidates(
                            job_id, floor_key, detected_label, proposed_name, proposed_floor_no,
                            display_order, confidence
                        ) values (?, ?, ?, ?, ?, ?, ?) returning id
                        """,
                    Long.class, id, floorKey, sheet.get("floorLabel"), sheet.get("floorName"),
                    integerOrNull(sheet.get("floorNo")), integer(sheet.get("displayOrder")),
                    decimal(sheet.get("confidence"))
                );
                floorIds.put(floorKey, floorId);
            }
            Long floorId = floorIds.get(floorKey);
            for (Map<String, Object> room : list(sheet.get("rooms"))) {
                jdbcTemplate.update(
                    """
                        insert into cad_room_candidates(
                            job_id, floor_candidate_id, source_entity_handle, source_text,
                            proposed_code, proposed_name, proposed_room_type,
                            x_percent, y_percent, confidence, issue_message, source_sheet_id, source_x, source_y, coordinate_sheet_id
                        ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                    id, floorId, room.get("handle"), room.get("text"), "S" + sheetId + "-" + room.get("code"), room.get("name"),
                    safe(room.get("roomType")), room.get("xPercent"), room.get("yPercent"),
                    decimal(room.get("confidence")), room.get("issueMessage"), sheetId, room.get("sourceX"), room.get("sourceY"), sheetId
                );
            }
            sheet.put("id", sheetId);
            savePointCandidates(id, floorId, sheet, job);
        }
        for (Map.Entry<String, Long> entry : floorIds.entrySet()) {
            Long primarySheetId = primarySheetIds.get(entry.getKey());
            if (primarySheetId != null) {
                jdbcTemplate.update("update cad_floor_candidates set primary_sheet_id = ? where id = ?", primarySheetId, entry.getValue());
            }
        }
        for (Map<String, Object> mapping : list(parsed.get("symbolMappings"))) {
            jdbcTemplate.update(
                "insert into cad_symbol_mappings(job_id, source_pattern, service_type) values (?, ?, ?) on conflict do nothing",
                id, mapping.get("sourcePattern"), mapping.get("serviceType")
            );
        }
        int floorCount = floorIds.size();
        int roomCount = count("select count(*) from cad_room_candidates where job_id = ?", id);
        int pointCount = count("select count(*) from cad_info_point_candidates where job_id = ?", id);
        jdbcTemplate.update(
            """
                update cad_import_jobs set status = 'NEEDS_REVIEW', progress = 65,
                    dxf_version = ?, summary_json = ?::jsonb, error_message = null, updated_at = now()
                where id = ?
                """,
            parsed.get("dxfVersion"), json(Map.of(
                "floorCandidates", floorCount,
                "roomCandidates", roomCount,
                "infoPointCandidates", pointCount,
                "units", safe(parsed.get("units")), "recognition", parsed.getOrDefault("summary", Map.of())
            )), id
        );
    }

    @Transactional
    public void markFailed(Long id, String token, String message) {
        jdbcTemplate.update(
            "update cad_import_jobs set status = 'FAILED', error_message = ?, updated_at = now() where id = ? and status = 'PARSING' and parse_token = ?",
            abbreviate(message, 2000), id, token
        );
    }

    public Path sourcePath(Long id) {
        Map<String, Object> job = findJob(id);
        String url = safe(job.get("sourceFileUrl"));
        if (!url.startsWith("/uploads/")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "CAD 源文件不是本地存储，当前转换器无法读取");
        }
        Path root = Path.of(storageProperties.getLocalPath()).toAbsolutePath().normalize();
        Path path = root.resolve(url.substring("/uploads/".length())).normalize();
        if (!path.startsWith(root) || !Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD 源文件不存在");
        }
        return path;
    }

    public List<Map<String, Object>> manualRegions(Long id) {
        try { return list(objectMapper.readValue(jsonValue(jdbcTemplate.queryForObject("select manual_regions from cad_import_jobs where id = ?", Object.class, id)), List.class)); }
        catch (JsonProcessingException error) { throw new IllegalStateException(error); }
    }

    @Transactional
    public String prepareRegions(Long id, Map<String, Object> payload, String operator) {
        var job = lockJob(id);
        requireStatus(job, Set.of("NEEDS_REVIEW", "READY_TO_PUBLISH", "FAILED"), "当前任务不能重新划分图纸");
        if (!java.util.Objects.equals(number(job.get("reviewVersion")), number(payload.get("reviewVersion")))) throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新");
        var regions = list(payload.get("regions"));
        if (regions.isEmpty() || regions.size() > 80) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供 1 到 80 个图纸区域");
        for (var region : regions) {
            required(region.get("title"), "图纸标题不能为空");
            if (integerOrNull(region.get("floorNo")) == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请指定楼层号");
            try {
                double x = Double.parseDouble(safe(region.get("minX"))), y = Double.parseDouble(safe(region.get("minY"))), xx = Double.parseDouble(safe(region.get("maxX"))), yy = Double.parseDouble(safe(region.get("maxY")));
                if (!Double.isFinite(x + y + xx + yy) || xx <= x || yy <= y) throw new NumberFormatException();
            } catch (NumberFormatException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图框范围不合法"); }
        }
        jdbcTemplate.update("update cad_import_jobs set manual_regions = ?::jsonb, status = 'FAILED', review_version = review_version + 1 where id = ?", json(regions), id);
        auditService.log(operator, "CAD_REGIONS_REPLACE", "CAD_IMPORT_JOB", id, payload, "SUCCESS", "人工划分图纸并重新生成候选");
        return markParsing(id);
    }

    public String publicOutputBase(Long id) {
        Map<String, Object> job = findJob(id);
        String source = safe(job.get("sourceFileUrl"));
        return source.substring(0, source.lastIndexOf('/') + 1);
    }

    private void savePointCandidates(Long jobId, Long floorCandidateId, Map<String, Object> sheet, Map<String, Object> job) {
        String buildingCode = safe(job.get("buildingCode"));
        String floorCode = safe(sheet.get("floorCode"));
        for (Map<String, Object> point : list(sheet.get("points"))) {
            String localId = safe(point.get("localId"));
            String type = SERVICE_TYPES.contains(safe(point.get("serviceType"))) ? safe(point.get("serviceType")) : "OTHER";
            String proposed = normalizeCode(buildingCode + "-" + floorCode + "-" + typeCode(type) + "-" + localId);
            String issue = "须确认符号位置及房间；相同编号请合并或分别编号";
            String converterIssue = safe(point.get("issueMessage"));
            if (StringUtils.hasText(converterIssue)) {
                issue = abbreviate(converterIssue, 1000 - issue.length() - 1) + "；" + issue;
            }
            jdbcTemplate.update(
                """
                    insert into cad_info_point_candidates(
                        job_id, floor_candidate_id, room_candidate_id, source_entity_handle,
                        cad_local_id, proposed_code, service_type, x_percent, y_percent,
                        confidence, issue_message, source_sheet_id, source_x, source_y, coordinate_sheet_id
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                jobId, floorCandidateId, null, point.get("handle"), localId, proposed, type,
                point.get("xPercent"), point.get("yPercent"), decimal(point.get("confidence")), issue,
                sheet.get("id"), point.get("sourceX"), point.get("sourceY"), sheet.get("id")
            );
        }
    }

    private java.math.BigDecimal coordinate(Object value) {
        if (value == null) return null;
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "坐标必须是有限数值");
        }
        var result = decimal(value);
        if (result != null && (result.signum() < 0 || result.compareTo(java.math.BigDecimal.valueOf(100)) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "坐标必须在 0 到 100 之间");
        }
        return result;
    }

    @Transactional
    public Map<String, Object> registerSheet(Long id, Map<String, Object> payload, String operator) {
        var job = lockJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能配准");
        if (!java.util.Objects.equals(number(job.get("reviewVersion")), number(payload.get("reviewVersion")))) throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新");
        Long source = number(payload.get("sourceSheetId"));
        Long floorId = number(payload.get("floorCandidateId"));
        var floor = one("select * from cad_floor_candidates where id = ? and job_id = ?", floorId, id);
        Long target = number(floor.get("primary_sheet_id"));
        if (target == null || java.util.Objects.equals(source, target) || count("select count(*) from cad_import_sheets where id = ? and job_id = ? and floor_label = ? and selected = true", source, id, floor.get("detected_label")) != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择同楼层已启用的来源专业图和主图");
        try {
            double[][] anchors = list(payload.get("anchors")).stream().map(row -> new double[]{coordinate(row.get("sourceX")).doubleValue(), coordinate(row.get("sourceY")).doubleValue(), coordinate(row.get("targetX")).doubleValue(), coordinate(row.get("targetY")).doubleValue()}).toArray(double[][]::new);
            var transform = new CadAffineTransform(anchors);
            Map<String, Object> sourceBounds = parseBounds(one(
                "select bounds_json from cad_import_sheets where id = ? and job_id = ?", source, id
            ).get("bounds_json"));
            for (String table : List.of("cad_room_candidates", "cad_info_point_candidates")) {
                for (var row : jdbcTemplate.queryForList("select id, source_x, source_y from " + table + " where floor_candidate_id = ? and source_sheet_id = ? and source_x is not null and source_y is not null", floorId, source)) {
                    double[] sourcePercent = sourcePercent(row, sourceBounds);
                    double[] xy = transform.apply(sourcePercent[0], sourcePercent[1]);
                    jdbcTemplate.update("update " + table + " set x_percent = ?, y_percent = ?, coordinate_sheet_id = ?, confirmed = false where id = ?", xy[0], xy[1], target, row.get("id"));
                }
            }
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage() == null ? "配准控制点不完整" : error.getMessage());
        }
        jdbcTemplate.update("update cad_import_jobs set status = 'NEEDS_REVIEW', review_version = review_version + 1, updated_at = now() where id = ?", id);
        auditService.log(operator, "CAD_SHEET_REGISTER", "CAD_IMPORT_JOB", id, payload, "SUCCESS", "专业图坐标配准，等待确认");
        return detail(id);
    }

    @Transactional
    public Map<String, Object> addCandidate(Long id, Map<String, Object> payload, String operator) {
        var job = lockJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能补录");
        if (!java.util.Objects.equals(number(job.get("reviewVersion")), number(payload.get("reviewVersion")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新");
        }
        Long floorId = number(payload.get("floorCandidateId"));
        var floor = one("select * from cad_floor_candidates where id = ? and job_id = ?", floorId, id);
        String code = required(payload.get("code"), "编号不能为空");
        Object x = coordinate(payload.get("xPercent")), y = coordinate(payload.get("yPercent"));
        if (x == null || y == null || floor.get("primary_sheet_id") == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先选择主图并在图上指定位置");
        }
        if ("ROOM".equals(payload.get("kind"))) {
            if (code.length() > 64) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "房间编号不能超过 64 位");
            jdbcTemplate.update("insert into cad_room_candidates(job_id, floor_candidate_id, source_text, proposed_code, proposed_name, x_percent, y_percent, coordinate_sheet_id) values (?, ?, '人工补录', ?, ?, ?, ?, ?)", id, floorId, code, required(payload.get("name"), "房间名称不能为空"), x, y, floor.get("primary_sheet_id"));
        } else if ("POINT".equals(payload.get("kind"))) {
            if (!INFO_POINT_CODE.matcher(code).matches() || code.length() > 64) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点ID须为 64 位以内字母、数字或短横线");
            jdbcTemplate.update("insert into cad_info_point_candidates(job_id, floor_candidate_id, cad_local_id, proposed_code, x_percent, y_percent, coordinate_sheet_id) values (?, ?, ?, ?, ?, ?, ?)", id, floorId, code, code, x, y, floor.get("primary_sheet_id"));
        } else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "补录类型不合法");
        jdbcTemplate.update("update cad_import_jobs set status = 'NEEDS_REVIEW', review_version = review_version + 1, updated_at = now() where id = ?", id);
        auditService.log(operator, "CAD_CANDIDATE_ADD", "CAD_IMPORT_JOB", id, payload, "SUCCESS", "人工补录候选");
        return detail(id);
    }

    private void updateSheets(Long jobId, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            jdbcTemplate.update(
                "update cad_import_sheets set selected = ?, primary_floor_plan = ?, updated_at = now() where id = ? and job_id = ?",
                bool(row.get("selected")), bool(row.get("primaryFloorPlan")), number(row.get("id")), jobId
            );
        }
    }

    private void updateFloors(Long jobId, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            String action = action(row.get("action"));
            Long candidateId = number(row.get("id"));
            Long previousPrimary = number(one(
                "select primary_sheet_id from cad_floor_candidates where id = ? and job_id = ?", candidateId, jobId
            ).get("primary_sheet_id"));
            Long nextPrimary = number(row.get("primarySheetId"));
            jdbcTemplate.update(
                """
                    update cad_floor_candidates set proposed_name = ?, proposed_floor_no = ?, action = ?,
                        target_floor_id = ?, primary_sheet_id = ?, selected = ?, issue_message = null, updated_at = now()
                    where id = ? and job_id = ?
                    """,
                required(row.get("proposedName"), "楼层名称不能为空"), integerOrNull(row.get("proposedFloorNo")), action,
                number(row.get("targetFloorId")), nextPrimary, bool(row.get("selected")), candidateId, jobId
            );
            if (!java.util.Objects.equals(previousPrimary, nextPrimary) && nextPrimary != null) {
                restoreNativeCoordinates(jobId, candidateId, nextPrimary);
            }
        }
    }

    private void restoreNativeCoordinates(Long jobId, Long floorCandidateId, Long sheetId) {
        Map<String, Object> bounds = parseBounds(one(
            "select bounds_json from cad_import_sheets where id = ? and job_id = ?", sheetId, jobId
        ).get("bounds_json"));
        for (String table : List.of("cad_room_candidates", "cad_info_point_candidates")) {
            for (Map<String, Object> row : jdbcTemplate.queryForList(
                "select id, source_x, source_y from " + table + " where floor_candidate_id = ? and source_sheet_id = ? and source_x is not null and source_y is not null",
                floorCandidateId, sheetId
            )) {
                double[] xy = sourcePercent(row, bounds);
                jdbcTemplate.update(
                    "update " + table + " set x_percent = ?, y_percent = ?, coordinate_sheet_id = ?, confirmed = false where id = ?",
                    xy[0], xy[1], sheetId, row.get("id")
                );
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseBounds(Object value) {
        try {
            return objectMapper.readValue(jsonValue(value), Map.class);
        } catch (JsonProcessingException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "图纸坐标范围损坏，请重新解析");
        }
    }

    private double[] sourcePercent(Map<String, Object> row, Map<String, Object> bounds) {
        double minX = decimal(bounds.get("minX")).doubleValue();
        double minY = decimal(bounds.get("minY")).doubleValue();
        double maxX = decimal(bounds.get("maxX")).doubleValue();
        double maxY = decimal(bounds.get("maxY")).doubleValue();
        if (!(maxX > minX && maxY > minY)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "图纸坐标范围无效，请重新解析");
        }
        double x = (decimal(row.get("source_x")).doubleValue() - minX) / (maxX - minX) * 100;
        double y = (maxY - decimal(row.get("source_y")).doubleValue()) / (maxY - minY) * 100;
        return new double[]{Math.max(0, Math.min(100, x)), Math.max(0, Math.min(100, y))};
    }

    private void updateRooms(Long jobId, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            String action = action(row.get("action"));
            String type = "WIRING".equals(safe(row.get("proposedRoomType"))) ? "WIRING" : "NORMAL";
            jdbcTemplate.update(
                """
                    update cad_room_candidates set proposed_code = ?, proposed_name = ?, proposed_room_type = ?,
                        action = ?, target_room_id = ?, selected = ?, confirmed = ?, x_percent = ?, y_percent = ?, coordinate_sheet_id = ?, updated_at = now()
                    where id = ? and job_id = ?
                    """,
                required(row.get("proposedCode"), "房间编号不能为空"), required(row.get("proposedName"), "房间名称不能为空"),
                type, action, number(row.get("targetRoomId")), bool(row.get("selected")), bool(row.get("confirmed")),
                coordinate(row.get("xPercent")), coordinate(row.get("yPercent")), number(row.get("coordinateSheetId")), number(row.get("id")), jobId
            );
        }
    }

    private void updatePoints(Long jobId, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            String code = required(row.get("proposedCode"), "信息点ID不能为空");
            if (!INFO_POINT_CODE.matcher(code).matches() || code.length() > 64) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点ID仅支持 64 位以内英文字母、数字和短横线");
            }
            String type = safe(row.get("serviceType"));
            if (!SERVICE_TYPES.contains(type)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点类型不合法");
            }
            String pointAction = action(row.get("action"));
            if ("MATCH".equals(pointAction)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前版本不支持把 CAD 点位覆盖关联到已有信息点，请选择新建或跳过");
            }
            jdbcTemplate.update(
                """
                    update cad_info_point_candidates set proposed_code = ?, service_type = ?, room_candidate_id = ?,
                        action = ?, target_info_point_id = ?, selected = ?, confirmed = ?, x_percent = ?, y_percent = ?, coordinate_sheet_id = ?, merged_into_id = ?, updated_at = now()
                    where id = ? and job_id = ?
                    """,
                code, type, number(row.get("roomCandidateId")), pointAction,
                number(row.get("targetInfoPointId")), bool(row.get("selected")), bool(row.get("confirmed")),
                coordinate(row.get("xPercent")), coordinate(row.get("yPercent")), number(row.get("coordinateSheetId")),
                number(row.get("mergedIntoId")), number(row.get("id")), jobId
            );
        }
    }

    private List<String> validatePublishReadiness(Long jobId, Long buildingId) {
        List<String> issues = new ArrayList<>();
        List<Map<String, Object>> floors = jdbcTemplate.queryForList(
            "select * from cad_floor_candidates where job_id = ? and selected = true and action <> 'SKIP'", jobId
        );
        if (floors.isEmpty()) {
            issues.add("至少选择一个楼层");
            return issues;
        }
        var capacity = floorCapacity(jobId, buildingId);
        if (capacity.get("required") > capacity.get("configured")) {
            issues.add("楼栋设置 " + capacity.get("configured") + " 层，发布后将有 " + capacity.get("required") + " 层；请明确调整楼栋层数或跳过多余楼层");
        }
        for (Map<String, Object> floor : floors) {
            Long floorCandidateId = number(floor.get("id"));
            for (String table : List.of("cad_room_candidates", "cad_info_point_candidates")) {
                int unresolved = count("select count(*) from " + table + " where floor_candidate_id = ? and selected = true and action <> 'SKIP' and (confirmed = false or coordinate_sheet_id is distinct from ? or x_percent is null or y_percent is null)", floorCandidateId, floor.get("primary_sheet_id"));
                if (unresolved > 0) {
                    issues.add(floor.get("proposed_name") + " 有 " + unresolved + " 个" + (table.equals("cad_room_candidates") ? "房间" : "信息点") + "未确认或未配准到主图");
                }
            }
            if (count("select count(*) from cad_info_point_candidates p left join cad_info_point_candidates t on t.id = p.merged_into_id where p.floor_candidate_id = ? and p.merged_into_id is not null and (p.id = t.id or p.action <> 'SKIP' or t.floor_candidate_id <> p.floor_candidate_id or t.action <> 'CREATE' or t.selected = false or t.merged_into_id is not null)", floorCandidateId) > 0) {
                issues.add("合并目标必须是同楼层保留的新建点位，合并来源必须跳过");
            }
            Long effectiveFloorId = "MATCH".equals(floor.get("action")) ? number(floor.get("target_floor_id")) : null;
            if (effectiveFloorId != null && count("select count(*) from cad_floor_candidates where job_id = ? and selected = true and action = 'MATCH' and target_floor_id = ?", jobId, effectiveFloorId) > 1) {
                issues.add("多个楼层候选不能同时关联同一个已有楼层");
            }
            if (floor.get("proposed_floor_no") == null || integer(floor.get("proposed_floor_no")) == 0) {
                issues.add(floor.get("proposed_name") + " 缺少有效楼层号（不能为0）");
            }
            if (effectiveFloorId != null && count("select count(*) from floors where id = ? and floor_no = ?", effectiveFloorId, floor.get("proposed_floor_no")) == 0) {
                issues.add(floor.get("proposed_name") + " 的楼层号与关联楼层不一致");
            }
            if ("MATCH".equals(floor.get("action")) && !belongsToBuilding("floors", number(floor.get("target_floor_id")), buildingId)) {
                issues.add(floor.get("proposed_name") + " 未匹配到当前楼栋的有效楼层");
            }
            if (floor.get("proposed_floor_no") != null) {
                int duplicateFloorNo = count(
                    """
                        select count(*) from cad_floor_candidates
                        where job_id = ? and selected = true and action = 'CREATE'
                          and proposed_floor_no = ? and id <> ?
                        """,
                    jobId, floor.get("proposed_floor_no"), floorCandidateId
                );
                if ("CREATE".equals(floor.get("action")) && (duplicateFloorNo > 0 || count(
                    "select count(*) from floors where building_id = ? and floor_no = ?",
                    buildingId, floor.get("proposed_floor_no")
                ) > 0)) {
                    issues.add(floor.get("proposed_name") + " 的楼层号与已有或待创建楼层重复");
                }
            }
            if (floor.get("primary_sheet_id") == null || count(
                """
                    select count(*) from cad_import_sheets sheet
                    where sheet.id = ? and sheet.job_id = ? and sheet.selected = true
                      and sheet.floor_label = ?
                    """,
                floor.get("primary_sheet_id"), jobId, floor.get("detected_label")
            ) == 0) {
                issues.add(floor.get("proposed_name") + " 未选择主户型图");
            }
            int duplicateRoomCodes = count(
                """
                    select count(*) from (
                        select lower(proposed_code) from cad_room_candidates
                        where floor_candidate_id = ? and selected = true and action = 'CREATE'
                        group by lower(proposed_code) having count(*) > 1
                    ) duplicates
                    """,
                floorCandidateId
            );
            if (duplicateRoomCodes > 0) {
                issues.add(floor.get("proposed_name") + " 存在重复的待创建房间编号");
            }
            int unresolvedRooms = count(
                """
                    select count(*) from cad_room_candidates
                    where floor_candidate_id = ? and selected = true and action = 'MATCH' and target_room_id is null
                    """, floorCandidateId
            );
            if (unresolvedRooms > 0) {
                issues.add(floor.get("proposed_name") + " 有 " + unresolvedRooms + " 个房间未匹配");
            }
            List<Map<String, Object>> selectedRooms = jdbcTemplate.queryForList(
                "select id, proposed_code, proposed_name, proposed_room_type, action, target_room_id from cad_room_candidates "
                    + "where floor_candidate_id = ? and selected = true and action <> 'SKIP'",
                floorCandidateId
            );
            for (Map<String, Object> room : selectedRooms) {
                if ("MATCH".equals(room.get("action"))) {
                    if (effectiveFloorId == null || count(
                        "select count(*) from rooms where id = ? and floor_id = ?",
                        room.get("target_room_id"), effectiveFloorId
                    ) == 0) {
                        issues.add(floor.get("proposed_name") + " / " + room.get("proposed_name") + " 未匹配到该楼层的有效房间");
                    } else if (count("select count(*) from rooms where id = ? and wiring_room = ?", room.get("target_room_id"), "WIRING".equals(room.get("proposed_room_type"))) == 0) {
                        issues.add(floor.get("proposed_name") + " / " + room.get("proposed_name") + " 的类型与关联房间不一致");
                    }
                } else if (effectiveFloorId != null && count(
                    "select count(*) from rooms where floor_id = ? and lower(code) = lower(?)",
                    effectiveFloorId, room.get("proposed_code")
                ) > 0) {
                    issues.add(floor.get("proposed_name") + " / 房间编号 " + room.get("proposed_code") + " 已存在");
                }
            }
            int unresolvedPoints = count(
                """
                    select count(*) from cad_info_point_candidates pc
                    left join cad_room_candidates rc on rc.id = pc.room_candidate_id
                    where pc.floor_candidate_id = ? and pc.selected = true and pc.action = 'CREATE'
                      and (pc.room_candidate_id is null or rc.selected = false or rc.action = 'SKIP')
                    """, floorCandidateId
            );
            if (unresolvedPoints > 0) {
                issues.add(floor.get("proposed_name") + " 有 " + unresolvedPoints + " 个信息点未关联房间");
            }
            int crossFloorPoints = count(
                """
                    select count(*) from cad_info_point_candidates pc
                    join cad_room_candidates rc on rc.id = pc.room_candidate_id
                    where pc.floor_candidate_id = ? and pc.selected = true and pc.action = 'CREATE'
                      and rc.floor_candidate_id <> pc.floor_candidate_id
                    """,
                floorCandidateId
            );
            if (crossFloorPoints > 0) {
                issues.add(floor.get("proposed_name") + " 有信息点错误关联到其他楼层房间");
            }
        }
        int duplicateCandidateCodes = count(
            """
                select count(*) from (
                    select proposed_code from cad_info_point_candidates pc
                    where job_id = ? and selected = true and action = 'CREATE'
                      and exists (select 1 from cad_floor_candidates fc where fc.id = pc.floor_candidate_id and fc.selected = true and fc.action <> 'SKIP')
                    group by proposed_code having count(*) > 1
                ) duplicates
                """, jobId
        );
        if (duplicateCandidateCodes > 0) {
            issues.add("存在重复的信息点ID候选");
        }
        int existingCodes = count(
            """
                select count(*) from cad_info_point_candidates pc
                join info_points ip on ip.code = pc.proposed_code
                where pc.job_id = ? and pc.selected = true and pc.action = 'CREATE'
                  and exists (select 1 from cad_floor_candidates fc where fc.id = pc.floor_candidate_id and fc.selected = true and fc.action <> 'SKIP')
                """, jobId
        );
        if (existingCodes > 0) {
            issues.add("有 " + existingCodes + " 个信息点ID已存在，请修改ID或跳过");
        }
        return issues;
    }

    private boolean belongsToBuilding(String table, Long id, Long buildingId) {
        if (id == null || !"floors".equals(table)) {
            return false;
        }
        return count("select count(*) from floors where id = ? and building_id = ?", id, buildingId) == 1;
    }

    private void bind(Long jobId, String candidateType, Long candidateId, String targetType, Long targetId, String handle) {
        jdbcTemplate.update(
            """
                insert into cad_entity_bindings(job_id, candidate_type, candidate_id, target_type, target_id, source_entity_handle)
                values (?, ?, ?, ?, ?, ?)
                on conflict (job_id, candidate_type, candidate_id) do update
                set target_type = excluded.target_type, target_id = excluded.target_id,
                    source_entity_handle = excluded.source_entity_handle
                """,
            jobId, candidateType, candidateId, targetType, targetId, handle
        );
    }

    private String location(Long buildingId, Long floorId, Long roomId) {
        return jdbcTemplate.queryForObject(
            """
                select concat_ws(' / ', b.name, f.name, r.name)
                from buildings b join floors f on f.building_id = b.id join rooms r on r.floor_id = f.id
                where b.id = ? and f.id = ? and r.id = ?
                """, String.class, buildingId, floorId, roomId
        );
    }

    private Map<String, Object> findJob(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select job.id, job.job_no as "jobNo", job.building_id as "buildingId",
                       b.code as "buildingCode", b.name as "buildingName",
                       job.original_file_name as "originalFileName", job.source_file_url as "sourceFileUrl",
                       job.file_size as "fileSize", job.checksum_sha256 as "checksumSha256",
                       job.dxf_version as "dxfVersion", job.drawing_scope as "drawingScope",
                       job.status, job.progress, job.review_version as "reviewVersion", job.summary_json as summary,
                       job.error_message as "errorMessage", job.uploaded_by as "uploadedBy",
                       job.reviewed_by as "reviewedBy", job.reviewed_at as "reviewedAt",
                       job.published_by as "publishedBy", job.published_at as "publishedAt",
                       job.created_at as "createdAt", job.updated_at as "updatedAt"
                from cad_import_jobs job join buildings b on b.id = job.building_id
                where job.id = ?
                """, id
        );
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD 导入任务不存在");
        }
        return rows.get(0);
    }

    private Map<String, Object> lockJob(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select job.id, job.job_no as "jobNo", job.building_id as "buildingId",
                       b.code as "buildingCode", job.checksum_sha256 as "checksumSha256",
                       job.source_file_url as "sourceFileUrl", job.status, job.parse_token as "parseToken", job.review_version as "reviewVersion"
                from cad_import_jobs job join buildings b on b.id = job.building_id
                where job.id = ? for update
                """, id
        );
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD 导入任务不存在");
        }
        return rows.get(0);
    }

    private void validateBuilding(Long buildingId) {
        if (buildingId == null || count("select count(*) from buildings where id = ?", buildingId) == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择系统中已存在的目标楼栋");
        }
    }

    private void validateDxf(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DXF 文件不能为空");
        }
        if (file.getSize() > properties.getMaxFileSizeBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "DXF 文件超过 256 MiB 限制");
        }
        String extension = StringUtils.getFilenameExtension(file.getOriginalFilename());
        String normalized = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        if ("dwg".equals(normalized) && !properties.isEnableDwg()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前仅支持 DXF，DWG 请先另存为 DXF");
        }
        if (!properties.getAllowedExtensions().stream().map(value -> value.toLowerCase(Locale.ROOT)).toList().contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前仅支持 DXF 文件");
        }
        String signature;
        try (InputStream input = file.getInputStream()) {
            signature = new String(input.readNBytes(4096), java.nio.charset.StandardCharsets.UTF_8);
        }
        if (signature.startsWith("AutoCAD Binary DXF")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "暂不支持二进制 DXF，请另存为 ASCII DXF");
        }
        if (!ASCII_DXF_HEADER.matcher(signature).lookingAt()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文件内容不是有效的 DXF");
        }
    }

    private String sha256(MultipartFile file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream input = new DigestInputStream(file.getInputStream(), digest)) {
                input.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private Map<String, Object> one(String sql, Object... args) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, args);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核数据已变化，请刷新后重试");
        }
        return rows.get(0);
    }

    private void requireStatus(Map<String, Object> job, Set<String> allowed, String message) {
        if (!allowed.contains(safe(job.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, message);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(Object value) {
        if (!(value instanceof List<?> values)) {
            return List.of();
        }
        return values.stream().filter(Map.class::isInstance).map(item -> (Map<String, Object>) item).toList();
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private Integer integerOrNull(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private int integer(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private java.math.BigDecimal decimal(Object value) {
        if (value instanceof Number number) {
            return java.math.BigDecimal.valueOf(number.doubleValue());
        }
        return java.math.BigDecimal.ZERO;
    }

    private boolean bool(Object value) {
        return Boolean.TRUE.equals(value);
    }

    private String safe(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String required(Object value, String message) {
        String result = safe(value);
        if (!StringUtils.hasText(result)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return result;
    }

    private String action(Object value) {
        String action = safe(value).toUpperCase(Locale.ROOT);
        if (!ACTIONS.contains(action)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "候选处理方式不合法");
        }
        return action;
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("无法序列化 CAD 任务数据", exception);
        }
    }

    private String jsonValue(Object value) {
        if (value == null) {
            return "{}";
        }
        if (value instanceof String text) {
            return text;
        }
        String databaseValue = String.valueOf(value);
        if (databaseValue.startsWith("{") || databaseValue.startsWith("[")) {
            return databaseValue;
        }
        return json(value);
    }

    private String normalizeCode(String value) {
        String normalized = value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", "-").replaceAll("-+", "-");
        normalized = normalized.replaceAll("^-|-$", "");
        return abbreviate(normalized, 64);
    }

    private String typeCode(String serviceType) {
        return switch (serviceType) {
            case "ACCESS_CONTROL" -> "AC";
            case "SURVEILLANCE" -> "CAM";
            case "VOICE" -> "TEL";
            default -> serviceType;
        };
    }

    private String abbreviate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
