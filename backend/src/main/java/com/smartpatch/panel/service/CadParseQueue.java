package com.smartpatch.panel.service;

import java.io.IOException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.CadImportProperties;
import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class CadParseQueue {
    private static final Set<String> REPARSEABLE = Set.of("UPLOADED", "FAILED", "CANCELLED", "NEEDS_REVIEW", "READY_TO_PUBLISH");
    private static final Set<String> REVIEWABLE = Set.of("NEEDS_REVIEW", "READY_TO_PUBLISH");
    private static final long QUEUE_LOCK = 0x535050434144L;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final CadImportProperties properties;
    private final CadImportService imports;
    private final CadRecognitionData recognition;
    private final NmsOperationAuditService audit;

    public record Run(long id, long jobId, String token, String previousStatus, Map<String, Object> snapshot,
                      boolean cancelled) {
        public boolean repair() {
            return snapshot.containsKey("repairSheetId");
        }
        public boolean local() {
            return snapshot.get("selection") != null;
        }
    }

    @Transactional
    public void enqueue(Long id, Map<String, Object> regions, Map<String, Object> selection, String operator) {
        reserveCapacity();
        enqueueReserved(id, regions, selection, operator, null);
    }

    @Transactional(rollbackFor = IOException.class)
    public Map<String, Object> upload(Long buildingId, MultipartFile file, String operator) throws IOException {
        return upload(buildingId, file, operator, List.of());
    }

    @Transactional(rollbackFor = IOException.class)
    public Map<String, Object> upload(Long buildingId, MultipartFile file, String operator, List<Integer> floors) throws IOException {
        reserveCapacity();
        long id = ((Number) imports.create(buildingId, file, operator).get("id")).longValue();
        enqueueReserved(id, null, null, operator, floors);
        return imports.jobMetadata(id);
    }

    private void reserveCapacity() {
        jdbc.queryForList("select pg_advisory_xact_lock(?)", QUEUE_LOCK);
        int waiting = jdbc.queryForObject("select count(*) from cad_parse_runs where status = 'QUEUED'", Integer.class);
        if (waiting >= properties.getQueueCapacity()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "CAD 队列已满，请稍后重试");
        }
    }

    @Transactional
    public void retry(Long id, String operator, List<Integer> floors) {
        reserveCapacity();
        enqueueReserved(id, null, null, operator, floors);
    }

    private void enqueueReserved(Long id, Map<String, Object> regions, Map<String, Object> selection, String operator,
                                 List<Integer> floors) {
        enqueueReserved(id, regions, selection, operator, floors, null, imports.lockJob(id));
    }

    @Transactional
    public void repairPreview(Long id, long sheetId, long reviewVersion, String operator) {
        reserveCapacity();
        var job = imports.lockJob(id);
        imports.checkReviewVersion(job, Map.of("reviewVersion", reviewVersion));
        if (!REVIEWABLE.contains(job.get("status"))) throw CadRecognitionData.conflict("当前任务不能修复底图");
        imports.repairableSheet(id, sheetId);
        enqueueReserved(id, null, null, operator, List.of(), sheetId, job);
        audit.log(operator, "CAD_PREVIEW_REPAIR", "CAD_IMPORT_JOB", id, Map.of("sheetId", sheetId),
            "SUCCESS", "已提交底图修复任务");
    }

    private void enqueueReserved(Long id, Map<String, Object> regions, Map<String, Object> selection, String operator,
                                 List<Integer> floors, Long repairSheetId, Map<String, Object> job) {
        if (repairSheetId == null && imports.partiallyPublished(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已有楼层更新到台账，请新建任务重新识别");
        }
        String previousStatus = job.get("status").toString();
        if (!REPARSEABLE.contains(previousStatus) || (selection != null && !REVIEWABLE.contains(previousStatus))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前任务状态不能重新识别");
        }
        if (selection != null) {
            imports.checkReviewVersion(job, selection);
        }
        long buildingId = ((Number) job.get("buildingId")).longValue();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        if (floors != null && (floors.size() > 80 || floors.stream().anyMatch(n -> n == null || n == 0)
            || floors.stream().distinct().count() != floors.size())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "楼层号不能为零或重复，最多选择 80 层");
        }
        var previous = jdbc.queryForList("""
            select parse_token::text as token, snapshot->'floorNumbers' as scope from cad_parse_runs
            where job_id=? and not jsonb_exists(snapshot, 'selection') and not jsonb_exists(snapshot, 'repairSheetId') order by id desc limit 1
            """, id);
        if (repairSheetId != null) {
            snapshot.put("repairSheetId", repairSheetId);
        } else if (!previous.isEmpty()) {
            var prior = previous.get(0);
            snapshot.put("resumeToken", prior.get("token").toString());
            if (floors == null && regions == null && selection == null && prior.get("scope") != null) {
                try { floors = mapper.readValue(prior.get("scope").toString(), new TypeReference<List<Integer>>() {}); }
                catch (IOException invalid) { throw new IllegalStateException("原识别楼层范围无效", invalid); }
            }
        }
        if (floors != null && !floors.isEmpty()) snapshot.put("floorNumbers", floors);
        snapshot.put("regions", regions == null ? imports.manualRegions(id) : imports.prepareRegions(id, job, regions, operator));
        snapshot.put("recognitionRules", imports.recognitionRules(id));
        snapshot.put("symbolTemplates", recognition.symbolSnapshot(buildingId));
        snapshot.put("layerProfiles", recognition.layerSnapshot(id, buildingId));
        boolean pointsOnly = selection != null && Boolean.TRUE.equals(selection.get("pointsOnly"));
        snapshot.put("recognitionOptions", Map.of("detectRooms", !pointsOnly, "detectInformationPoints", true,
            "detectCabinets", !pointsOnly, "detectRoutes", !pointsOnly, "detectLegends", true, "enableImageMatching", true));
        if (selection != null) {
            snapshot.put("selection", recognition.validateSelection(id, selection));
        }
        String token = UUID.randomUUID().toString();
        String json = recognition.json(snapshot);
        if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 4 * 1024 * 1024 - 4096) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "识别规则与模板快照超过可传输上限");
        }
        jdbc.update("""
            insert into cad_parse_runs(job_id, parse_token, status, previous_status, snapshot)
                values (?, ?::uuid, 'QUEUED', ?, ?::jsonb)
            """, id, token, previousStatus, json);
        jdbc.update("""
            update cad_import_jobs set parse_token = ?, status = 'QUEUED', progress = 5,
                review_version = review_version + 1, error_message = null, updated_at = now()
                where id = ?
            """, token, id);
    }

    @Transactional
    public Run claimOrResume() {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select pg_try_advisory_xact_lock(?)", Boolean.class, QUEUE_LOCK))) {
            return null;
        }
        List<Run> active = running(false);
        if (!active.isEmpty()) {
            return active.get(0);
        }
        var waiting = jdbc.queryForList("""
            select r.id, r.job_id from cad_parse_runs r join cad_import_jobs j on j.id = r.job_id
                where r.status = 'QUEUED' order by r.queued_at, r.id limit 1 for update of j
            """);
        if (waiting.isEmpty()) {
            return null;
        }
        var next = waiting.get(0);
        int updated = jdbc.update("""
            update cad_parse_runs set status = 'RUNNING', started_at = clock_timestamp()
                where id = ? and status = 'QUEUED'
            """, next.get("id"));
        if (updated != 1) {
            return null;
        }
        jdbc.update("update cad_import_jobs set status = 'PARSING', progress = 8, updated_at = now() where id = ?", next.get("job_id"));
        return running(false).get(0);
    }

    public Run active() {
        var rows = running(false);
        return rows.isEmpty() ? null : rows.get(0);
    }

    boolean leaseExpired(Run run) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from cad_parse_runs where id = ? and status = 'RUNNING'
                and greatest(started_at, heartbeat_at) < clock_timestamp() - interval '11 minutes')
            """, Boolean.class, run.id()));
    }

    private List<Run> running(boolean lock) {
        return jdbc.query("""
            select id, job_id, parse_token::text, previous_status, snapshot::text, cancel_requested
                from cad_parse_runs where status = 'RUNNING'
            """ + (lock ? " for update" : ""), (rs, index) -> new Run(
            rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), recognition.object(rs.getString(5)), rs.getBoolean(6)
        ));
    }

    @Transactional
    public void cancel(Long id, String operator) {
        var job = imports.lockJob(id);
        var current = jdbc.queryForList("""
            select id, status, previous_status, (jsonb_exists(snapshot, 'selection') or jsonb_exists(snapshot, 'repairSheetId')) as local_attempt
                from cad_parse_runs where job_id = ? and status in ('QUEUED', 'RUNNING') for update
            """, id);
        if (current.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "此任务已结束或尚未入队");
        }
        var row = current.get(0);
        boolean waiting = "QUEUED".equals(row.get("status"));
        if (waiting) {
            jdbc.update("update cad_parse_runs set status = 'CANCELLED', cancel_requested = true, finished_at = now() where id = ?", row.get("id"));
            setEndStatus(id, Boolean.TRUE.equals(row.get("local_attempt")) ? row.get("previous_status").toString() : "CANCELLED", "识别任务已取消");
        } else {
            jdbc.update("update cad_parse_runs set cancel_requested = true where id = ?", row.get("id"));
        }
        audit.log(operator, "CAD_PARSE_CANCEL", "CAD_IMPORT_JOB", id, Map.of("status", job.get("status")), "SUCCESS", "管理员已请求取消");
    }

    @Transactional
    public void progress(Run run, Map<String, Object> stage, Instant heartbeat) {
        if (stage.isEmpty() && heartbeat == null) {
            return;
        }
        imports.lockJob(run.jobId());
        jdbc.update("""
            update cad_parse_runs set stage = case when ? then stage else ?::jsonb end,
                heartbeat_at = greatest(heartbeat_at, ?::timestamptz) where id = ? and status = 'RUNNING'
            """, stage.isEmpty(), recognition.json(stage), heartbeat == null ? null : heartbeat.toString(), run.id());
        if (stage.get("progress") instanceof Number n && n.intValue() >= 8 && n.intValue() <= 97) {
            jdbc.update("""
                update cad_import_jobs set progress = greatest(progress, ?)
                    where id = ? and parse_token = ? and status = 'PARSING'
                """, n.intValue(), run.jobId(), run.token());
        }
    }

    @Transactional
    public void complete(Run run, Map<String, Object> result) {
        var job = imports.lockJob(run.jobId());
        Run active = running(true).stream().filter(r -> r.id() == run.id()).findFirst().orElse(null);
        if (active == null || !Objects.equals(job.get("parseToken"), active.token())) {
            return;
        }
        if (active.cancelled()) {
            finish(active, "CANCELLED", "识别任务已取消");
            return;
        }
        if (active.repair()) {
            long sheet = ((Number) active.snapshot().get("repairSheetId")).longValue();
            imports.repairPreview(active.jobId(), sheet, result);
            recognition.saveRunReport(run.id(), Map.of("summary", Map.of("repairedSheetId", sheet)));
        } else if (run.local()) {
            recognition.saveRunReport(run.id(), result);
            setEndStatus(run.jobId(), run.previousStatus(), null);
        } else {
            if (run.snapshot().get("floorNumbers") instanceof List<?> requested && !requested.isEmpty()) {
                var completed = CadRecognitionData.rows(result.get("sheets")).stream()
                    .filter(s -> Boolean.TRUE.equals(s.get("primary")) && s.get("floorNo") instanceof Number)
                    .map(s -> ((Number) s.get("floorNo")).intValue()).collect(java.util.stream.Collectors.toSet());
                if (!completed.equals(Set.copyOf(requested))) {
                    throw new IllegalStateException("转换结果与指定楼层范围不一致，未保存候选");
                }
                result.put("requestedFloors", requested);
            }
            result.put("recognitionRegions", run.snapshot().getOrDefault("regions", List.of()));
            imports.saveParseResult(run.jobId(), run.token(), result);
            recognition.saveRunReport(run.id(), result);
        }
        jdbc.update("update cad_parse_runs set status = 'SUCCEEDED', finished_at = now() where id = ?", run.id());
    }

    @Transactional
    public void fail(Run run, String message) {
        imports.lockJob(run.jobId());
        running(true).stream().filter(row -> row.id() == run.id()).findFirst().ifPresent(active ->
            finish(active, active.cancelled() ? "CANCELLED" : "FAILED", active.cancelled() ? "识别任务已取消" : message)
        );
    }

    private void finish(Run run, String status, String error) {
        if ("FAILED".equals(status)) {
            log.warn("CAD parse failed jobId={} runId={} local={} see=cad_parse_runs.error_message", run.jobId(), run.id(), run.local());
        }
        String message = error == null ? null : error.substring(0, Math.min(1800, error.length()));
        jdbc.update("update cad_parse_runs set status = ?, error_message = ?, finished_at = now() where id = ?", status, message, run.id());
        setEndStatus(run.jobId(), run.local() || run.repair() ? run.previousStatus() : status, message);
    }

    private void setEndStatus(long jobId, String status, String message) {
        jdbc.update("""
            update cad_import_jobs set status = ?, error_message = ?, progress =
                case ? when 'READY_TO_PUBLISH' then 80 when 'NEEDS_REVIEW' then 65 else progress end, updated_at = now()
                where id = ?
            """, status, message, status, jobId);
    }

    public Map<String, Object> progress(long id) {
        var result = jdbc.queryForList("""
            select j.status, j.progress, (select count(*) from cad_floor_candidates where job_id=j.id) as "storedFloors",
                r.status as "runStatus", r.parse_token::text as "parseToken",
                r.queued_at as "queuedAt", r.started_at as "startedAt", r.heartbeat_at as "heartbeatAt",
                r.finished_at as "finishedAt", r.cancel_requested as "cancelRequested",
                r.error_message as "errorMessage", coalesce(r.stage, '{}'::jsonb)::text as stage,
                case when r.status = 'QUEUED' then (select count(*) from cad_parse_runs q where q.status = 'QUEUED'
                    and (q.queued_at, q.id) <= (r.queued_at, r.id)) end as "queuePosition"
            from cad_import_jobs j left join cad_parse_runs r on r.job_id = j.id and r.parse_token::text = j.parse_token
            where j.id = ? and j.deleted_at is null
            """, id);
        if (result.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD 任务不存在");
        }
        var row = result.get(0);
        row.put("stage", recognition.object(row.get("stage").toString()));
        return row;
    }

    public byte[] sheetPreview(long id, String token, int index) throws IOException {
        var run = progress(id);
        if (!token.equals(run.get("parseToken")) || !(run.get("stage") instanceof Map<?, ?> stage)
            || !(stage.get("completed") instanceof List<?> done) || done.stream().noneMatch(entry ->
                entry instanceof Map<?, ?> row && row.get("index") instanceof Number n && n.intValue() == index)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该图框尚未完成或执行批次已变化");
        }
        var path = recognition.resultArtifact(recognition.runDirectory(id, token),
            "sheet-%03d.svg".formatted(index), "sheet-[0-9]{3}\\.svg");
        return java.nio.file.Files.readAllBytes(path);
    }

    public List<Map<String, Object>> list() {
        return jdbc.queryForList("""
            select job_id as "jobId", status, queued_at as "queuedAt", started_at as "startedAt",
                cancel_requested as "cancelRequested" from cad_parse_runs where status in ('RUNNING', 'QUEUED')
                order by case status when 'RUNNING' then 0 else 1 end, queued_at, id
            """);
    }
}
