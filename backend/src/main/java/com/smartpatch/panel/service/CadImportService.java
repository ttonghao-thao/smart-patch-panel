package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.model.dto.CadCandidateDeletion;
import com.smartpatch.panel.model.dto.CadRecognitionAdoption;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class CadImportService {

    private static final DateTimeFormatter JOB_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final Pattern ROOM_MEASUREMENT = Pattern.compile(
        "(?:[+±-]?\\d+\\.\\d+|(?:面积\\s*[:：=]?\\s*)?\\d+(?:\\.\\d+)?\\s*(?:㎡|m[²2]|平方米|平米))", Pattern.CASE_INSENSITIVE);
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
    private final CadRecognitionData recognitionData;
    private final CadPlanPublication planPublication;

    @Transactional(rollbackFor = IOException.class)
    public Map<String, Object> create(Long buildingId, MultipartFile file, String operator) throws IOException {
        validateBuilding(buildingId);
        String format = validateDxf(file);
        String jobNo = "CAD-" + JOB_TIME.format(LocalDateTime.now()) + "-"
            + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String checksum = sha256(file);
        String folder = "cad-" + jobNo.toLowerCase(Locale.ROOT) + "-" + UUID.randomUUID();
        removeUploadAfterRollback(folder);
        StoredFile stored = storageService.store(file, folder);
        Long id = jdbcTemplate.queryForObject(
            """
                insert into cad_import_jobs(
                    job_no, building_id, original_file_name, source_file_url, file_size,
                    checksum_sha256, status, progress, uploaded_by, source_format
                ) values (?, ?, ?, ?, ?, ?, 'UPLOADED', 5, ?, ?)
                returning id
                """,
            Long.class,
            jobNo,
            buildingId,
            safe(stored.fileName()),
            stored.url(),
            stored.size(),
            checksum,
            safe(operator), format
        );
        Map<String, Object> result = findJob(id);
        auditService.log(operator, "CAD_IMPORT_UPLOAD", "CAD_IMPORT_JOB", id, result, "SUCCESS", "CAD 原始图纸已上传，等待识别");
        return result;
    }

    private void removeUploadAfterRollback(String folder) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        Path directory = Path.of(storageProperties.getLocalPath()).toAbsolutePath().normalize().resolve(folder);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK || !Files.isDirectory(directory, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    return;
                }
                try {
                    try (var files = Files.newDirectoryStream(directory)) {
                        for (Path file : files) {
                            Files.deleteIfExists(file);
                        }
                    }
                    Files.deleteIfExists(directory);
                } catch (IOException error) {
                    log.warn("CAD 上传回滚后无法移除目录 {}", folder, error);
                }
            }
        });
    }

    @Transactional
    public void deleteRecord(Long id, String operator) {
        var job = lockJob(id);
        if (java.util.Set.of("QUEUED", "PARSING", "PUBLISHING").contains(job.get("status"))
            || count("select count(*) from cad_parse_runs where job_id = ? and status in ('QUEUED','RUNNING')", id) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "任务处理中，请等待完成或取消识别后再删除");
        }
        jdbcTemplate.update("update cad_import_jobs set deleted_at = now(), updated_at = now() where id = ?", id);
        auditService.log(operator, "CAD_IMPORT_DELETE", "CAD_IMPORT_JOB", id,
            Map.of("jobNo", job.get("jobNo"), "status", job.get("status")), "SUCCESS", "已删除图纸识别记录，保留原图和发布成果");
    }

    public List<Map<String, Object>> list(Long buildingId) {
        List<Object> args = new ArrayList<>();
        String where = " where job.deleted_at is null";
        if (buildingId != null) {
            where += " and job.building_id = ?";
            args.add(buildingId);
        }
        return jdbcTemplate.queryForList(
            """
                select job.id, job.job_no as "jobNo", job.building_id as "buildingId",
                       b.name as "buildingName", job.original_file_name as "originalFileName",
                       job.file_size as "fileSize", job.status, job.progress, job.source_format as "sourceFormat",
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
            where job.deleted_at is null and job.id = ? and rule.enabled = true
            order by rule.id
            """,
            jobId
        );
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> detail(Long id) {
        Map<String, Object> result = new LinkedHashMap<>(findJob(id));
        try { result.put("summary", objectMapper.readValue(jsonValue(result.get("summary")), Map.class)); }
        catch (JsonProcessingException error) { throw new IllegalStateException("CAD 摘要格式错误", error); }
        result.put("layers", jdbcTemplate.queryForList(
            """
                select id, layer_name as "layerName", entity_count as "entityCount",
                       entity_types_json::text as "entityTypes", visible, selected, category, classification_evidence as evidence
                from cad_import_layers where job_id = ? order by id
                """, id
        ));
        result.put("sheets", jdbcTemplate.queryForList(
            """
                select id, sheet_key as "sheetKey", sheet_title as "sheetTitle",
                       floor_label as "floorLabel", professional_type as "professionalType",
                       bounds_json as bounds, preview_url as "previewUrl", entity_count as "entityCount",
                       selected, primary_floor_plan as "primaryFloorPlan", confidence, layout_name as layout, plan_sheet as "planSheet",
                       registration_json::text as registration, recognition_metadata::text as metadata, geometry_file is not null as "hasGeometry"
                from cad_import_sheets where job_id = ? order by id
                """, id
        ));
        for (var layer : list(result.get("layers"))) {
            layer.put("entityTypes", recognitionData.object(jsonValue(layer.get("entityTypes"))));
        }
        for (var sheet : list(result.get("sheets"))) {
            sheet.put("previewIssue", recognitionData.previewIssue(safe(sheet.get("previewUrl"))));
            sheet.put("metadata", recognitionData.object(jsonValue(sheet.get("metadata"))));
            if (sheet.get("registration") != null) {
                sheet.put("registration", recognitionData.object(jsonValue(sheet.get("registration"))));
            }
            var bounds = parseBounds(sheet.get("bounds"));
            sheet.put("bounds", bounds);
            sheet.put("scale", DrawingScale.of(bounds, ((Map<?, ?>) result.get("summary")).get("units"),
                sheet.get("layout"), false).describe(((Map<?, ?>) sheet.get("metadata")).get("calibration")));

        }
        List<Map<String, Object>> floors = jdbcTemplate.queryForList(
            """
                select fc.id, (select target_id from cad_entity_bindings b where b.job_id=fc.job_id
                           and b.candidate_type='FLOOR' and b.candidate_id=fc.id) as "publishedFloorId", fc.floor_key as "floorKey", fc.detected_label as "detectedLabel",
                       fc.proposed_name as "proposedName", fc.proposed_floor_no as "proposedFloorNo",
                       fc.floor_type as "floorType", fc.display_order as "displayOrder", fc.action,
                       fc.target_floor_id as "targetFloorId", f.name as "targetFloorName",
                       fc.updated_at::text as "floorVersion", fc.primary_sheet_id as "primarySheetId", fc.selected, fc.confidence, fc.reviewed_mapping as "reviewedMapping",
                       fc.issue_message as "issueMessage"
                from cad_floor_candidates fc
                left join floors f on f.id = fc.target_floor_id
                where fc.job_id = ? order by fc.display_order, fc.id
                """, id
        );
        for (Map<String, Object> floor : floors) {
            Long floorCandidateId = number(floor.get("id"));
            String conflict = CadReviewAssistance.mappingKey(result, floor, floors.size());
            floor.put("mappingConflict", !conflict.isEmpty());
            floor.put("mappingAcknowledged", conflict.equals(floor.remove("reviewedMapping")));
            floor.put("rooms", jdbcTemplate.queryForList(
                """
                    select rc.id, rc.source_text as "sourceText", rc.proposed_code as "proposedCode",
                           rc.proposed_name as "proposedName", rc.proposed_room_type as "proposedRoomType", rc.proposed_classification as "proposedClassification",
                           rc.x_percent as "xPercent", rc.y_percent as "yPercent", rc.action,
                           rc.target_room_id as "targetRoomId", r.name as "targetRoomName",
                           rc.selected, rc.confidence, rc.issue_message as "issueMessage", rc.confirmed,
                           rc.source_sheet_id as "sourceSheetId", rc.coordinate_sheet_id as "coordinateSheetId",
                           rc.source_x as "sourceX", rc.source_y as "sourceY", rc.floor_x as "floorX", rc.floor_y as "floorY",
                           rc.transform_version as "transformVersion", ev.confidence_level as "confidenceLevel",
                           ev.evidence::text as evidence
                    from cad_room_candidates rc
                    left join rooms r on r.id = rc.target_room_id
                    left join cad_candidate_evidence ev on ev.job_id = rc.job_id and ev.candidate_type = 'ROOM' and ev.candidate_id = rc.id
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
                           pc.review_protected as "reviewProtected", pc.merged_into_id as "mergedIntoId", pc.symbol_key as "symbolKey",
                           pc.source_x as "sourceX", pc.source_y as "sourceY", pc.floor_x as "floorX", pc.floor_y as "floorY",
                           pc.transform_version as "transformVersion", ev.confidence_level as "confidenceLevel", ev.evidence::text as evidence
                    from cad_info_point_candidates pc
                    left join cad_candidate_evidence ev on ev.job_id = pc.job_id and ev.candidate_type = 'POINT' and ev.candidate_id = pc.id
                    where pc.floor_candidate_id = ? order by pc.id
                    """, floorCandidateId
            ));
            for (String kind : List.of("rooms", "points")) {
                for (var candidate : list(floor.get(kind))) {
                    if ("rooms".equals(kind) && ROOM_MEASUREMENT.matcher(safe(candidate.get("sourceText"))).matches()) {
                        candidate.put("measurementWarning", "疑似面积或标高，请改名或移出清单");
                    }
                    if (candidate.get("evidence") != null) {
                        candidate.put("evidence", recognitionData.object(safe(candidate.get("evidence"))));
                    }
                }
            }
        }
        if (JOB_REVIEWABLE.contains(result.get("status"))) {
            Map<Long, String> corrections = new LinkedHashMap<>();
            for (var change : floorCodeChanges(id, List.of())) corrections.put(change.pointId(), change.code());
            for (var floor : floors) for (var point : list(floor.get("points"))) {
                String corrected = corrections.get(number(point.get("id")));
                if (corrected != null) point.put("floorAdjustedCode", corrected);
            }
        }
        for (var plan : mapPlans(id)) {
            plan.put("issue", mapIssue(plan));
            if (bool(plan.get("stale"))) plan.put("policy", "KEEP");
            floors.stream().filter(f -> f.get("id").equals(plan.get("id"))).findFirst()
                .ifPresent(f -> f.put("mapPlan", plan));
        }
        result.put("floors", floors);
        result.put("existingPointCodes", "PUBLISHED".equals(result.get("status")) ? List.of() :
            jdbcTemplate.queryForList("""
                select distinct pc.proposed_code from cad_info_point_candidates pc
                join info_points ip on ip.code = pc.proposed_code
                where pc.job_id = ? and not exists (select 1 from cad_entity_bindings b
                    where b.job_id=pc.job_id and b.candidate_type='FLOOR' and b.candidate_id=pc.floor_candidate_id)
                order by pc.proposed_code
                """, String.class, id));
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
        if (!Boolean.TRUE.equals(job.get("earlyReview"))) {
            requireStatus(job, JOB_REVIEWABLE, "当前任务不能进行复核辅助");
        }
        if (!java.util.Objects.equals(number(payload.get("reviewVersion")), number(job.get("reviewVersion")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新后重试");
        }
        Object draftValue = payload.get("draft");
        if (!(draftValue instanceof Map<?, ?> draft)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少复核草稿");
        Set<String> codes = new HashSet<>();
        for (var floor : list(job.get("floors"))) for (var point : list(floor.get("points"))) codes.add(safe(point.get("proposedCode")));
        for (var point : list(draft.get("points"))) codes.add(safe(point.get("proposedCode")));
        if (CadReviewAssistance.spatial(payload)) {
            if ("CONFIRM_FLOOR".equals(payload.get("operation"))) {
                prepareFloorCodes(job, list(draft.get("floors")), number(payload.get("floorCandidateId")), codes);
            }
            Map<Long, CadReviewSpatial> boundaries = new LinkedHashMap<>();
            jdbcTemplate.query("""
                select g.room_candidate_id, g.coordinate_sheet_id, g.geometry::text from cad_room_geometries g
                join cad_room_candidates r on r.id=g.room_candidate_id
                where r.job_id=? and g.geometry is not null and g.coordinate_sheet_id is not null
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    var geometry = recognitionData.object(rs.getString(3));
                    boundaries.put(rs.getLong(1), new CadReviewSpatial(rs.getLong(2), geometry));
                }, id);
            for (var edit : list(draft.get("roomGeometries"))) {
                recognitionData.validateRoomPolygon(edit.get("geometry"));
                Long sheetId = number(edit.get("sheetId"));
                if (sheetId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少边界所在图纸");
                boundaries.put(number(edit.get("id")), new CadReviewSpatial(sheetId, (Map<?, ?>) edit.get("geometry")));
            }
            for (var floor : list(job.get("floors"))) for (var room : list(floor.get("rooms"))) {
                room.put("boundary", boundaries.get(number(room.get("id"))));
            }
        }
        if ("NUMBER_POINTS".equals(payload.get("operation"))) codes.addAll(CadReviewAssistance.numberRange(payload));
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
        return jdbcTemplate.queryForList("""
            select f.id, f.building_id as "buildingId", f.name, f.floor_no as "floorNo",
                m.id as "mapId", m.file_url as "mapUrl", m.version_no as "mapVersion",
                (select count(*) from rooms where floor_id=f.id) as "roomCount",
                (select count(*) from racks r join rooms a on a.id=r.room_id where a.floor_id=f.id) as "rackCount",
                (select count(*) from info_points where floor_id=f.id) as "pointCount"
            from floors f left join lateral (
                select id,file_url,version_no from map_assets where floor_id=f.id and is_active order by id desc limit 1
            ) m on true where f.building_id=? order by f.floor_no,f.id
            """, buildingId);
    }

    // The draft binds the decision to the actual map, including the absence of a map.
    private void saveMapPlans(long jobId, List<Map<String, Object>> floors) {
        for (var floor : floors) {
            if (!"MATCH".equals(floor.get("action"))) continue;
            String policy = safe(floor.get("mapPolicy"));
            if (policy.isBlank()) policy = "KEEP";
            if (!Set.of("KEEP", "UPDATE").contains(policy)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "户型图处理方式无效");
            }
            Long map = number(floor.get("expectedMapId"));
            if ("UPDATE".equals(policy) && map == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "请重新核对待更新的户型图");
            }
            jdbcTemplate.update("""
                update cad_import_jobs set summary_json=jsonb_set(summary_json, '{mapPlans}',
                    coalesce(summary_json->'mapPlans','{}'::jsonb) || jsonb_build_object(?::text, ?::jsonb))
                where id=?
                """, String.valueOf(floor.get("id")), json(Map.of("policy", policy, "mapId", map == null ? 0L : map)), jobId);
        }
    }

    private List<Map<String, Object>> mapPlans(long jobId) {
        return jdbcTemplate.queryForList("""
            select f.id, f.proposed_name as name, m.id as "mapId", m.file_url as "previousUrl",
                s.preview_url as "nextUrl", plan.value->>'policy' as policy,
                coalesce((plan.value->>'mapId')::bigint,0) <> coalesce(m.id,0) as stale,
                coalesce(m.checksum_sha256=j.checksum_sha256 and m.checksum_sha256 <> ''
                    and old.sheet_key=s.sheet_key and old.layout_name is not distinct from s.layout_name
                    and m.bounds_json=s.bounds_json and jsonb_exists_all(s.bounds_json, array['minX','minY','maxX','maxY']),false) as aligned,
                exists(select 1 from floor_plan_markers where floor_id=f.target_floor_id)
                  or exists(select 1 from info_points where floor_id=f.target_floor_id and (x_percent is not null or y_percent is not null))
                  or exists(select 1 from cad_floor_plan_features where floor_id=f.target_floor_id) as positioned
            from cad_floor_candidates f join cad_import_jobs j on j.id=f.job_id
            left join cad_import_sheets s on s.id=f.primary_sheet_id and s.job_id=f.job_id
            left join lateral (select j.summary_json->'mapPlans'->(f.id::text) as value) plan on true
            left join lateral (select * from map_assets where floor_id=f.target_floor_id and is_active order by id desc limit 1) m on true
            left join cad_import_sheets old on old.id=m.source_sheet_id
            where f.job_id=? and f.selected and f.action='MATCH'
                and not exists (select 1 from cad_entity_bindings b where b.job_id=f.job_id
                    and b.candidate_type='FLOOR' and b.candidate_id=f.id)
            """, jobId);
    }

    private String mapIssue(Map<String, Object> plan) {
        if (bool(plan.get("stale"))) return "户型图版本已变化，请刷新并重新保存关联方案";
        if (safe(plan.get("nextUrl")).isBlank()) return "缺少主图预览，请核对来源图纸";
        boolean keeping = plan.get("mapId") != null && !"UPDATE".equals(plan.get("policy"));
        String previousUrl = safe(plan.get("previousUrl"));
        if (keeping && previousUrl.startsWith("/uploads/") && previousUrl.endsWith(".svg")
            && !recognitionData.previewIssue(previousUrl).isBlank()) {
            return "已有底图无效，请核对原图后选择更新户型图";
        }
        if (bool(plan.get("aligned"))) return "";
        if (keeping || bool(plan.get("positioned"))) {
            return "无法证明新旧坐标一致。请核对同源图框，有既有定位时禁止覆盖；无定位时可显式更新";
        }
        return "";
    }

    private List<Map<String, Object>> existingRooms(Long buildingId) {
        return jdbcTemplate.queryForList("select r.id, r.floor_id as \"floorId\", r.code, r.name, case when r.wiring_room then 'WIRING' else 'NORMAL' end as \"candidateRoomType\" from rooms r join floors f on f.id = r.floor_id where f.building_id = ? order by f.floor_no, r.id", buildingId);
    }

    // Bindings are created in the ledger transaction, so a rollback leaves the floor editable.
    private List<Long> pendingFloors(long jobId) {
        return jdbcTemplate.queryForList("""
            select f.id from cad_floor_candidates f where f.job_id=? and f.selected and f.action<>'SKIP'
              and not exists (select 1 from cad_entity_bindings b where b.job_id=f.job_id
                  and b.candidate_type='FLOOR' and b.candidate_id=f.id)
            order by f.display_order,f.id
            """, Long.class, jobId);
    }

    boolean partiallyPublished(long jobId) {
        return count("select count(*) from cad_entity_bindings where job_id=? and candidate_type='FLOOR'", jobId) > 0;
    }

    private void requireEditable(long jobId, String kind, List<Long> candidates) {
        if (candidates.isEmpty()) return;
        String source = switch (kind) {
            case "ROOM" -> "cad_room_candidates c on c.floor_candidate_id=b.candidate_id";
            case "POINT" -> "cad_info_point_candidates c on c.floor_candidate_id=b.candidate_id";
            case "SHEET" -> "cad_floor_candidates f on f.id=b.candidate_id join cad_import_sheets c on c.job_id=f.job_id and c.floor_label=f.detected_label";
            case "FLOOR" -> "cad_floor_candidates c on c.id=b.candidate_id";
            default -> throw new IllegalArgumentException(kind);
        };
        if (count("select count(*) from cad_entity_bindings b join " + source
            + " where b.job_id=? and b.candidate_type='FLOOR' and c.id=any(?::bigint[])",
            jobId, candidates.toArray(Long[]::new)) > 0) {
            throw CadRecognitionData.conflict("该楼层已更新到台账，不能继续修改");
        }
    }

    private List<Long> publicationScope(long jobId, Long floorId) {
        var pending = pendingFloors(jobId);
        if (floorId == null) {
            if (partiallyPublished(jobId)) throw CadRecognitionData.conflict("已有楼层更新，请逐层确认剩余楼层");
            return pending;
        }
        if (!pending.contains(floorId)) throw CadRecognitionData.conflict("楼层已更新、已跳过或不属于本任务，请刷新");
        return List.of(floorId);
    }

    private Map<String, Integer> floorCapacity(Long jobId, Long buildingId) {
        return floorCapacity(jobId, buildingId, pendingFloors(jobId));
    }

    private Map<String, Integer> floorCapacity(Long jobId, Long buildingId, List<Long> scope) {
        int configured = count("select floor_count from buildings where id = ?", buildingId);
        int existing = count("select count(*) from floors where building_id = ?", buildingId);
        int creating = count("select count(*) from cad_floor_candidates where job_id = ? and id=any(?::bigint[]) and action='CREATE'", jobId, scope.toArray(Long[]::new));
        return Map.of("configured", configured, "existing", existing, "creating", creating, "required", existing + creating);
    }

    @Transactional
    public Map<String, Object> review(Long id, Map<String, Object> payload, String operator) {
        Map<String, Object> job = lockJob(id);
        boolean early = Set.of("PARSING", "FAILED", "CANCELLED").contains(job.get("status")) && job.get("resultToken") != null
            && job.get("resultToken").equals(job.get("parseToken"));
        if (!early) requireStatus(job, JOB_REVIEWABLE, "当前任务状态不能复核");
        if (early) {
            var floors = list(payload.get("floors"));
            if (floors.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "请等待楼层识别完成");
            for (var floor : floors) {
                if (count("select count(*) from cad_floor_candidates where job_id=? and id=? and updated_at::text=?",
                    id, number(floor.get("id")), safe(floor.get("floorVersion"))) != 1) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "楼层复核版本已变化，请刷新");
                }
            }
        }
        if (!java.util.Objects.equals(number(payload.get("reviewVersion")), number(job.get("reviewVersion")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "其他用户已更新复核，请刷新后再保存");
        }
        if (partiallyPublished(id)) {
            for (String key : List.of("floors", "rooms", "roomGeometries", "points", "sheets")) {
                String kind = switch (key) {
                    case "floors" -> "FLOOR";
                    case "points" -> "POINT";
                    case "sheets" -> "SHEET";
                    default -> "ROOM";
                };
                requireEditable(id, kind, list(payload.get(key)).stream().map(row -> number(row.get("id"))).toList());
            }
        }
        updateSheets(id, list(payload.get("sheets")));
        updateRooms(id, list(payload.get("rooms")));
        updatePoints(id, list(payload.get("points")));
        var changes = floorCodeChanges(id, list(payload.get("floors")));
        if (!changes.isEmpty()) jdbcTemplate.batchUpdate(
            "update cad_info_point_candidates set proposed_code=?, updated_at=now() where id=?",
            changes.stream().map(change -> new Object[]{change.code(), change.pointId()}).toList());
        updateFloors(id, list(payload.get("floors")));
        saveMapPlans(id, list(payload.get("floors")));
        for (var row : list(payload.get("floors"))) {
            if (Boolean.FALSE.equals(row.get("mappingAcknowledged"))) {
                jdbcTemplate.update("update cad_floor_candidates set reviewed_mapping=null where id=? and job_id=? and reviewed_mapping is not null",
                    number(row.get("id")), id);
            } else if (Boolean.TRUE.equals(row.get("mappingAcknowledged"))) {
                var mapping = mappingEvidence(id, number(row.get("id")));
                jdbcTemplate.update("update cad_floor_candidates set reviewed_mapping=? where id=? and job_id=?",
                    mappingSignature(mapping), number(row.get("id")), id);
            }
        }
        planPublication.review(id, payload.get("decisions"));
        // Soft exclusions share the draft transaction, including edits made outside the list.
        var blocked = jdbcTemplate.queryForList("""
            select r.proposed_name from cad_room_candidates r
            join cad_import_sheets s on s.job_id=r.job_id
            join cad_cabinet_candidates c on c.sheet_id=s.id and c.decision->>'action'='CREATE'
                and c.decision->>'roomCandidateId'=r.id::text
            where r.job_id=? and (not r.selected or r.action='SKIP')
            """, String.class, id);
        if (!blocked.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,
            "请先解除新建机柜对房间的依赖：" + String.join("、", blocked));
        jdbcTemplate.update("""
            update cad_info_point_candidates p set room_candidate_id=null, confirmed=false,
                review_protected=true, updated_at=now()
            from cad_room_candidates r where p.job_id=? and p.room_candidate_id=r.id and r.job_id=p.job_id
                and (not r.selected or r.action='SKIP')
            """, id);
        saveRoomGeometries(id, list(payload.get("roomGeometries")));
        projectWorkingCoordinates(id, number(job.get("reviewVersion")) + 1);
        synchronizeWorkingCoordinates(id, number(job.get("reviewVersion")) + 1);
        List<String> issues = validatePublishReadiness(id, number(job.get("buildingId")));
        String status = early ? safe(job.get("status")) : issues.isEmpty() ? "READY_TO_PUBLISH" : "NEEDS_REVIEW";
        jdbcTemplate.update(
            "update cad_import_jobs set status = ?, progress = ?, reviewed_by = ?, reviewed_at = now(), review_version = review_version + 1, "
                + "summary_json = jsonb_set(summary_json, '{reviewIssues}', ?::jsonb, true), updated_at = now() where id = ?",
            status, early ? integer(job.get("progress")) : issues.isEmpty() ? 80 : 70, safe(operator), json(issues), id
        );
        Map<String, Object> result = detail(id);
        auditService.log(operator, "CAD_IMPORT_REVIEW", "CAD_IMPORT_JOB", id,
            Map.of("status", status, "issues", issues, "confirmation", confirmationSummary(result, payload.get("confirmation"))),
            "SUCCESS", "CAD 识别候选已复核");
        return result;
    }

    private Map<String, Object> confirmationSummary(Map<String, Object> job, Object value) {
        if (value == null) return Map.of();
        if (!(value instanceof Map<?, ?> scope) || number(scope.get("floorId")) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "确认范围无效");
        }
        var floor = list(job.get("floors")).stream()
            .filter(f -> number(scope.get("floorId")).equals(number(f.get("id")))).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "楼层已变化"));
        Map<String, Object> summary = new LinkedHashMap<>();
        if (floor.get("publishedFloorId") != null) throw CadRecognitionData.conflict("该楼层已更新到台账");
        summary.put("floorId", floor.get("id"));
        Set<String> codes = new HashSet<>(), duplicates = new HashSet<>();
        if (job.get("existingPointCodes") instanceof List<?> existing) {
            existing.forEach(code -> codes.add(safe(code)));
        }
        for (var included : list(job.get("floors"))) {
            if (!bool(included.get("selected")) || "SKIP".equals(included.get("action"))) continue;
            for (var point : list(included.get("points"))) {
                String code = safe(point.get("proposedCode"));
                if (bool(point.get("selected")) && "CREATE".equals(point.get("action")) && !codes.add(code)) duplicates.add(code);
            }
        }
        Long assignment = number(scope.get("roomCandidateId"));
        if (assignment != null) {
            if (!bool(floor.get("selected")) || "SKIP".equals(floor.get("action"))
                || (bool(floor.get("mappingConflict")) && !bool(floor.get("mappingAcknowledged")))
                || list(floor.get("rooms")).stream().noneMatch(room -> assignment.equals(number(room.get("id")))
                    && bool(room.get("selected")) && !"SKIP".equals(room.get("action")))) {
                throw CadRecognitionData.conflict("请核对目标楼层和房间");
            }
            summary.put("roomCandidateId", assignment);
        }
        int total = 0, risks = 0;
        for (String kind : List.of("rooms", "points")) {
            if (!(scope.get(kind) instanceof List<?> ids)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少确认对象");
            }
            Set<Long> remaining = new HashSet<>();
            for (Object item : ids) {
                if (!(item instanceof Number n) || n.doubleValue() != n.longValue() || !remaining.add(n.longValue())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "确认对象无效或重复");
                }
            }
            for (var row : list(floor.get(kind))) {
                if (!bool(row.get("selected")) || "SKIP".equals(row.get("action")) || !bool(row.get("confirmed"))
                    || !remaining.remove(number(row.get("id")))) continue;
                if (assignment != null && (!"points".equals(kind) || !"CREATE".equals(row.get("action"))
                    || row.get("mergedIntoId") != null || !assignment.equals(number(row.get("roomCandidateId"))))) {
                    throw CadRecognitionData.conflict("分配范围或房间已变化，请重新选择");
                }
                total++;
                if (!safe(row.get("issueMessage")).isBlank() || "LOW".equals(row.get("confidenceLevel"))
                    || safe(row.get("proposedCode")).isBlank() || "待命名空间".equals(row.get("proposedName"))
                    || row.get("xPercent") == null || row.get("yPercent") == null
                    || "points".equals(kind) && (row.get("roomCandidateId") == null || duplicates.contains(row.get("proposedCode")))
                    || !Objects.equals(row.get("coordinateSheetId"), floor.get("primarySheetId"))) risks++;
            }
            if (!remaining.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "确认对象不在本层、已删除或坐标已变化，请先保存草稿再确认");
            summary.put(kind, ids.size());
        }
        if (total == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效候选");
        summary.put("risks", risks);
        return summary;
    }

    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> publish(Long id, Long reviewVersion, String operator, Map<String, Object> credentials) {
        return publish(id, reviewVersion, operator, credentials, null);
    }

    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> publish(Long id, Long reviewVersion, String operator, Map<String, Object> credentials, Long floorCandidateId) {
        Map<String, Object> job = lockJob(id);
        if (!java.util.Objects.equals(number(job.get("reviewVersion")), reviewVersion)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新后确认发布");
        }
        requireStatus(job, floorCandidateId == null ? Set.of("READY_TO_PUBLISH") : JOB_REVIEWABLE, "当前任务不能更新台账");
        var scope = publicationScope(id, floorCandidateId);
        Long[] ids = scope.toArray(Long[]::new);
        Long buildingId = number(job.get("buildingId"));
        jdbcTemplate.queryForList("select id from buildings where id = ? for update", buildingId);
        jdbcTemplate.queryForList("""
            select id from floors where building_id=? and id in (
                select target_floor_id from cad_floor_candidates where job_id=? and id=any(?::bigint[]) and action='MATCH'
            ) order by id for update
            """, buildingId, id, ids);
        jdbcTemplate.queryForList("""
            select id from map_assets where floor_id in (
                select target_floor_id from cad_floor_candidates where job_id=? and id=any(?::bigint[]) and action='MATCH'
            ) order by id for update
            """, id, ids);
        List<String> issues = validatePublishReadiness(id, buildingId, scope);
        var plans = mapPlans(id);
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
                where job_id = ? and id=any(?::bigint[])
                order by display_order, id
                """, id, ids
        );
        for (Map<String, Object> floor : floors) {
            Long candidateId = number(floor.get("id"));
            Long floorId = number(floor.get("target_floor_id"));
            if ("CREATE".equals(floor.get("action"))) {
                floorId = jdbcTemplate.queryForObject(
                    "insert into floors(building_id, name, floor_no, remark) values (?, ?, ?, ?) returning id",
                    Long.class, buildingId, floor.get("proposed_name"), floor.get("proposed_floor_no"),
                    "由 " + job.get("jobNo") + " CAD 识别发布创建"
                );
                floorsCreated++;
            }
            floorBindings.put(candidateId, floorId);
            bind(id, "FLOOR", candidateId, "FLOOR", floorId, null);
            Long sheetId = number(floor.get("primary_sheet_id"));
            boolean keep = plans.stream().anyMatch(plan -> candidateId.equals(plan.get("id"))
                && plan.get("mapId") != null && !"UPDATE".equals(plan.get("policy")));
            if (sheetId != null && !keep) {
                Map<String, Object> sheet = one(
                    """
                    select s.preview_url, s.sheet_title, s.bounds_json,
                        jsonb_strip_nulls(jsonb_build_object('originalUnit', j.summary_json->>'units',
                            'layout', s.layout_name, 'calibration', s.recognition_metadata->'calibration'))::text as scale
                    from cad_import_sheets s join cad_import_jobs j on j.id=s.job_id where s.id=? and j.id=?
                    """,
                    sheetId, id
                );
                if (StringUtils.hasText((String) sheet.get("preview_url"))) {
                    int version = count("select coalesce(max(version_no), 0) + 1 from map_assets where floor_id = ?", floorId);
                    jdbcTemplate.update(
                        "update map_assets set is_active = false, updated_at = now() where floor_id = ? and is_active",
                        floorId
                    );
                    Long newMap = jdbcTemplate.queryForObject(
                        """
                            insert into map_assets(
                                floor_id, file_name, file_url, content_type, file_size,
                                asset_type, source_type, source_job_id, source_sheet_id,
                                version_no, is_active, bounds_json, render_url, checksum_sha256, scale_json
                            ) values (?, ?, ?, 'image/svg+xml', 0, 'CAD_SVG', 'CAD_IMPORT', ?, ?, ?, true, ?::jsonb, ?, ?, ?::jsonb) returning id
                            """,
                        Long.class, floorId, safe(sheet.get("sheet_title")) + ".svg", sheet.get("preview_url"), id, sheetId,
                        version, jsonValue(sheet.get("bounds_json")), sheet.get("preview_url"), job.get("checksumSha256"), sheet.get("scale")
                    );
                    // Only move references to the active version checked by the publication plan.
                    for (var plan : plans) {
                        if (candidateId.equals(plan.get("id")) && plan.get("mapId") != null) {
                            jdbcTemplate.update("""
                                update info_points set map_asset_id=?, updated_at=now()
                                where floor_id=? and map_asset_id=?
                                """, newMap, floorId, plan.get("mapId"));
                        }
                    }
                    mapsCreated++;
                }
            }
        }

        List<Map<String, Object>> rooms = jdbcTemplate.queryForList(
            """
                select rc.*, fc.action as floor_action
                from cad_room_candidates rc
                join cad_floor_candidates fc on fc.id = rc.floor_candidate_id
                where rc.job_id = ? and rc.selected and rc.confirmed and rc.action <> 'SKIP'
                  and fc.id=any(?::bigint[])
                order by rc.id
                """, id, ids
        );
        for (Map<String, Object> room : rooms) {
            Long candidateId = number(room.get("id"));
            Long floorId = floorBindings.get(number(room.get("floor_candidate_id")));
            Long roomId = number(room.get("target_room_id"));
            if ("CREATE".equals(room.get("action"))) {
                boolean wiring = "WIRING".equals(room.get("proposed_room_type"));
                roomId = jdbcTemplate.queryForObject(
                    """
                        insert into rooms(floor_id, code, name, room_type, normal_room, wiring_room, remark, classification_code)
                        values (?, ?, ?, ?, ?, ?, ?, ?) returning id
                        """,
                    Long.class, floorId, room.get("proposed_code"), room.get("proposed_name"),
                    wiring ? "WIRING_ROOM" : "NORMAL_ROOM", !wiring, wiring,
                    "由 " + job.get("jobNo") + " CAD 识别发布创建", room.get("proposed_classification")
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
            planPublication.roomGeometry(id, candidateId, floorId, roomId);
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
                where pc.job_id = ? and pc.selected and pc.confirmed and pc.action = 'CREATE'
                  and fc.id=any(?::bigint[])
                order by pc.id
                """, id, ids
        );
        for (Map<String, Object> point : points) {
            Long floorId = floorBindings.get(number(point.get("floor_candidate_id")));
            Long roomId = roomBindings.get(number(point.get("room_candidate_id")));
            Long mapAssetId = jdbcTemplate.query(
                "select id from map_assets where floor_id = ? and is_active = true order by id desc limit 1",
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
                point.get("service_type"), point.get("x_percent"), point.get("y_percent"),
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
            where p.job_id = ? and p.action = 'SKIP' and p.floor_candidate_id=any(?::bigint[])
            on conflict do nothing
            """, id, ids);
        boolean complete = pendingFloors(id).isEmpty();

        Map<String, Object> resultSummary = Map.of(
            "floorIds", floorBindings.values(),
            "floorsCreated", floorsCreated,
            "roomsCreated", roomsCreated,
            "infoPointsCreated", pointsCreated,
            "mapsCreated", mapsCreated,
            "changes", planPublication.preview(id, floorCandidateId),
            "planningFeatures", planPublication.publish(id, floorBindings, roomBindings, credentials, complete)
        );
        jdbcTemplate.update(
            "update cad_publish_batches set status = 'PUBLISHED', result_json = ?::jsonb, updated_at = now() where id = ?",
            json(resultSummary), batchId
        );
        if (!complete) {
            var remaining = validatePublishReadiness(id, buildingId);
            jdbcTemplate.update("""
                update cad_import_jobs set status=?, progress=?, review_version=review_version+1,
                    summary_json=summary_json || ?::jsonb, updated_at=now() where id=?
                """, remaining.isEmpty() ? "READY_TO_PUBLISH" : "NEEDS_REVIEW", remaining.isEmpty() ? 80 : 70,
                json(Map.of("publishResult", resultSummary, "reviewIssues", remaining)), id);
        } else {
            jdbcTemplate.update("""
                update cad_import_jobs set status = 'PUBLISHED', progress = 100, review_version=review_version+1,
                    published_by = ?, published_at = now(), error_message = null,
                    summary_json = summary_json || ?::jsonb, updated_at = now()
                where id = ?
                """, safe(operator), json(Map.of("publishResult", resultSummary, "reviewIssues", List.of())), id);
        }
        auditService.log(operator, "CAD_IMPORT_PUBLISH", "CAD_IMPORT_JOB", id, resultSummary,
            "SUCCESS", "DXF 识别成果已发布到楼栋资源台账");
        return detail(id);
    }

    @Transactional
    public void saveParseResult(Long id, String token, Map<String, Object> parsed) {
        Map<String, Object> job = lockJob(id);
        if (!"PARSING".equals(job.get("status")) || !token.equals(job.get("parseToken"))) {
            return;
        }
        boolean staged = token.equals(job.get("resultToken"));
        if (!staged && Boolean.TRUE.equals(jdbcTemplate.queryForObject(
            "select exists(select 1 from cad_import_sheets where job_id = ?)", Boolean.class, id))) {
            parsed.put("reparseDiff", fullRecognitionDiff(id, parsed));
            setReviewStatusAfterPreview(id, number(job.get("buildingId")));
            return;
        }
        jdbcTemplate.update("delete from cad_import_layers where job_id = ?", id);
        jdbcTemplate.update("delete from cad_symbol_mappings where job_id = ?", id);
        for (Map<String, Object> layer : list(parsed.get("layers"))) {
            jdbcTemplate.update("""
                insert into cad_import_layers(job_id, layer_name, entity_count, entity_types_json,
                    category, classification_evidence, visible, selected)
                    values (?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                """, id, layer.get("name"), integer(layer.get("entityCount")), json(layer.get("entityTypes")),
                layer.get("category"), layer.get("evidence"), bool(layer.get("visible")), bool(layer.get("selected")));
        }
        List<Map<String, Object>> sheets = list(parsed.get("sheets"));
        if (staged) {
            Set<String> stored = new HashSet<>(jdbcTemplate.queryForList(
                "select sheet_key from cad_import_sheets where job_id=?", String.class, id));
            if (!sheets.stream().map(row -> safe(row.get("key"))).toList().containsAll(stored)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "已暂存图框与最终成果不一致");
            }
            sheets = sheets.stream().filter(row -> !stored.contains(row.get("key"))).toList();
        }
        appendSheets(id, job, sheets);
        for (Map<String, Object> mapping : list(parsed.get("symbolMappings"))) {
            jdbcTemplate.update("""
                insert into cad_symbol_mappings(job_id, source_pattern, service_type) values (?, ?, ?) on conflict do nothing
                """, id, mapping.get("sourcePattern"), mapping.get("serviceType"));
        }
        int roomCount = count("select count(*) from cad_room_candidates where job_id = ?", id);
        int pointCount = count("select count(*) from cad_info_point_candidates where job_id = ?", id);
        if (parsed.containsKey("recognitionRegions")) {
            jdbcTemplate.update("update cad_import_jobs set manual_regions = ?::jsonb where id = ?",
                json(parsed.get("recognitionRegions")), id);
        }
        jdbcTemplate.update("""
            update cad_import_jobs set status = 'NEEDS_REVIEW', progress = 65, dxf_version = ?, source_format = ?,
                v2_result_token = ?::uuid, summary_json = (summary_json - 'staging') || ?::jsonb, error_message = null,
                updated_at = now() where id = ?
            """, parsed.get("dxfVersion"), parsed.get("sourceFormat"), token, json(Map.of(
                "floorCandidates", count("select count(*) from cad_floor_candidates where job_id=?", id), "roomCandidates", roomCount, "infoPointCandidates", pointCount,
                "units", safe(parsed.get("units")), "recognition", parsed.getOrDefault("summary", Map.of()),
                "engineVersion", parsed.getOrDefault("engineVersion", "2.0.0")
            )), id);
        if (staged) setReviewStatusAfterPreview(id, number(job.get("buildingId")));
    }

    /** Only an initial run may append complete, registered floors. A retry always takes the diff path. */
    @Transactional
    public void stageFloor(long id, String token, Map<String, Object> parsed) {
        var job = lockJob(id);
        if (!"PARSING".equals(job.get("status")) || !token.equals(job.get("parseToken"))
            || !token.equals(parsed.get("parseToken")) || job.get("resultToken") != null && !token.equals(job.get("resultToken"))) return;
        if (count("select count(*) from cad_parse_runs where job_id=? and parse_token=?::uuid and status='RUNNING' and not cancel_requested",
            id, token) != 1) return;
        var sheets = list(parsed.get("sheets"));
        var main = sheets.stream().filter(row -> bool(row.get("primary")) && bool(row.get("isPlan"))).toList();
        if (main.size() != 1) return;
        String key = safe(main.get(0).get("floorKey"));
        if (key.isBlank() || sheets.stream().anyMatch(row -> !key.equals(row.get("floorKey")))
            || count("select count(*) from cad_floor_candidates where job_id=? and floor_key=?", id, key) > 0) return;
        if (job.get("resultToken") == null && count("select count(*) from cad_import_sheets where job_id=?", id) > 0) return;
        appendSheets(id, job, sheets);
        jdbcTemplate.update("""
            update cad_import_jobs set v2_result_token=?::uuid, summary_json=summary_json || ?::jsonb, updated_at=now()
            where id=?
            """, token, json(Map.of("staging", true, "units", safe(parsed.get("units")))), id);
    }

    private void appendSheets(long id, Map<String, Object> job, List<Map<String, Object>> sheets) {
        if (sheets.isEmpty()) return;
        Map<String, Long> sheetIds = new LinkedHashMap<>();
        Map<String, Long> floorIds = new LinkedHashMap<>();
        Map<String, Long> primarySheetIds = new LinkedHashMap<>();
        for (Map<String, Object> sheet : sheets) {
            String sheetKey = safe(sheet.get("key"));
            String floorKey = safe(sheet.get("floorKey"));
            boolean isPlan = !Boolean.FALSE.equals(sheet.get("isPlan"));
            Long sheetId = insertRecognizedSheet(id, sheet, isPlan);
            sheetIds.put(sheetKey, sheetId);
            sheet.put("id", sheetId);
            if (!isPlan) {
                continue;
            }
            if (bool(sheet.get("primary"))) {
                primarySheetIds.put(floorKey, sheetId);
            } else {
                primarySheetIds.putIfAbsent(floorKey, sheetId);
            }
            floorIds.computeIfAbsent(floorKey, key -> jdbcTemplate.queryForObject("""
                insert into cad_floor_candidates(job_id, floor_key, detected_label, proposed_name, proposed_floor_no, display_order)
                    values (?, ?, ?, ?, ?, ?) returning id
                """, Long.class, id, key, sheet.get("floorLabel"), sheet.get("floorName"),
                integerOrNull(sheet.get("floorNo")), integer(sheet.get("displayOrder"))));
        }
        floorIds.forEach((key, floorId) -> jdbcTemplate.update(
            "update cad_floor_candidates set primary_sheet_id = ? where id = ?", primarySheetIds.get(key), floorId));
        for (var sheet : sheets) {
            Long sheetId = number(sheet.get("id"));
            Long floorId = floorIds.get(safe(sheet.get("floorKey")));
            if (floorId != null && !Boolean.FALSE.equals(sheet.get("isPlan"))) {
                storeSheetCandidates(id, floorId, sheetId, sheet, job, sheetIds, false);
            }
            recognitionData.storeExtras(sheetId, sheet);
        }
        // Fresh imports only. Never redirect an edited draft. Require a unique
        // co-located name on the registered primary sheet, not just equal text.
        jdbcTemplate.update("""
            with matches as (
                select r.id, min(m.id) as main_id
                from cad_room_candidates r join cad_floor_candidates f on f.id = r.floor_candidate_id
                join cad_room_candidates m on m.floor_candidate_id = f.id and m.source_sheet_id = f.primary_sheet_id
                    and m.source_text = r.source_text and m.selected
                    and abs(m.x_percent-r.x_percent) < 0.05 and abs(m.y_percent-r.y_percent) < 0.05
                where r.job_id = ? and r.floor_candidate_id in (select jsonb_array_elements_text(?::jsonb)::bigint) and r.source_sheet_id <> f.primary_sheet_id
                    and r.coordinate_sheet_id = f.primary_sheet_id and trim(r.source_text) <> ''
                group by r.id having count(*) = 1
            ), duplicates as (
                update cad_room_candidates r set selected=false, action='SKIP'
                from matches x where r.id=x.id returning r.id, x.main_id
            )
            update cad_info_point_candidates p set room_candidate_id=d.main_id
            from duplicates d where p.room_candidate_id=d.id and p.job_id=?
            """, id, json(floorIds.values()), id);
    }

    private Long insertRecognizedSheet(long id, Map<String, Object> sheet, boolean isPlan) {
        String sheetKey = safe(sheet.get("key"));
        Map<String, Object> metadata = new LinkedHashMap<>();
        for (String field : List.of("sheetEvidence", "viewportHandle", "floorRange", "topology")) {
            if (sheet.get(field) != null) {
                metadata.put(field, sheet.get(field));
            }
        }
        return jdbcTemplate.queryForObject("""
            insert into cad_import_sheets(job_id, sheet_key, sheet_title, floor_label, professional_type,
                bounds_json, preview_url, entity_count, selected, primary_floor_plan, layout_name,
                plan_sheet, recognition_metadata, registration_json, geometry_file)
                values (?, ?, ?, ?, ?, ?::jsonb, ?, ?, true, ?, ?, ?, ?::jsonb, ?::jsonb, ?) returning id
            """, Long.class, id, sheetKey, sheet.get("title"), sheet.get("floorLabel"),
            safe(sheet.get("professionalType")), json(sheet.get("bounds")), sheet.get("previewUrl"),
            integer(sheet.get("entityCount")), bool(sheet.get("primary")), sheet.get("layout"), isPlan,
            json(metadata), sheet.get("registration") == null ? null : json(sheet.get("registration")), sheet.get("geometryFileName"));
    }

    Map<String, Object> repairableSheet(long jobId, long sheetId) {
        var rows = jdbcTemplate.queryForList("""
            select s.sheet_key, s.preview_url, s.layout_name, s.bounds_json, s.floor_label
            from cad_import_sheets s
            where s.id=? and s.job_id=? and s.sheet_key is not null
              and exists (select 1 from cad_floor_candidates f where f.job_id=s.job_id and f.detected_label=s.floor_label)
              and not exists (select 1 from cad_floor_candidates f join cad_entity_bindings b
                on b.job_id=f.job_id and b.candidate_type='FLOOR' and b.candidate_id=f.id
                where f.job_id=s.job_id and (f.detected_label=s.floor_label or f.primary_sheet_id=s.id))
            """, sheetId, jobId);
        if (rows.size() != 1 || recognitionData.previewIssue(safe(rows.get(0).get("preview_url"))).isBlank()) {
            throw CadRecognitionData.conflict("仅可修复本任务未入账楼层的异常底图");
        }
        return rows.get(0);
    }

    void repairPreview(long id, long sheetId, Map<String, Object> parsed) {
        var previous = repairableSheet(id, sheetId);
        var matches = list(parsed.get("sheets")).stream()
            .filter(s -> previous.get("sheet_key").equals(s.get("key"))
                && java.util.Objects.equals(previous.get("layout_name"), s.get("layout"))
                && previous.get("floor_label").equals(s.get("floorLabel"))).toList();
        if (matches.size() != 1) throw CadRecognitionData.conflict("未找到相同图框，已保留原复核内容");
        var sheet = matches.get(0);
        String url = safe(sheet.get("previewUrl"));
        String issue = recognitionData.previewIssue(url);
        if (!issue.isBlank()) throw CadRecognitionData.conflict(issue + "，原复核内容已保留");
        int updated = jdbcTemplate.update("""
            update cad_import_sheets set preview_url=? where job_id=? and id=? and bounds_json=?::jsonb
              and jsonb_exists_all(bounds_json,array['minX','minY','maxX','maxY'])
            """, url, id, sheetId, json(sheet.get("bounds")));
        if (updated != 1) throw CadRecognitionData.conflict("图框范围发生变化，已保留原复核内容");
        // Preserve the candidate identity and every human decision. Attach only
        // newly recovered source evidence for exactly the same label.
        for (var room : list(sheet.get("rooms"))) {
            if (room.get("evidence") instanceof Map<?, ?> evidence && evidence.get("areaAnnotation") != null) {
                jdbcTemplate.update("""
                    update cad_candidate_evidence e set evidence=jsonb_set(e.evidence,'{evidence,areaAnnotation}',?::jsonb)
                    from cad_room_candidates r where r.job_id=? and r.source_sheet_id=? and r.engine_key=?
                      and r.source_entity_handle=? and r.source_text=? and e.job_id=r.job_id
                      and e.candidate_type='ROOM' and e.candidate_id=r.id and e.evidence#>'{evidence,areaAnnotation}' is null
                    """, json(evidence.get("areaAnnotation")), id, sheetId, room.get("key"), room.get("handle"), room.get("text"));
            }
        }
        // Only replace automatic defaults. Reviewer and profile choices survive.
        if ("DWG".equals(parsed.get("sourceFormat")) && count(
            "select count(*) from cad_import_layers where job_id=? and visible", id) == 0) {
            for (var layer : list(parsed.get("layers"))) {
                jdbcTemplate.update("""
                    update cad_import_layers set visible=? where job_id=? and layer_name=?
                    and classification_evidence not in ('REVIEWER','PROFILE')
                    """, bool(layer.get("visible")), id, layer.get("name"));
            }
        }
        setReviewStatusAfterPreview(id, number(findJob(id).get("buildingId")));
    }

    private void setReviewStatusAfterPreview(long id, Long buildingId) {
        List<String> issues = validatePublishReadiness(id, buildingId);
        jdbcTemplate.update("""
            update cad_import_jobs set status = ?, progress = ?, error_message = null,
                summary_json = jsonb_set(summary_json, '{reviewIssues}', ?::jsonb, true), updated_at = now()
            where id = ?
            """, issues.isEmpty() ? "READY_TO_PUBLISH" : "NEEDS_REVIEW", issues.isEmpty() ? 80 : 65, json(issues), id);
    }

    private void storeSheetCandidates(Long jobId, Long floorId, Long sheetId, Map<String, Object> sheet,
                                      Map<String, Object> job, Map<String, Long> sheetIds, boolean addOnly) {
        Map<String, Long> roomIds = new LinkedHashMap<>();
        if (addOnly) {
            jdbcTemplate.queryForList("select id, engine_key from cad_room_candidates where source_sheet_id = ?", sheetId)
                .forEach(room -> roomIds.put(safe(room.get("engine_key")), number(room.get("id"))));
        }
        for (var room : list(sheet.get("rooms"))) {
            String key = safe(room.get("key"));
            if (addOnly && roomIds.containsKey(key)) {
                continue;
            }
            Long coordinateSheet = sheetIds.getOrDefault(safe(room.get("coordinateSheetKey")), sheetId);
            Long candidate = jdbcTemplate.queryForObject("""
                insert into cad_room_candidates(job_id, floor_candidate_id, source_entity_handle, source_text,
                    proposed_code, proposed_name, proposed_room_type, x_percent, y_percent, issue_message,
                    source_sheet_id, source_x, source_y, coordinate_sheet_id, engine_key, floor_x, floor_y, transform_version)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, Long.class, jobId, floorId, abbreviate(safe(room.get("handle")), 128),
                abbreviate(safe(room.get("text")), 255), abbreviate("S" + sheetId + "-" + room.get("code"), 64),
                abbreviate(safe(room.get("name")), 128), safe(room.get("roomType")),
                room.getOrDefault("floorXPercent", room.get("xPercent")), room.getOrDefault("floorYPercent", room.get("yPercent")),
                abbreviate(safe(room.get("issueMessage")), 1000), sheetId, room.get("sourceX"), room.get("sourceY"),
                coordinateSheet, key, room.get("floorX"), room.get("floorY"), room.get("transformVersion"));
            if (!addOnly && room.get("evidence") instanceof Map<?, ?> proof
                && Set.of("EMPTY_UNNAMED_BOUNDARY", "DUPLICATE_REGISTERED_ROOM").contains(safe(proof.get("diagnostic")))) {
                jdbcTemplate.update("update cad_room_candidates set selected=false, action='SKIP' where id=?", candidate);
            }
            roomIds.put(key, candidate);
            recognitionData.evidence(jobId, "ROOM", candidate, room);
            jdbcTemplate.update("""
                insert into cad_room_geometries(room_candidate_id, space_type, source_geometry, geometry, coordinate_sheet_id)
                    values (?, ?, ?::jsonb, ?::jsonb, ?)
                """, candidate, room.get("spaceType"),
                room.get("sourceGeometry") == null ? null : json(room.get("sourceGeometry")),
                room.get("geometry") == null ? null : json(room.get("geometry")), sheetId);
        }
        String buildingCode = safe(job.get("buildingCode"));
        String floorCode = safe(sheet.get("floorKey"));
        Set<String> existingPointKeys = addOnly ? new HashSet<>(jdbcTemplate.queryForList(
            "select engine_key from cad_info_point_candidates where source_sheet_id = ?", String.class, sheetId)) : Set.of();
        for (var point : list(sheet.get("points"))) {
            String key = safe(point.get("key"));
            if (existingPointKeys.contains(key)) {
                continue;
            }
            String localId = safe(point.get("localId"));
            String type = safe(point.get("serviceType"));
            if (!SERVICE_TYPES.contains(type)) {
                type = "OTHER";
            }
            String code = localId.isBlank() ? "" : generatedPointCode(buildingCode, floorCode, type, localId);
            String issue = safe(point.get("issueMessage"));
            Long coordinateSheet = sheetIds.getOrDefault(safe(point.get("coordinateSheetKey")), sheetId);
            long candidate = jdbcTemplate.queryForObject("""
                insert into cad_info_point_candidates(job_id, floor_candidate_id, room_candidate_id, source_entity_handle,
                    cad_local_id, proposed_code, service_type, x_percent, y_percent, issue_message, source_sheet_id,
                    source_x, source_y, coordinate_sheet_id, engine_key, symbol_key, floor_x, floor_y, transform_version)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, Long.class, jobId, floorId, roomIds.get(safe(point.get("roomKey"))), abbreviate(safe(point.get("handle")), 128),
                localId.isBlank() ? null : abbreviate(localId, 128), code, type,
                point.getOrDefault("floorXPercent", point.get("xPercent")), point.getOrDefault("floorYPercent", point.get("yPercent")),
                abbreviate(issue.isBlank() ? "请确认符号、位置及房间" : issue, 950), sheetId, point.get("sourceX"), point.get("sourceY"),
                coordinateSheet, key, point.get("symbolKey"), point.get("floorX"), point.get("floorY"), point.get("transformVersion"));
            recognitionData.evidence(jobId, "POINT", candidate, point);
        }
    }

    public Map<String, Object> diffCandidates(Long jobId, Map<String, Object> sheet, Map<String, Object> geometry) {
        var existing = one("select id from cad_import_sheets where job_id = ? and sheet_key = ?", jobId, sheet.get("key"));
        long sheetId = number(existing.get("id"));
        Map<String, Object> diff = new LinkedHashMap<>();
        for (String kind : List.of("rooms", "points")) {
            List<Map<String, Object>> proposals = list(geometry.get(kind));
            var additions = eligibleLocalAdditions(sheetId, kind, proposals);
            diff.put(kind, Map.of("newCount", additions.size(), "existingCount", proposals.size() - additions.size(),
                "additions", additions.stream().limit(200).map(row -> Map.of(
                    "key", safe(row.get("key")), "label", safe(row.getOrDefault("localId", row.get("name")))
                )).toList()));
        }
        return diff;
    }

    private List<Map<String, Object>> eligibleLocalAdditions(long sheetId, String kind, List<Map<String, Object>> proposals) {
        boolean rooms = "rooms".equals(kind);
        String table = rooms ? "cad_room_candidates" : "cad_info_point_candidates";
        String labelColumn = rooms ? "source_text" : "cad_local_id";
        var retained = jdbcTemplate.queryForList("""
            select c.engine_key, c.source_entity_handle, c.%s as source_label, c.proposed_code
            from %s c join cad_floor_candidates f on f.id = c.floor_candidate_id
            join cad_import_sheets s on s.job_id = f.job_id and s.floor_label = f.detected_label
            where s.id = ? and (c.source_sheet_id = s.id or c.source_sheet_id is null)
            """.formatted(labelColumn, table), sheetId);
        Set<String> keys = new HashSet<>(), handles = new HashSet<>(), codes = new HashSet<>();
        for (var row : retained) {
            keys.add(safe(row.get("engine_key")));
            String handle = safe(row.get("source_entity_handle"));
            String label = safe(row.get("source_label"));
            if (!handle.isBlank()) handles.add(handle + '\n' + label);
            if (!rooms) {
                codes.add(label.toUpperCase(Locale.ROOT));
                codes.add(safe(row.get("proposed_code")).toUpperCase(Locale.ROOT));
            }
        }
        return proposals.stream().filter(row -> {
            String label = safe(row.get(rooms ? "text" : "localId"));
            return !keys.contains(safe(row.get("key")))
                && !handles.contains(safe(row.get("handle")) + '\n' + label)
                && (rooms || label.isBlank() || !codes.contains(label.toUpperCase(Locale.ROOT)));
        }).toList();
    }

    private Map<String, Object> fullRecognitionDiff(long jobId, Map<String, Object> parsed) {
        Map<String, Map<String, Object>> previous = new LinkedHashMap<>();
        jdbcTemplate.queryForList("select id, sheet_key from cad_import_sheets where job_id = ? order by id", jobId)
            .stream().filter(row -> row.get("sheet_key") != null)
            .forEach(row -> previous.put(safe(row.get("sheet_key")), row));
        Map<String, Map<String, Object>> next = new LinkedHashMap<>();
        list(parsed.get("sheets")).forEach(row -> next.put(safe(row.get("key")), row));
        // Outside a scoped rerun, the absence of a sheet is not evidence of removal.
        boolean partial = parsed.get("requestedFloors") instanceof List<?> requested && !requested.isEmpty();
        Set<String> sheetKeys = new java.util.LinkedHashSet<>();
        if (!partial) sheetKeys.addAll(previous.keySet());
        sheetKeys.addAll(next.keySet());
        List<Map<String, Object>> sheets = new ArrayList<>();
        for (String key : sheetKeys) {
            var current = next.get(key);
            var original = previous.get(key);
            if (current == null || original == null) {
                sheets.add(Map.of("sheetKey", key, "state", current == null ? "REMOVED" : "ADDED"));
                continue;
            }
            sheets.add(sheetRecognitionDiff(number(original.get("id")), key, current, null));
        }
        return Map.of("sheets", sheets);
    }

    Map<String, Object> localRecognitionDiff(long jobId, Map<String, Object> sheet,
                                             Map<String, Object> geometry, Object selection) {
        String key = safe(sheet.get("key"));
        long sheetId = number(one("select id from cad_import_sheets where job_id = ? and sheet_key = ?", jobId, key).get("id"));
        var candidateSheet = new LinkedHashMap<>(sheet);
        candidateSheet.putAll(geometry);
        return Map.of("sheets", List.of(sheetRecognitionDiff(sheetId, key, candidateSheet, selection)));
    }

    private Map<String, Object> sheetRecognitionDiff(long sheetId, String key, Map<String, Object> current, Object selection) {
        var scope = removalScope(current, selection);
        var rooms = jdbcTemplate.queryForList("""
            select r.id, r.engine_key, r.source_entity_handle, r.source_text as source_label,
                r.source_x, r.source_y, g.source_geometry::text as source_geometry, r.action, r.confirmed,
                r.target_room_id as binding, r.review_protected, r.selected, (ev.evidence->'evidence')::text as evidence_json,
                ev.evidence->'sourceEntities'->0->>'layer' as source_layer
            from cad_room_candidates r left join cad_room_geometries g on g.room_candidate_id = r.id
            left join cad_candidate_evidence ev on ev.job_id = r.job_id and ev.candidate_type = 'ROOM' and ev.candidate_id = r.id
            where r.source_sheet_id = ? order by r.id
            """, sheetId);
        if (selection instanceof Map<?, ?> options && Boolean.TRUE.equals(options.get("pointsOnly"))) rooms = List.of();
        var points = jdbcTemplate.queryForList("""
            select p.id, p.engine_key, p.source_entity_handle, p.cad_local_id as source_label, p.source_x, p.source_y,
                p.action, p.confirmed, p.target_info_point_id as binding, p.review_protected, p.selected,
                (ev.evidence->'evidence')::text as evidence_json, ev.evidence->'sourceEntities'->0->>'layer' as source_layer
            from cad_info_point_candidates p left join cad_candidate_evidence ev
                on ev.job_id = p.job_id and ev.candidate_type = 'POINT' and ev.candidate_id = p.id
            where p.source_sheet_id = ? order by p.id
            """, sheetId);
        return Map.of("sheetKey", key, "state", "MATCHED",
            "rooms", compareRecognition(rooms, list(current.get("rooms")), true, scope),
            "points", compareRecognition(points, list(current.get("points")), false, scope));
    }

    private java.util.function.Predicate<Map<String, Object>> removalScope(Map<String, Object> sheet, Object selection) {
        if (!(selection instanceof Map<?, ?> scope)) return row -> true;
        List<?> layers = scope.get("layers") instanceof List<?> values ? values : List.of();
        if (!(scope.get("bounds") instanceof List<?> bounds) || !(sheet.get("bounds") instanceof Map<?, ?> frame)) {
            return row -> scope.get("bounds") == null && (layers.isEmpty() || layers.contains(row.get("source_layer")));
        }
        double minX = ((Number) frame.get("minX")).doubleValue(), maxX = ((Number) frame.get("maxX")).doubleValue();
        double minY = ((Number) frame.get("minY")).doubleValue(), maxY = ((Number) frame.get("maxY")).doubleValue();
        double left = minX + (maxX - minX) * ((Number) bounds.get(0)).doubleValue() / 100;
        double right = minX + (maxX - minX) * ((Number) bounds.get(2)).doubleValue() / 100;
        double top = maxY - (maxY - minY) * ((Number) bounds.get(1)).doubleValue() / 100;
        double bottom = maxY - (maxY - minY) * ((Number) bounds.get(3)).doubleValue() / 100;
        return row -> (layers.isEmpty() || layers.contains(row.get("source_layer")))
            && row.get("source_x") instanceof Number x && row.get("source_y") instanceof Number y
            && x.doubleValue() >= left && x.doubleValue() <= right && y.doubleValue() >= bottom && y.doubleValue() <= top
            && row.get("source_geometry") == null; // A partly intersecting room boundary cannot establish absence.
    }

    private Map<String, Object> compareRecognition(List<Map<String, Object>> previous, List<Map<String, Object>> proposals,
                                                    boolean rooms, java.util.function.Predicate<Map<String, Object>> removalScope) {
        Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
        Map<String, List<Map<String, Object>>> byHandle = new LinkedHashMap<>();
        Map<String, List<Map<String, Object>>> byLabel = new LinkedHashMap<>();
        for (var row : previous) {
            String key = safe(row.get("engine_key")), handle = safe(row.get("source_entity_handle"));
            String label = safe(row.get("source_label"));
            if (!key.isBlank()) byKey.put(key, row);
            if (!handle.isBlank()) byHandle.computeIfAbsent(handle, ignored -> new ArrayList<>()).add(row);
            if (!label.isBlank()) byLabel.computeIfAbsent(label, ignored -> new ArrayList<>()).add(row);
        }
        Set<Object> seen = new HashSet<>();
        Set<String> proposedKeys = new HashSet<>();
        proposals.forEach(row -> proposedKeys.add(safe(row.get("key"))));
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<Map<String, Object>> changes = new ArrayList<>();
        for (var proposal : proposals) {
            String key = safe(proposal.get("key")), label = safe(proposal.get(rooms ? "text" : "localId"));
            Map<String, Object> exact = byKey.get(key);
            if (exact == null) {
                var overlaps = new ArrayList<>(byHandle.getOrDefault(safe(proposal.get("handle")), List.of()));
                byLabel.getOrDefault(label, List.of()).stream().filter(row -> !overlaps.contains(row)).forEach(overlaps::add);
                if (overlaps.size() != 1 || seen.contains(overlaps.get(0).get("id"))
                    || !sameRecognitionOrigin(overlaps.get(0), proposal, label)
                    || proposedKeys.contains(safe(overlaps.get(0).get("engine_key")))) {
                    overlaps.forEach(row -> seen.add(row.get("id")));
                    recordRecognitionDiff(counts, changes, overlaps.isEmpty() ? "ADDED" : "CONFLICT", key, label, overlaps);
                    continue;
                }
                exact = overlaps.get(0);
            }
            seen.add(exact.get("id"));
            boolean changed = !key.equals(safe(exact.get("engine_key"))) || !label.equals(safe(exact.get("source_label")))
                || !sameSourceCoordinate(exact.get("source_x"), proposal.get("sourceX"))
                || !sameSourceCoordinate(exact.get("source_y"), proposal.get("sourceY"))
                || !objectMapper.valueToTree(proposal.get("evidence")).equals(objectMapper.valueToTree(
                    exact.get("evidence_json") == null ? null : recognitionData.object(safe(exact.get("evidence_json")))))
                || rooms && !objectMapper.valueToTree(proposal.get("sourceGeometry")).equals(
                    objectMapper.valueToTree(exact.get("source_geometry") == null ? null : recognitionData.object(safe(exact.get("source_geometry")))));
            String state = !changed ? "UNCHANGED" : protectedRecognition(exact) ? "CONFLICT" : "MODIFIED";
            recordRecognitionDiff(counts, changes, state, key, label, List.of(exact));
        }
        for (var row : previous) {
            if (removalScope.test(row) && !seen.contains(row.get("id")) && row.get("engine_key") != null
                && !"SKIP".equals(row.get("action"))) {
                recordRecognitionDiff(counts, changes, protectedRecognition(row) ? "CONFLICT" : "REMOVED",
                    safe(row.get("engine_key")), safe(row.get("source_label")), List.of(row));
            }
        }
        return Map.of("counts", counts, "changes", changes);
    }

    private boolean sameRecognitionOrigin(Map<String, Object> existing, Map<String, Object> proposal, String label) {
        String handle = safe(proposal.get("handle"));
        return !handle.isBlank() && !label.isBlank() && handle.equals(safe(existing.get("source_entity_handle")))
            && label.equals(safe(existing.get("source_label")))
            && sameSourceCoordinate(existing.get("source_x"), proposal.get("sourceX"))
            && sameSourceCoordinate(existing.get("source_y"), proposal.get("sourceY"));
    }

    private boolean protectedRecognition(Map<String, Object> row) {
        return bool(row.get("review_protected")) || bool(row.get("confirmed")) || !bool(row.get("selected"))
            || !"CREATE".equals(row.get("action")) || row.get("binding") != null || row.get("engine_key") == null;
    }

    private boolean sameSourceCoordinate(Object left, Object right) {
        return left instanceof Number a && right instanceof Number b
            ? Math.abs(a.doubleValue() - b.doubleValue()) <= 1e-7 : left == null && right == null;
    }

    private void recordRecognitionDiff(Map<String, Integer> counts, List<Map<String, Object>> changes, String state,
                                       String key, String label, List<Map<String, Object>> related) {
        counts.merge(state, 1, Integer::sum);
        if (!"UNCHANGED".equals(state)) {
            changes.add(Map.of("state", state, "key", key, "label", label,
                "candidateIds", related.stream().map(row -> row.get("id")).toList()));
        }
    }

    @Transactional(rollbackFor = IOException.class)
    public Map<String, Object> adoptRecognition(Long id, CadRecognitionAdoption request, String operator) throws IOException {
        var job = lockJob(id);
        if (partiallyPublished(id)) throw CadRecognitionData.conflict("已有楼层更新，请新建任务重新识别");
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能采纳识别差异");
        checkReviewVersion(job, Map.of("reviewVersion", request.reviewVersion()));
        String token = request.parseToken().toString();
        var run = one("""
            select id, report::text from cad_parse_runs where job_id = ? and parse_token = ?::uuid
                and status = 'SUCCEEDED' and id = (select max(id) from cad_parse_runs where job_id = ? and status = 'SUCCEEDED'
                    and not jsonb_exists(snapshot, 'repairSheetId'))
            """, id, token, id);
        var report = recognitionData.object(safe(run.get("report")));
        if (!report.containsKey("reparseDiff")) {
            throw CadRecognitionData.conflict("本批次没有可采纳的识别差异");
        }
        var destination = recognitionData.runDirectory(id, token);
        var result = recognitionData.object(Files.readString(recognitionData.resultArtifact(destination, "result.json", "result\\.json")));
        Set<String> requestedSheets = new HashSet<>();
        Set<List<Object>> choices = new HashSet<>();
        for (var choice : request.choices()) {
            requestedSheets.add(choice.sheetKey());
            if (!choices.add(List.of(choice.sheetKey(), choice.kind().name(), choice.key()))) {
                throw CadRecognitionData.bad("同一个差异只能选择一次");
            }
        }
        var adoptionRecords = new ArrayList<Map<String, Object>>(list(report.get("adoptions")));
        for (var previous : adoptionRecords) {
            if (choices.contains(List.of(previous.get("sheetKey"), previous.get("kind"), previous.get("key")))) {
                throw CadRecognitionData.conflict("所选差异已经处理，请刷新识别报告");
            }
        }

        Map<String, Map<String, Object>> fresh = new LinkedHashMap<>();
        Map<String, Map<String, Object>> changes = new LinkedHashMap<>();
        Map<String, Long> sheetIds = new LinkedHashMap<>();
        jdbcTemplate.queryForList("select id, sheet_key from cad_import_sheets where job_id = ?", id)
            .forEach(row -> sheetIds.put(safe(row.get("sheet_key")), number(row.get("id"))));
        Object selection = report.get("selection");
        for (var sheet : list(result.get("sheets"))) {
            String key = safe(sheet.get("key"));
            if (!requestedSheets.contains(key)) continue;
            var geometry = recognitionData.geometryFile(destination, sheet);
            sheet.putAll(geometry);
            fresh.put(key, sheet);
            if (sheetIds.containsKey(key)) {
                changes.put(key, sheetRecognitionDiff(sheetIds.get(key), key, sheet, selection));
            }
        }

        var ordered = request.choices().stream().sorted(java.util.Comparator.comparingInt(choice -> {
            if (choice.kind() == CadRecognitionAdoption.Kind.SHEET) return 0;
            int order = choice.kind() == CadRecognitionAdoption.Kind.ROOM ? 1 : 2;
            return choice.decision() == CadRecognitionAdoption.Decision.REMOVE ? 5 - order : order;
        })).toList();
        for (var choice : ordered) {
            var sheet = fresh.get(choice.sheetKey());
            if (choice.kind() == CadRecognitionAdoption.Kind.SHEET) {
                if (selection != null || !choice.key().equals(choice.sheetKey()) || choice.decision() != CadRecognitionAdoption.Decision.ADD
                    || sheet == null || sheetIds.containsKey(choice.sheetKey())) {
                    throw CadRecognitionData.conflict("该图框不能作为新增图纸采纳");
                }
                Path preview = recognitionData.resultArtifact(destination, sheet.get("previewFileName"), "sheet-[0-9]{3}\\.svg");
                sheet.put("previewUrl", publicOutputBase(id) + token + "/" + preview.getFileName());
                adoptNewSheet(id, job, sheet, sheetIds);
            } else {
                adoptCandidate(id, job, choice, sheet, changes.get(choice.sheetKey()), sheetIds,
                    selection instanceof Map<?, ?> options && Boolean.TRUE.equals(options.get("pointsOnly")));
            }
            adoptionRecords.add(Map.of("sheetKey", choice.sheetKey(), "kind", choice.kind().name(),
                "key", choice.key(), "decision", choice.decision().name()));
        }
        jdbcTemplate.update("update cad_parse_runs set report = jsonb_set(report, '{adoptions}', ?::jsonb) where id = ?",
            json(adoptionRecords), run.get("id"));
        setReviewStatusAfterPreview(id, number(job.get("buildingId")));
        jdbcTemplate.update("update cad_import_jobs set review_version = review_version + 1 where id = ?", id);
        auditService.log(operator, "CAD_ADOPT_RECOGNITION_DIFF", "CAD_IMPORT_JOB", id, request, "SUCCESS", "采纳指定识别差异");
        return detail(id);
    }

    private void adoptNewSheet(long jobId, Map<String, Object> job, Map<String, Object> sheet, Map<String, Long> sheetIds) {
        String key = safe(sheet.get("key"));
        boolean isPlan = !Boolean.FALSE.equals(sheet.get("isPlan"));
        String floorKey = safe(sheet.get("floorKey"));
        Long floor = jdbcTemplate.query("select id from cad_floor_candidates where job_id = ? and floor_key = ?",
            (rs, index) -> rs.getLong(1), jobId, floorKey).stream().findFirst().orElse(null);
        boolean primary = isPlan && floor == null;
        sheet.put("primary", primary);
        long sheetId = insertRecognizedSheet(jobId, sheet, isPlan);
        sheetIds.put(key, sheetId);
        if (primary) {
            floor = jdbcTemplate.queryForObject("""
                insert into cad_floor_candidates(job_id, floor_key, detected_label, proposed_name, proposed_floor_no,
                    display_order, primary_sheet_id) values (?, ?, ?, ?, ?, ?, ?) returning id
                """, Long.class, jobId, floorKey, sheet.get("floorLabel"), sheet.get("floorName"),
                integerOrNull(sheet.get("floorNo")), integer(sheet.get("displayOrder")), sheetId);
        }
        if (isPlan) storeSheetCandidates(jobId, floor, sheetId, sheet, job, sheetIds, false);
        recognitionData.storeExtras(sheetId, sheet);
    }

    private void adoptCandidate(long jobId, Map<String, Object> job, CadRecognitionAdoption.Choice choice,
                                Map<String, Object> sheet, Map<String, Object> diff, Map<String, Long> sheetIds, boolean pointsOnly) {
        boolean room = choice.kind() == CadRecognitionAdoption.Kind.ROOM;
        String family = room ? "rooms" : "points";
        if (diff == null || !(diff.get(family) instanceof Map<?, ?> group)) {
            throw CadRecognitionData.conflict("所选图纸或候选已变化");
        }
        String requiredState = switch (choice.decision()) {
            case ADD -> "ADDED";
            case UPDATE -> "MODIFIED";
            case REMOVE -> "REMOVED";
            case KEEP -> "CONFLICT";
        };
        var change = list(group.get("changes")).stream()
            .filter(item -> choice.key().equals(item.get("key")) && requiredState.equals(item.get("state")))
            .findFirst().orElseThrow(() -> CadRecognitionData.conflict("所选差异已变化，或现有人工复核需要保留"));
        if (choice.decision() == CadRecognitionAdoption.Decision.KEEP) return;
        long sheetId = sheetIds.get(choice.sheetKey());
        String table = room ? "cad_room_candidates" : "cad_info_point_candidates";
        if (choice.decision() == CadRecognitionAdoption.Decision.REMOVE) {
            long candidate = ((Number) ((List<?>) change.get("candidateIds")).get(0)).longValue();
            if (room && count("select count(*) from cad_info_point_candidates where room_candidate_id = ? and selected and action <> 'SKIP'", candidate) > 0) {
                throw CadRecognitionData.conflict("房间仍有启用点位，请先处理点位归属");
            }
            jdbcTemplate.update("update " + table + " set action = 'SKIP', selected = false, review_protected = true, updated_at = now() where id = ? and job_id = ?",
                candidate, jobId);
            return;
        }
        var proposed = list(sheet.get(family)).stream().filter(row -> choice.key().equals(row.get("key")))
            .findFirst().orElseThrow(() -> CadRecognitionData.conflict("所选候选已变化"));
        long floor = number(one("select id from cad_floor_candidates where job_id = ? and floor_key = ?", jobId, sheet.get("floorKey")).get("id"));
        if (choice.decision() == CadRecognitionAdoption.Decision.ADD) {
            if (eligibleLocalAdditions(sheetId, family, List.of(proposed)).isEmpty()) {
                throw CadRecognitionData.conflict("新增候选与已有复核或补录记录冲突");
            }
            storeSheetCandidates(jobId, floor, sheetId,
                Map.of("floorKey", sheet.get("floorKey"), family, List.of(proposed)), job, sheetIds, true);
        } else {
            long candidate = ((Number) ((List<?>) change.get("candidateIds")).get(0)).longValue();
            updateRecognizedCandidate(jobId, job, table, room, floor, sheetId, sheetIds, candidate, sheet, proposed, pointsOnly);
        }
    }

    private void updateRecognizedCandidate(long jobId, Map<String, Object> job, String table, boolean room, long floor,
                                           long sheetId, Map<String, Long> sheetIds, long candidate,
                                           Map<String, Object> sheet, Map<String, Object> proposed, boolean pointsOnly) {
        Long coordinateSheet = sheetIds.getOrDefault(safe(proposed.get("coordinateSheetKey")), sheetId);
        jdbcTemplate.update("""
            update %s set engine_key = ?, source_entity_handle = ?, source_x = ?, source_y = ?,
                x_percent = ?, y_percent = ?, floor_x = ?, floor_y = ?, coordinate_sheet_id = ?, transform_version = ?,
                issue_message = ?, confirmed = false, anchor_sheet_id = null, anchor_x_percent = null, anchor_y_percent = null,
                updated_at = now() where id = ? and job_id = ?
            """.formatted(table), proposed.get("key"), abbreviate(safe(proposed.get("handle")), 128), proposed.get("sourceX"), proposed.get("sourceY"),
            proposed.getOrDefault("floorXPercent", proposed.get("xPercent")), proposed.getOrDefault("floorYPercent", proposed.get("yPercent")),
            proposed.get("floorX"), proposed.get("floorY"), coordinateSheet, proposed.get("transformVersion"),
            abbreviate(safe(proposed.get("issueMessage")), 950), candidate, jobId);
        if (room) {
            jdbcTemplate.update("update cad_room_candidates set source_text = ?, proposed_name = ?, proposed_room_type = ?, proposed_classification = null where id = ?",
                abbreviate(safe(proposed.get("text")), 255), abbreviate(safe(proposed.get("name")), 128), safe(proposed.get("roomType")), candidate);
            jdbcTemplate.update("""
                insert into cad_room_geometries(room_candidate_id, space_type, source_geometry, geometry, coordinate_sheet_id)
                    values (?, ?, ?::jsonb, ?::jsonb, ?) on conflict(room_candidate_id) do update set
                    space_type = excluded.space_type, source_geometry = excluded.source_geometry,
                    geometry = excluded.geometry, coordinate_sheet_id = excluded.coordinate_sheet_id, anchor_sheet_id = null, anchor_geometry = null
                """, candidate, proposed.get("spaceType"), proposed.get("sourceGeometry") == null ? null : json(proposed.get("sourceGeometry")),
                proposed.get("geometry") == null ? null : json(proposed.get("geometry")), sheetId);
        } else {
            String type = safe(proposed.get("serviceType"));
            if (!SERVICE_TYPES.contains(type)) type = "OTHER";
            String label = safe(proposed.get("localId"));
            String code = label.isBlank() ? "" : generatedPointCode(safe(job.get("buildingCode")), safe(sheet.get("floorKey")), type, label);
            jdbcTemplate.update("""
                update cad_info_point_candidates set cad_local_id = ?, proposed_code = ?, service_type = ?, symbol_key = ?,
                    room_candidate_id = case when ? then room_candidate_id else (select id from cad_room_candidates where floor_candidate_id = ? and source_sheet_id = ?
                        and engine_key = ? and selected and action <> 'SKIP' order by id limit 1) end where id = ?
                """, label.isBlank() ? null : abbreviate(label, 128), code, type, proposed.get("symbolKey"), pointsOnly, floor, sheetId, proposed.get("roomKey"), candidate);
        }
        String kind = room ? "ROOM" : "POINT";
        jdbcTemplate.update("delete from cad_candidate_evidence where job_id = ? and candidate_type = ? and candidate_id = ?", jobId, kind, candidate);
        recognitionData.evidence(jobId, kind, candidate, proposed);
    }

    @Transactional
    public Map<String, Object> applyLocal(Long id, Map<String, Object> payload, String operator) throws IOException {
        var job = lockJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能应用局部识别结果");
        checkReviewVersion(job, payload);
        String token = safe(payload.get("parseToken"));
        var run = one("""
            select report::text from cad_parse_runs where job_id = ? and parse_token::text = ?
                and status = 'SUCCEEDED' and jsonb_exists(snapshot, 'selection')
                and id > (select max(id) from cad_parse_runs where job_id = ? and status = 'SUCCEEDED'
                    and not jsonb_exists(snapshot, 'selection') and not jsonb_exists(snapshot, 'repairSheetId')) and finished_at is not null
            """, id, token, id);
        var files = list(recognitionData.object(safe(run.get("report"))).get("geometryFiles"));
        if (files.size() != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "局部识别结果已失效");
        }
        var file = files.get(0);
        String key = safe(file.get("sheetKey"));
        var sheet = one("""
            select s.id, f.id as floor_id, f.floor_key from cad_import_sheets s join cad_floor_candidates f
                on s.job_id = f.job_id and s.floor_label = f.detected_label
                where s.job_id = ? and s.sheet_key = ? and s.plan_sheet
            """, id, key);
        long sheetId = number(sheet.get("id"));
        requireEditable(id, "SHEET", List.of(sheetId));
        var geometry = recognitionData.geometryFile(recognitionData.runDirectory(id, token),
            Map.of("key", key, "geometryFileName", file.get("fileName")));
        List<String> roomKeys = recognitionData.strings(payload.get("roomKeys"), 200);
        List<String> pointKeys = recognitionData.strings(payload.get("pointKeys"), 200);
        boolean applyOther = bool(payload.get("applyOther"));
        if (roomKeys.isEmpty() && pointKeys.isEmpty() && !applyOther) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择要纳入复核的局部识别成果");
        }
        geometry.put("rooms", list(geometry.get("rooms")).stream().filter(row -> roomKeys.contains(safe(row.get("key")))).toList());
        geometry.put("points", list(geometry.get("points")).stream().filter(row -> pointKeys.contains(safe(row.get("key")))).toList());
        for (String kind : List.of("rooms", "points")) {
            var selected = list(geometry.get(kind));
            List<String> keys = "rooms".equals(kind) ? roomKeys : pointKeys;
            if (selected.size() != keys.size() || eligibleLocalAdditions(sheetId, kind, selected).size() != selected.size()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "所选候选已变化或与现有复核冲突，请刷新识别报告");
            }
        }
        geometry.put("floorKey", sheet.get("floor_key"));
        storeSheetCandidates(id, number(sheet.get("floor_id")), sheetId, geometry, job, Map.of(key, sheetId), true);
        if (applyOther) {
            recognitionData.storeExtras(sheetId, geometry);
        }
        jdbcTemplate.update("update cad_import_jobs set status = 'NEEDS_REVIEW', review_version = review_version + 1, updated_at = now() where id = ?", id);
        auditService.log(operator, "CAD_APPLY_RECOGNITION_DIFF", "CAD_IMPORT_JOB", id, payload, "SUCCESS", "将选择的新增项纳入复核");
        return detail(id);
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

    List<Map<String, Object>> prepareRegions(Long id, Map<String, Object> job, Map<String, Object> payload, String operator) {
        requireStatus(job, Set.of("NEEDS_REVIEW", "READY_TO_PUBLISH", "FAILED", "CANCELLED"), "当前任务不能重新划分图纸");
        checkReviewVersion(job, payload);
        var regions = list(payload.get("regions"));
        if (regions.isEmpty() || regions.size() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供 1 到 80 个图纸区域");
        }
        for (var region : regions) {
            if (required(region.get("title"), "图纸标题不能为空").length() > 255 || integerOrNull(region.get("floorNo")) == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图纸标题或楼层号无效");
            }
            try {
                double x = Double.parseDouble(safe(region.get("minX")));
                double y = Double.parseDouble(safe(region.get("minY")));
                double xx = Double.parseDouble(safe(region.get("maxX")));
                double yy = Double.parseDouble(safe(region.get("maxY")));
                if (!Double.isFinite(x + y + xx + yy) || xx <= x || yy <= y) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException error) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图框范围不合法");
            }
        }
        auditService.log(operator, "CAD_REGIONS_REPLACE", "CAD_IMPORT_JOB", id, payload, "SUCCESS", "提交重新划分的图纸区域");
        return regions;
    }

    void checkReviewVersion(Map<String, Object> job, Map<String, Object> payload) {
        if (!java.util.Objects.equals(number(job.get("reviewVersion")), number(payload.get("reviewVersion")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新");
        }
    }

    public Map<String, Object> jobMetadata(Long id) {
        return findJob(id);
    }

    public String publicOutputBase(Long id) {
        Map<String, Object> job = findJob(id);
        String source = safe(job.get("sourceFileUrl"));
        return source.substring(0, source.lastIndexOf('/') + 1);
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
        checkReviewVersion(job, payload);
        Long source = number(payload.get("sourceSheetId"));
        Long floorId = number(payload.get("floorCandidateId"));
        if (floorId != null) requireEditable(id, "FLOOR", List.of(floorId));
        var floor = one("select * from cad_floor_candidates where id = ? and job_id = ?", floorId, id);
        Long target = number(floor.get("primary_sheet_id"));
        if (target == null || java.util.Objects.equals(source, target) || count("select count(*) from cad_import_sheets where id = ? and job_id = ? and floor_label = ? and selected = true", source, id, floor.get("detected_label")) != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择同楼层已启用的来源专业图和主图");
        try {
            affine(payload.get("anchors"));
            // Materialize existing anchors before a registration is replaced. Prior manual changes stay in their own sheet space.
            long version = number(job.get("reviewVersion")) + 1;
            projectWorkingCoordinates(id, version);
            var targetSheet = one("select sheet_key from cad_import_sheets where id = ? and job_id = ?", target, id);
            jdbcTemplate.update("""
                update cad_import_sheets set registration_json = ?::jsonb where id = ?
                """, json(Map.of("method", "MANUAL_AFFINE", "anchors", payload.get("anchors"),
                    "targetSheetKey", targetSheet.get("sheet_key"), "transformVersion", version)), source);
            projectWorkingCoordinates(id, version);
            synchronizeWorkingCoordinates(id, version);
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
        checkReviewVersion(job, payload);
        Long floorId = number(payload.get("floorCandidateId"));
        if (floorId != null) requireEditable(id, "FLOOR", List.of(floorId));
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
        synchronizeWorkingCoordinates(id, number(job.get("reviewVersion")) + 1);
        jdbcTemplate.update("update cad_import_jobs set status = 'NEEDS_REVIEW', review_version = review_version + 1, updated_at = now() where id = ?", id);
        auditService.log(operator, "CAD_CANDIDATE_ADD", "CAD_IMPORT_JOB", id, payload, "SUCCESS", "人工补录候选");
        return detail(id);
    }

    @Transactional
    public Map<String, Object> deleteCandidate(Long id, String kind, Long candidateId, Long reviewVersion, String operator) {
        var job = lockJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务状态不能删除候选");
        checkReviewVersion(job, Map.of("reviewVersion", reviewVersion));
        if (!"ROOM".equals(kind) && !"POINT".equals(kind)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "只能删除房间或信息点候选");
        }
        if (candidateId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核数据已变化，请刷新后重试");
        }
        var plan = removalPlan(id, List.of(new CadCandidateDeletion.Item(CadCandidateDeletion.Kind.valueOf(kind), candidateId)));
        // A single deletion keeps rejecting the request instead of silently leaving the candidate behind.
        if (!plan.blocked().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, String.valueOf(plan.blocked().get(0).get("reason")));
        }
        var outcome = CadCandidateRemoval.apply(jdbcTemplate, planPublication, id, plan);
        finishRemoval(id, job, outcome, operator, Map.of("kind", kind, "candidateId", candidateId,
            "code", plan.deletable().get(0).code(), "reviewVersion", reviewVersion, "affectedPoints", outcome.affectedPoints()),
            "ROOM".equals(kind) ? "删除房间候选" : "删除信息点候选");
        return detail(id);
    }

    /** Read-only preview: candidates that cannot be deleted are reported with the reason and are never attempted. */
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> previewCandidateDeletion(Long id, CadCandidateDeletion request) {
        var job = findJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务状态不能删除候选");
        checkRemovalVersion(job, request);
        return removalPreview(job, removalPlan(id, request.items()));
    }

    /** Deletes every removable candidate in one transaction with one audit entry and a single version increment. */
    @Transactional
    public Map<String, Object> deleteCandidates(Long id, CadCandidateDeletion request, String operator) {
        var job = lockJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务状态不能删除候选");
        checkRemovalVersion(job, request);
        var plan = removalPlan(id, request.items());
        var outcome = CadCandidateRemoval.apply(jdbcTemplate, planPublication, id, plan);
        if (!plan.deletable().isEmpty()) {
            finishRemoval(id, job, outcome, operator, Map.of("kind", "BATCH", "deleted", outcome.records(),
                "blocked", plan.blocked(), "reviewVersion", request.reviewVersion(),
                "affectedPoints", outcome.affectedPoints(), "unmergedSources", outcome.unmergedSources()),
                "批量删除 " + plan.deletable().size() + " 个候选");
        }
        var updated = detail(id);
        Map<String, Object> result = new LinkedHashMap<>(removalPreview(job, plan));
        // The response speaks about the state after the deletion, so it carries the new version.
        result.put("reviewVersion", updated.get("reviewVersion"));
        result.put("job", updated);
        result.put("deleted", plan.deletable().size());
        return result;
    }

    private CadCandidateRemoval.Plan removalPlan(long id, List<CadCandidateDeletion.Item> items) {
        Set<List<Object>> seen = new HashSet<>();
        List<CadCandidateRemoval.Target> targets = new ArrayList<>();
        for (var item : items) {
            if (!seen.add(List.of(item.kind().name(), item.id()))) {
                throw CadRecognitionData.bad("同一个候选只能选择一次");
            }
            targets.add(new CadCandidateRemoval.Target(item.kind().name(), item.id()));
        }
        for (var kind : CadCandidateDeletion.Kind.values()) {
            requireEditable(id, kind.name(), items.stream().filter(item -> item.kind() == kind).map(CadCandidateDeletion.Item::id).toList());
        }
        return CadCandidateRemoval.plan(jdbcTemplate, planPublication, id, targets);
    }

    private Map<String, Object> removalPreview(Map<String, Object> job, CadCandidateRemoval.Plan plan) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reviewVersion", job.get("reviewVersion"));
        result.put("deletable", plan.deletable().stream().map(CadCandidateRemoval.Item::row).toList());
        result.put("blocked", plan.blocked());
        result.put("affectedPoints", plan.affectedPoints());
        result.put("unmergedSources", plan.unmergedSources());
        return result;
    }

    private void checkRemovalVersion(Map<String, Object> job, CadCandidateDeletion request) {
        if (!java.util.Objects.equals(number(job.get("reviewVersion")), request.reviewVersion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "复核版本已变化，请刷新");
        }
    }

    private void finishRemoval(long id, Map<String, Object> job, CadCandidateRemoval.Outcome outcome, String operator,
                               Map<String, Object> audit, String message) {
        setReviewStatusAfterPreview(id, number(job.get("buildingId")));
        jdbcTemplate.update("""
            update cad_import_jobs set review_version = review_version + 1,
                summary_json = summary_json || jsonb_build_object(
                    'roomCandidates', (select count(*) from cad_room_candidates where job_id = ?),
                    'infoPointCandidates', (select count(*) from cad_info_point_candidates where job_id = ?))
            where id = ?
            """, id, id, id);
        auditService.log(operator, "CAD_CANDIDATE_DELETE", "CAD_IMPORT_JOB", id, audit, "SUCCESS", message);
    }

    private void saveRoomGeometries(long jobId, List<Map<String, Object>> rows) {
        for (var row : rows) {
            Long room = number(row.get("id"));
            Long sheet = number(row.get("sheetId"));
            Object geometry = row.get("geometry");
            recognitionData.validateRoomPolygon(geometry);
            one("""
                select r.id from cad_room_candidates r join cad_floor_candidates f on f.id = r.floor_candidate_id
                    join cad_import_sheets s on s.job_id = r.job_id and s.floor_label = f.detected_label
                where r.job_id = ? and r.id = ? and s.id = ?
                """, jobId, room, sheet);
            jdbcTemplate.update("""
                insert into cad_room_geometries(room_candidate_id, space_type, geometry, coordinate_sheet_id, anchor_geometry, anchor_sheet_id)
                    values (?, 'UNKNOWN', ?::jsonb, ?, ?::jsonb, ?)
                on conflict(room_candidate_id) do update set geometry = excluded.geometry,
                    coordinate_sheet_id = excluded.coordinate_sheet_id, anchor_geometry = excluded.anchor_geometry,
                    anchor_sheet_id = excluded.anchor_sheet_id, transform_version = cad_room_geometries.transform_version + 1
                """, room, json(geometry), sheet, json(geometry), sheet);
            jdbcTemplate.update("update cad_room_candidates set review_protected = true where id = ? and job_id = ?", room, jobId);
        }
    }

    @Transactional
    public Map<String, Object> updateLayers(Long jobId, Map<String, Object> payload) {
        Map<String, Object> job = lockJob(jobId);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能修改图层规则");
        checkReviewVersion(job, payload);
        for (var row : recognitionData.parseLayers(payload.get("layers"))) {
            if (jdbcTemplate.update("""
                update cad_import_layers set category = ?, visible = ?, selected = ?,
                    classification_evidence = 'REVIEWER', updated_at = now()
                    where job_id = ? and layer_name = ?
                """, row.get("category"), row.get("visible"), row.get("selected"), jobId, row.get("layerName")) != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "图层已经变化");
            }
        }
        jdbcTemplate.update("update cad_import_jobs set review_version = review_version + 1, updated_at = now() where id = ?", jobId);
        return detail(jobId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> previewPublish(Long id) {
        return previewPublish(id, null);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> previewPublish(Long id, Long floorCandidateId) {
        Map<String, Object> job = findJob(id);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能预览发布");
        var scope = publicationScope(id, floorCandidateId);
        var blockingPoints = new ArrayList<Long>();
        return Map.of("reviewVersion", job.get("reviewVersion"), "floorCandidateIds", scope,
            "maps", mapPlans(id).stream().filter(plan -> scope.contains(number(plan.get("id")))).toList(),
            "changes", planPublication.preview(id, floorCandidateId), "switches", planPublication.switches(id, floorCandidateId),
            "issues", validatePublishReadiness(id, number(job.get("buildingId")), scope, blockingPoints),
            "blockingPointIds", blockingPoints);
    }

    @Transactional
    public Map<String, Object> calibrateSheet(Long jobId, Map<String, Object> payload, String operator) {
        var job = lockJob(jobId);
        requireStatus(job, JOB_REVIEWABLE, "当前任务不能校准图纸");
        checkReviewVersion(job, payload);
        Long sheetId = number(payload.get("sheetId"));
        if (sheetId != null) requireEditable(jobId, "SHEET", List.of(sheetId));
        var sheet = one("""
            select s.bounds_json, s.layout_name, j.summary_json->>'units' as units
            from cad_import_sheets s join cad_import_jobs j on j.id=s.job_id where s.id=? and j.id=?
            """, sheetId, jobId);
        var calibration = DrawingScale.of(parseBounds(sheet.get("bounds_json")), sheet.get("units"),
            sheet.get("layout_name"), false).calibrate(payload, operator);
        jdbcTemplate.update("""
            update cad_import_sheets set recognition_metadata = jsonb_set(recognition_metadata, '{calibration}', ?::jsonb)
                where id = ?
            """, json(calibration), sheetId);
        jdbcTemplate.update("update cad_import_jobs set review_version = review_version + 1, updated_at = now() where id = ?", jobId);
        auditService.log(operator, "CAD_CALIBRATION", "CAD_IMPORT_JOB", jobId, calibration, "SUCCESS", "已保存规划长度校准");
        return detail(jobId);
    }

    public Map<String, Object> mapScale(long id) {
        return mapScale(id, null, null);
    }

    @Transactional
    public Map<String, Object> calibrateMap(long id, Map<String, Object> payload, String operator) {
        return mapScale(id, payload, operator);
    }

    private Map<String, Object> mapScale(long id, Map<String, Object> payload, String operator) {
        var row = one("""
            select bounds_json, scale_json::text as scale, source_type, version_no, is_active
            from map_assets where id=?
            """ + (payload == null ? "" : " for update"), id);
        var snapshot = recognitionData.object(safe(row.get("scale")));
        int revision = integer(snapshot.getOrDefault("revision", 0));
        var scale = DrawingScale.of(parseBounds(row.get("bounds_json")), snapshot.get("originalUnit"),
            snapshot.get("layout"), "MANUAL_UPLOAD".equals(row.get("source_type")));
        if (payload != null) {
            if (!bool(row.get("is_active")) || !(payload.get("revision") instanceof Number expected)
                || expected.doubleValue() != revision || !(payload.get("versionNo") instanceof Number version)
                || version.doubleValue() != integer(row.get("version_no"))) {
                throw CadRecognitionData.conflict("底图或比例已变化，请刷新后重新校准");
            }
            var saved = scale.calibrate(payload, operator);
            snapshot.put("calibration", saved);
            snapshot.put("revision", ++revision);
            jdbcTemplate.update("update map_assets set scale_json=?::jsonb, updated_at=now() where id=?", json(snapshot), id);
            auditService.log(operator, "MAP_CALIBRATION", "MAP_ASSET", id, snapshot, "SUCCESS", "已保存楼层图比例");
        }
        var result = scale.describe(snapshot.get("calibration"));
        result.put("revision", revision);
        result.put("versionNo", row.get("version_no"));
        result.put("active", row.get("is_active"));
        return result;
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
        }
    }

    private CadAffineTransform affine(Object raw) {
        double[][] anchors = list(raw).stream().map(row -> new double[]{
            coordinate(row.get("sourceX")).doubleValue(), coordinate(row.get("sourceY")).doubleValue(),
            coordinate(row.get("targetX")).doubleValue(), coordinate(row.get("targetY")).doubleValue()
        }).toArray(double[][]::new);
        return new CadAffineTransform(anchors);
    }

    void projectWorkingCoordinates(long jobId, long version) {
        var floors = jdbcTemplate.queryForList("""
            select f.id, f.detected_label, f.primary_sheet_id from cad_floor_candidates f join cad_import_sheets s
                on s.id = f.primary_sheet_id and s.job_id = f.job_id and s.floor_label = f.detected_label
                where f.job_id = ? and s.selected and not exists (select 1 from cad_entity_bindings b
                    where b.job_id=f.job_id and b.candidate_type='FLOOR' and b.candidate_id=f.id)
            """, jobId);
        for (var floor : floors) {
            long floorId = number(floor.get("id"));
            long primary = number(floor.get("primary_sheet_id"));
            var sheets = jdbcTemplate.queryForList("""
                select id, sheet_key, bounds_json, registration_json::text as registration from cad_import_sheets
                    where job_id = ? and floor_label = ?
                    order by (registration_json->>'transformVersion')::bigint desc nulls last, id
                """, jobId, floor.get("detected_label"));
            var byId = new LinkedHashMap<Long, Map<String, Object>>();
            for (var sheet : sheets) byId.put(number(sheet.get("id")), sheet);
            var projection = recognitionData.projection(sheets);
            for (String table : List.of("cad_room_candidates", "cad_info_point_candidates")) {
                projectCandidatePositions(table, floorId, primary, byId, projection, version);
            }
            projectRoomBoundaries(floorId, primary, projection, version);
        }
    }

    private void projectCandidatePositions(String table, long floor, long primary, Map<Long, Map<String, Object>> sheets,
                                            CadCoordinateProjection projection, long version) {
        var rows = jdbcTemplate.queryForList("""
            select id, source_sheet_id, source_x, source_y, coordinate_sheet_id, x_percent, y_percent, transform_version,
                review_protected, anchor_sheet_id, anchor_x_percent, anchor_y_percent
                from %s where floor_candidate_id = ? and coordinate_sheet_id is not null
                    and x_percent is not null and y_percent is not null order by id
            """.formatted(table), floor);
        for (var row : rows) {
            Long anchor = number(row.get("anchor_sheet_id"));
            double[] original;
            if (anchor != null && row.get("anchor_x_percent") instanceof Number x && row.get("anchor_y_percent") instanceof Number y) {
                original = new double[]{x.doubleValue(), y.doubleValue()};
            } else {
                anchor = number(row.get("coordinate_sheet_id"));
                Long source = number(row.get("source_sheet_id"));
                if (!bool(row.get("review_protected")) && Integer.valueOf(1).equals(row.get("transform_version"))
                    && source != null && sheets.containsKey(source) && row.get("source_x") != null && row.get("source_y") != null) {
                    anchor = source;
                    original = sourcePercent(row, parseBounds(sheets.get(source).get("bounds_json")));
                } else {
                    original = new double[]{decimal(row.get("x_percent")).doubleValue(), decimal(row.get("y_percent")).doubleValue()};
                }
                jdbcTemplate.update("update " + table + " set anchor_sheet_id = ?, anchor_x_percent = ?, anchor_y_percent = ? where id = ?",
                    anchor, original[0], original[1], row.get("id"));
            }
            if (!sheets.containsKey(anchor)) continue;
            var transform = projection.between(anchor, primary);
            double[] position = original;
            long coordinateSheet = anchor;
            if (transform != null) {
                try {
                    position = transform.apply(original);
                    coordinateSheet = primary;
                } catch (IllegalArgumentException outside) {
                    // The anchor remains on the original sheet. Readiness requires a valid main-sheet position.
                }
            }
            jdbcTemplate.update("""
                update %1$s set coordinate_sheet_id = ?, x_percent = ?, y_percent = ?, transform_version = ?, confirmed = false
                    where id = ? and (coordinate_sheet_id, x_percent, y_percent) is distinct from
                    (?::bigint, ?::numeric(8,4), ?::numeric(8,4))
                """.formatted(table), coordinateSheet, position[0], position[1], version, row.get("id"),
                coordinateSheet, position[0], position[1]);
        }
    }

    private void projectRoomBoundaries(long floor, long primary, CadCoordinateProjection projection, long version) {
        var rows = jdbcTemplate.queryForList("""
            select g.room_candidate_id, g.geometry::text, g.coordinate_sheet_id, g.anchor_geometry::text, g.anchor_sheet_id
                from cad_room_geometries g join cad_room_candidates r on r.id = g.room_candidate_id
                where r.floor_candidate_id = ? and g.geometry is not null
            """, floor);
        for (var row : rows) {
            long id = number(row.get("room_candidate_id"));
            Long anchor = number(row.get("anchor_sheet_id"));
            Object anchorGeometry = row.get("anchor_geometry");
            if (anchor == null) {
                anchor = number(row.get("coordinate_sheet_id"));
                anchorGeometry = row.get("geometry");
                jdbcTemplate.update("update cad_room_geometries set anchor_sheet_id = ?, anchor_geometry = ?::jsonb where room_candidate_id = ?",
                    anchor, anchorGeometry, id);
            }
            String geometry = safe(anchorGeometry);
            long sheet = anchor;
            var transform = projection.between(anchor, primary);
            if (transform != null && anchor != primary) {
                try {
                    var projected = CadCoordinateProjection.geometry(recognitionData.object(geometry), transform);
                    recognitionData.validateRoomPolygon(projected);
                    geometry = json(projected);
                    sheet = primary;
                } catch (IllegalArgumentException | ResponseStatusException outside) {
                    // An unprojectable boundary stays on its anchor sheet and requires manual resolution.
                }
            }
            if (jdbcTemplate.update("""
                update cad_room_geometries set geometry = ?::jsonb, coordinate_sheet_id = ?, transform_version = ?
                    where room_candidate_id = ? and (geometry, coordinate_sheet_id) is distinct from (?::jsonb, ?::bigint)
                """, geometry, sheet, version, id, geometry, sheet) > 0) {
                jdbcTemplate.update("update cad_room_candidates set confirmed = false where id = ?", id);
            }
        }
    }

    void synchronizeWorkingCoordinates(long jobId, long reviewVersion) {
        for (String table : List.of("cad_room_candidates", "cad_info_point_candidates")) {
            jdbcTemplate.update("""
                with working as (
                    select c.id,
                        (s.bounds_json->>'minX')::float8 + c.x_percent::float8 / 100 *
                            ((s.bounds_json->>'maxX')::float8 - (s.bounds_json->>'minX')::float8) as x,
                        (s.bounds_json->>'maxY')::float8 - c.y_percent::float8 / 100 *
                            ((s.bounds_json->>'maxY')::float8 - (s.bounds_json->>'minY')::float8) as y
                    from %1$s c join cad_floor_candidates f on f.id = c.floor_candidate_id
                    left join cad_import_sheets s on s.id = c.coordinate_sheet_id and s.id = f.primary_sheet_id
                        and s.job_id = c.job_id and s.floor_label = f.detected_label and s.selected
                        and c.x_percent is not null and c.y_percent is not null
                    where c.job_id = ?
                )
                update %1$s c set floor_x = w.x, floor_y = w.y,
                    transform_version = case when w.x is not null and w.y is not null then ? else null end
                from working w where c.id = w.id
                    and (c.floor_x, c.floor_y) is distinct from (w.x, w.y)
                """.formatted(table), jobId, reviewVersion);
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
            String classification = safe(row.get("proposedClassification"));
            if (!classification.isBlank()) {
                type = jdbcTemplate.queryForList("select base_category from room_types where code = ?", String.class, classification)
                    .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "房间分类不存在"));
            }
            jdbcTemplate.update(
                """
                    update cad_room_candidates c set proposed_classification = v.classification, proposed_code = v.code, proposed_name = v.name, proposed_room_type = v.type,
                        action = v.action, target_room_id = v.target, selected = v.selected, confirmed = v.confirmed,
                        x_percent = v.x, y_percent = v.y, coordinate_sheet_id = v.sheet, updated_at = now(),
                        anchor_sheet_id = case when (c.coordinate_sheet_id,c.x_percent,c.y_percent) is distinct from (v.sheet,v.x,v.y) then v.sheet else c.anchor_sheet_id end,
                        anchor_x_percent = case when (c.coordinate_sheet_id,c.x_percent,c.y_percent) is distinct from (v.sheet,v.x,v.y) then v.x else c.anchor_x_percent end,
                        anchor_y_percent = case when (c.coordinate_sheet_id,c.x_percent,c.y_percent) is distinct from (v.sheet,v.x,v.y) then v.y else c.anchor_y_percent end,
                        review_protected = c.review_protected or
                            (c.proposed_code, c.proposed_name, c.proposed_room_type, c.action, c.target_room_id, c.selected,
                             c.confirmed, c.x_percent, c.y_percent, c.coordinate_sheet_id, c.proposed_classification) is distinct from
                            (v.code, v.name, v.type, v.action, v.target, v.selected, v.confirmed, v.x, v.y, v.sheet, v.classification)
                    from (select ?::text code, ?::text name, ?::text type, ?::text action, ?::bigint target,
                        ?::boolean selected, ?::boolean confirmed, ?::numeric(8,4) x, ?::numeric(8,4) y, ?::bigint sheet, ?::text classification) v
                    where c.id = ? and c.job_id = ?
                    """,
                safe(row.get("proposedCode")), required(row.get("proposedName"), "房间名称不能为空"),
                type, action, number(row.get("targetRoomId")), bool(row.get("selected")), bool(row.get("confirmed")),
                coordinate(row.get("xPercent")), coordinate(row.get("yPercent")), number(row.get("coordinateSheetId")),
                classification.isBlank() ? null : classification, number(row.get("id")), jobId
            );
        }
    }

    private void updatePoints(Long jobId, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            String code = safe(row.get("proposedCode"));
            if ((!code.isBlank() && !INFO_POINT_CODE.matcher(code).matches()) || code.length() > 64) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点ID仅支持 64 位以内英文字母、数字和短横线");
            }
            String type = safe(row.get("serviceType"));
            if (!SERVICE_TYPES.contains(type) && !Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select exists(select 1 from info_point_types where code = ?)", Boolean.class, type))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点类型不合法");
            }
            String pointAction = action(row.get("action"));
            if ("MATCH".equals(pointAction)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前版本不支持把 CAD 点位覆盖关联到已有信息点，请选择新建或跳过");
            }
            jdbcTemplate.update(
                """
                    update cad_info_point_candidates c set proposed_code = v.code, service_type = v.type, room_candidate_id = v.room,
                        action = v.action, target_info_point_id = v.target, selected = v.selected, confirmed = v.confirmed,
                        x_percent = v.x, y_percent = v.y, coordinate_sheet_id = v.sheet, merged_into_id = v.merged, updated_at = now(),
                        anchor_sheet_id = case when (c.coordinate_sheet_id,c.x_percent,c.y_percent) is distinct from (v.sheet,v.x,v.y) then v.sheet else c.anchor_sheet_id end,
                        anchor_x_percent = case when (c.coordinate_sheet_id,c.x_percent,c.y_percent) is distinct from (v.sheet,v.x,v.y) then v.x else c.anchor_x_percent end,
                        anchor_y_percent = case when (c.coordinate_sheet_id,c.x_percent,c.y_percent) is distinct from (v.sheet,v.x,v.y) then v.y else c.anchor_y_percent end,
                        review_protected = c.review_protected or
                            (c.proposed_code, c.service_type, c.room_candidate_id, c.action, c.target_info_point_id, c.selected,
                             c.confirmed, c.x_percent, c.y_percent, c.coordinate_sheet_id, c.merged_into_id) is distinct from
                            (v.code, v.type, v.room, v.action, v.target, v.selected, v.confirmed, v.x, v.y, v.sheet, v.merged)
                    from (select ?::text code, ?::text type, ?::bigint room, ?::text action, ?::bigint target,
                        ?::boolean selected, ?::boolean confirmed, ?::numeric(8,4) x, ?::numeric(8,4) y,
                        ?::bigint sheet, ?::bigint merged) v
                    where c.id = ? and c.job_id = ?
                    """,
                code, type, number(row.get("roomCandidateId")), pointAction,
                number(row.get("targetInfoPointId")), bool(row.get("selected")), bool(row.get("confirmed")),
                coordinate(row.get("xPercent")), coordinate(row.get("yPercent")), number(row.get("coordinateSheetId")),
                number(row.get("mergedIntoId")), number(row.get("id")), jobId
            );
        }
    }

    private Map<String, Object> mappingEvidence(Long jobId, Long floorId) {
        return one("""
            select f.floor_key as "floorKey", f.proposed_floor_no as "proposedFloorNo", f.primary_sheet_id as "primarySheetId",
                f.target_floor_id as "targetFloorId", f.action, j.original_file_name as "originalFileName",
                (select count(*) from cad_floor_candidates where job_id=j.id) as total
            from cad_floor_candidates f join cad_import_jobs j on f.job_id=j.id where j.id=? and f.id=?
            """, jobId, floorId);
    }

    private String mappingSignature(Map<String, Object> mapping) {
        return CadReviewAssistance.mappingKey(mapping, mapping, integer(mapping.get("total")));
    }

    private List<String> validatePublishReadiness(Long jobId, Long buildingId) {
        return validatePublishReadiness(jobId, buildingId, pendingFloors(jobId));
    }

    private List<String> validatePublishReadiness(Long jobId, Long buildingId, List<Long> scope) {
        return validatePublishReadiness(jobId, buildingId, scope, new ArrayList<>());
    }

    private List<String> validatePublishReadiness(Long jobId, Long buildingId, List<Long> scope, List<Long> blockingPoints) {
        Long[] ids = scope.toArray(Long[]::new);
        List<String> issues = new ArrayList<>();
        List<Map<String, Object>> floors = jdbcTemplate.queryForList(
            """
                select f.*, f.floor_key as "floorKey", f.proposed_floor_no as "proposedFloorNo",
                    f.primary_sheet_id as "primarySheetId", f.target_floor_id as "targetFloorId",
                    j.original_file_name as "originalFileName",
                    (select preview_url from cad_import_sheets where job_id=j.id and id=f.primary_sheet_id) as "primaryUrl",
                    (select count(*) from cad_floor_candidates where job_id=j.id) as total
                from cad_floor_candidates f join cad_import_jobs j on j.id=f.job_id
                where f.job_id=? and f.id=any(?::bigint[])
                """, jobId, ids
        );
        if (floors.isEmpty()) {
            issues.add("至少选择一个楼层");
            return issues;
        }
        if (floorCodeChanges(jobId, List.of()).stream().anyMatch(c -> c.included() && scope.contains(c.floorId()))) {
            issues.add("已确认信息点的系统编号仍使用原楼层，请保存复核草稿后重新预览");
        }
        for (var plan : mapPlans(jobId)) {
            if (!scope.contains(number(plan.get("id")))) continue;
            String reason = mapIssue(plan);
            if (!reason.isBlank()) issues.add(plan.get("name") + " " + reason);
        }
        var capacity = floorCapacity(jobId, buildingId, scope);
        if (capacity.get("required") > capacity.get("configured")) {
            issues.add("楼栋设置 " + capacity.get("configured") + " 层，发布后将有 " + capacity.get("required") + " 层；请明确调整楼栋层数或跳过多余楼层");
        }
        for (Map<String, Object> floor : floors) {
            Long floorCandidateId = number(floor.get("id"));
            String mapping = mappingSignature(floor);
            if (!mapping.isEmpty() && !mapping.equals(floor.get("reviewed_mapping"))) {
                issues.add(floor.get("proposed_name") + " 文件名、识别楼层或发布楼层不一致，请核对目标楼层");
            }
            if (count("select count(*) from cad_room_candidates where floor_candidate_id=? and selected and confirmed and action='CREATE' and btrim(proposed_name) in ('', '待命名空间')", floorCandidateId) > 0) {
                issues.add(floor.get("proposed_name") + " 请为已确认的新房间命名或取消确认");
            }
            for (String table : List.of("cad_room_candidates", "cad_info_point_candidates")) {
                int unresolved = count("select count(*) from " + table + " where floor_candidate_id = ? and selected and confirmed and action <> 'SKIP' and (btrim(proposed_code) = '' or coordinate_sheet_id is distinct from ? or x_percent is null or y_percent is null)", floorCandidateId, floor.get("primary_sheet_id"));
                if (unresolved > 0) {
                    issues.add(floor.get("proposed_name") + " 有 " + unresolved + " 个" + (table.equals("cad_room_candidates") ? "房间" : "信息点") + "已确认但未配准到主图，或缺少编号");
                }
            }
            if (count("""
                select count(*) from cad_room_geometries g join cad_room_candidates r on r.id = g.room_candidate_id
                  where r.floor_candidate_id = ? and r.selected and r.confirmed and r.action <> 'SKIP' and g.geometry is not null
                    and g.coordinate_sheet_id is distinct from ?
                """, floorCandidateId, floor.get("primary_sheet_id")) > 0) {
                issues.add(floor.get("proposed_name") + " 有未配准到主图的房间边界");
            }
            if (count("select count(*) from cad_info_point_candidates p left join cad_info_point_candidates t on t.id = p.merged_into_id where p.floor_candidate_id = ? and p.merged_into_id is not null and t.confirmed and (p.id = t.id or p.action <> 'SKIP' or t.floor_candidate_id <> p.floor_candidate_id or t.action <> 'CREATE' or t.selected = false or t.merged_into_id is not null)", floorCandidateId) > 0) {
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
                    where sheet.id = ? and sheet.job_id = ? and sheet.selected = true and sheet.plan_sheet
                      and sheet.floor_label = ? and nullif(btrim(sheet.preview_url),'') is not null
                    """,
                floor.get("primary_sheet_id"), jobId, floor.get("detected_label")
            ) == 0) {
                issues.add(floor.get("proposed_name") + " 未选择主户型图或缺少平面图文件");
            } else {
                String issue = recognitionData.previewIssue(safe(floor.get("primaryUrl")));
                if (!issue.isBlank()) issues.add(floor.get("proposed_name") + " " + issue + "，请先修复底图");
            }
            int duplicateRoomCodes = count(
                """
                    select count(*) from (
                        select lower(proposed_code) from cad_room_candidates
                        where floor_candidate_id = ? and selected and confirmed and action = 'CREATE'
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
                    where floor_candidate_id = ? and selected and confirmed and action = 'MATCH' and target_room_id is null
                    """, floorCandidateId
            );
            if (unresolvedRooms > 0) {
                issues.add(floor.get("proposed_name") + " 有 " + unresolvedRooms + " 个房间未匹配");
            }
            List<Map<String, Object>> selectedRooms = jdbcTemplate.queryForList(
                "select id, proposed_code, proposed_name, proposed_room_type, source_text, action, target_room_id from cad_room_candidates "
                    + "where floor_candidate_id = ? and selected and confirmed and action <> 'SKIP'",
                floorCandidateId
            );
            for (Map<String, Object> room : selectedRooms) {
                String name = safe(room.get("proposed_name"));
                if ("CREATE".equals(room.get("action")) && name.equals(safe(room.get("source_text")))
                    && ROOM_MEASUREMENT.matcher(name).matches()) {
                    issues.add(floor.get("proposed_name") + " / " + room.get("proposed_code") + " “" + name + "”疑似面积或标高，请改名、取消确认或移出清单");
                }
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
        }
        // Count duplicate IDs only within the confirmed write set, even on a multi-floor preview.
        var conflicts = jdbcTemplate.queryForList("""
            with points as (
                select p.*, f.proposed_name as floor_name, f.display_order,
                       count(*) over (partition by p.proposed_code) as occurrences
                from cad_info_point_candidates p join cad_floor_candidates f on f.id=p.floor_candidate_id
                where p.job_id=? and f.id=any(?::bigint[]) and f.selected and f.action<>'SKIP'
                  and p.selected and p.confirmed and p.action='CREATE'
            )
            select p.id, p.floor_name, p.proposed_code,
                case when r.id is null or not r.confirmed or not r.selected or r.action='SKIP' then '未关联已确认房间'
                     when r.floor_candidate_id<>p.floor_candidate_id then '错误关联到其他楼层房间'
                     when p.occurrences>1 then '本次入账编号重复'
                     when ip.id is not null then '台账 ID 已存在' end as reason
            from points p left join cad_room_candidates r on r.id=p.room_candidate_id
            left join info_points ip on ip.code=p.proposed_code
            where r.id is null or not r.confirmed or not r.selected or r.action='SKIP'
               or r.floor_candidate_id<>p.floor_candidate_id or p.occurrences>1 or ip.id is not null
            order by p.display_order, p.id
            """, jobId, ids);
        if (!conflicts.isEmpty()) {
            issues.add("有 " + conflicts.size() + " 个已确认信息点需要处理，请核对房间、修改编号或取消确认（最多展示 20 个）");
            for (var point : conflicts.stream().limit(20).toList()) {
                blockingPoints.add(number(point.get("id")));
                issues.add(point.get("floor_name") + " / " + point.get("proposed_code") + " · " + point.get("reason"));
            }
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
                       job.dxf_version as "dxfVersion", job.source_format as "sourceFormat", job.drawing_scope as "drawingScope",
                       job.status, job.progress, job.review_version as "reviewVersion", job.summary_json as summary,
                       (job.status in ('PARSING','FAILED','CANCELLED') and job.v2_result_token::text=job.parse_token) as "earlyReview",
                       job.error_message as "errorMessage", job.uploaded_by as "uploadedBy",
                       job.reviewed_by as "reviewedBy", job.reviewed_at as "reviewedAt",
                       job.published_by as "publishedBy", job.published_at as "publishedAt",
                       job.created_at as "createdAt", job.updated_at as "updatedAt"
                from cad_import_jobs job join buildings b on b.id = job.building_id
                where job.deleted_at is null and job.id = ?
                """, id
        );
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD 导入任务不存在");
        }
        return rows.get(0);
    }

    Map<String, Object> lockJob(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select job.id, job.job_no as "jobNo", job.building_id as "buildingId",
                       b.code as "buildingCode", job.checksum_sha256 as "checksumSha256",
                       job.source_file_url as "sourceFileUrl", job.status, job.parse_token as "parseToken", job.v2_result_token::text as "resultToken", job.progress, job.review_version as "reviewVersion"
                from cad_import_jobs job join buildings b on b.id = job.building_id
                where job.deleted_at is null and job.id = ? for update of job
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

    String validateDxf(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty() || file.getSize() > properties.getMaxFileSizeBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CAD 文件为空或超过上传大小限制");
        }
        String extension = safe(StringUtils.getFilenameExtension(file.getOriginalFilename())).toLowerCase(Locale.ROOT);
        String signature;
        try (InputStream input = file.getInputStream()) {
            signature = new String(input.readNBytes(4096), java.nio.charset.StandardCharsets.UTF_8);
        }
        if ("dwg".equals(extension) && Pattern.compile("^AC10[0-9]{2}").matcher(signature).find()) {
            return "DWG";
        }
        if ("dxf".equals(extension)) {
            if (signature.startsWith("AutoCAD Binary DXF\r\n" + (char) 26 + (char) 0)) {
                return "BINARY_DXF";
            }
            if (ASCII_DXF_HEADER.matcher(signature).lookingAt()) {
                return "ASCII_DXF";
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文件内容与 DWG/DXF 扩展名不匹配");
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

    // Compare the entire generated ID, never replace a substring of a manually entered ID.
    private String floorToken(Long no) {
        return no == null || no == 0 ? "" : no < 0 ? "B" + -no : "F" + no;
    }

    private String generatedPointCode(String building, String floor, String type, String local) {
        return normalizeCode(building + "-" + floor + "-" + typeCode(type) + "-" + local);
    }

    private record FloorCodeChange(long floorId, long pointId, String code, boolean included) {}

    private List<FloorCodeChange> floorCodeChanges(long jobId, List<Map<String, Object>> edits) {
        Map<Long, String> targets = new LinkedHashMap<>();
        for (var edit : edits) targets.put(number(edit.get("id")), floorToken(number(edit.get("proposedFloorNo"))));
        var changes = new ArrayList<FloorCodeChange>();
        jdbcTemplate.query("""
            select p.id, p.proposed_code, p.service_type, p.cad_local_id, b.code, f.floor_key, f.proposed_floor_no, f.id,
                   p.confirmed and p.selected and p.action='CREATE'
            from cad_info_point_candidates p join cad_floor_candidates f on f.id=p.floor_candidate_id
            join cad_import_jobs j on j.id=p.job_id join buildings b on b.id=j.building_id
            where p.job_id=? and p.source_sheet_id is not null and nullif(p.cad_local_id,'') is not null
              and not exists (select 1 from cad_entity_bindings e where e.job_id=p.job_id
                  and e.candidate_type='FLOOR' and e.candidate_id=f.id)
            """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                String previous = floorToken(number(rs.getObject(7)));
                String target = targets.getOrDefault(rs.getLong(8), previous);
                if (target.isEmpty()) return;
                String building = rs.getString(5), type = rs.getString(3), local = rs.getString(4);
                String current = rs.getString(2);
                String next = generatedPointCode(building, target, type, local);
                if (!next.equals(current) && (current.equals(generatedPointCode(building, rs.getString(6), type, local))
                        || !previous.isEmpty() && current.equals(generatedPointCode(building, previous, type, local)))) {
                    changes.add(new FloorCodeChange(rs.getLong(8), rs.getLong(1), next, rs.getBoolean(9)));
                }
            }, jobId);
        return changes;
    }

    private void prepareFloorCodes(Map<String, Object> job, List<Map<String, Object>> edits, Long scope, Set<String> codes) {
        for (var floor : list(job.get("floors"))) {
            if (!Objects.equals(number(floor.get("id")), scope)) continue;
            var edited = edits.stream().filter(f -> Objects.equals(number(f.get("id")), scope)).findFirst().orElse(floor);
            Long no = number(edited.getOrDefault("proposedFloorNo", floor.get("proposedFloorNo")));
            if (no == null || no == 0) return;
            String target = floorToken(no);
            String source = safe(floor.get("floorKey"));
            if (target.equals(source)) return;
            String building = safe(job.get("buildingCode"));
            for (var point : list(floor.get("points"))) {
                String local = safe(point.get("cadLocalId"));
                if (local.isBlank() || Boolean.TRUE.equals(point.get("confirmed")) || Boolean.TRUE.equals(point.get("reviewProtected"))) continue;
                String type = safe(point.get("serviceType"));
                String original = generatedPointCode(building, source, type, local);
                String next = generatedPointCode(building, target, type, local);
                if (!original.equals(next) && original.equals(point.get("proposedCode"))) {
                    point.put("generatedCode", original);
                    point.put("targetCode", next);
                    codes.add(next);
                }
            }
        }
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
