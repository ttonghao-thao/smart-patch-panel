package com.smartpatch.panel.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Calculates review suggestions only. The normal versioned review endpoint persists accepted drafts. */
final class CadReviewAssistance {
    /** Candidates below the highest level whose symbol and identifier evidence still agree. */
    static final String SUGGESTED = "SUGGESTED";
    private static final Set<String> OPERATIONS = Set.of("MATCH_FLOORS", "MATCH_ROOMS", "ASSIGN_ROOM", "CONFIRM_ROOMS", "CONFIRM_POINTS", "CONFIRM_ALL");
    private static final Set<String> FLOOR_FIELDS = Set.of("proposedName", "proposedFloorNo", "action", "targetFloorId", "primarySheetId", "selected");
    private static final Set<String> ROOM_FIELDS = Set.of("proposedCode", "proposedName", "proposedRoomType", "action", "targetRoomId", "selected", "confirmed", "xPercent", "yPercent", "coordinateSheetId");
    private static final Set<String> POINT_FIELDS = Set.of("proposedCode", "serviceType", "roomCandidateId", "action", "selected", "confirmed", "xPercent", "yPercent", "coordinateSheetId", "mergedIntoId");
    /** Methods proving that a recognized symbol stands behind a point identifier. */
    private static final Set<String> SYMBOL_METHODS = Set.of("BLOCK_TEMPLATE", "NAMED_BLOCK", "VECTOR_TEMPLATE",
        "IMAGE_TEMPLATE", "LAYER_GLYPH", "BLOCK_IDENTIFIER");

    /** The code lets a reviewer select every candidate held back for the same reason. */
    private record Issue(String code, String message) { }

    static Map<String, Object> preview(Map<String, Object> job, Map<String, Object> request,
                                     List<Map<String, Object>> existingFloors, List<Map<String, Object>> existingRooms,
                                     Set<String> existingCodes) {
        String operation = string(request.get("operation"));
        if (!OPERATIONS.contains(operation)) throw bad("不支持的复核辅助操作");
        Map<String, Object> draft = object(request.get("draft"));
        List<Map<String, Object>> floors = copyRows(rows(job.get("floors")));
        List<Map<String, Object>> rooms = new ArrayList<>(), points = new ArrayList<>();
        for (var floor : floors) {
            for (var room : copyRows(rows(floor.get("rooms")))) { room.put("floorCandidateId", floor.get("id")); rooms.add(room); }
            for (var point : copyRows(rows(floor.get("points")))) { point.put("floorCandidateId", floor.get("id")); points.add(point); }
        }
        overlay(floors, rows(draft.get("floors")), FLOOR_FIELDS);
        overlay(rooms, rows(draft.get("rooms")), ROOM_FIELDS);
        overlay(points, rows(draft.get("points")), POINT_FIELDS);
        List<Map<String, Object>> sheets = copyRows(rows(job.get("sheets")));
        overlay(sheets, rows(draft.get("sheets")), Set.of("selected"));
        var changes = new ArrayList<Map<String, Object>>();
        var skipped = new ArrayList<Map<String, Object>>();
        Long scope = id(request.get("floorCandidateId"));
        if (!Set.of("MATCH_FLOORS", "CONFIRM_ALL").contains(operation)
            && (scope == null || floors.stream().noneMatch(f -> Objects.equals(id(f.get("id")), scope)))) throw bad("请选择有效楼层");
        Set<Long> requestedPoints = new HashSet<>();
        if (request.get("pointIds") instanceof List<?> ids) for (Object value : ids) requestedPoints.add(id(value));
        if (Set.of("ASSIGN_ROOM", "CONFIRM_POINTS").contains(operation)) {
            if (requestedPoints.isEmpty()) throw bad("请先选择需要处理的信息点");
            if (requestedPoints.stream().anyMatch(value -> points.stream().noneMatch(p -> Objects.equals(id(p.get("id")), value) && Objects.equals(id(p.get("floorCandidateId")), scope)))) throw bad("所选信息点不属于当前楼层");
        }
        Map<String, Object> assignedRoom = rooms.stream().filter(r -> Objects.equals(id(r.get("id")), id(request.get("roomCandidateId"))) && Objects.equals(id(r.get("floorCandidateId")), scope)).findFirst().orElse(null);
        if ("ASSIGN_ROOM".equals(operation) && (assignedRoom == null || !active(assignedRoom))) throw bad("请选择当前楼层纳入发布的房间候选");
        int unchanged = 0;
        for (var floor : floors) {
            if (scope != null && !Objects.equals(id(floor.get("id")), scope) && !Set.of("MATCH_FLOORS", "CONFIRM_ALL").contains(operation)) continue;
            if ("MATCH_FLOORS".equals(operation)) {
                if (!active(floor) || !"CREATE".equals(floor.get("action"))) { unchanged++; continue; }
                var matches = existingFloors.stream().filter(f -> Objects.equals(id(f.get("floorNo")), id(floor.get("proposedFloorNo")))).toList();
                if (matches.size() != 1) { skip(skipped, "FLOOR", floor, new Issue("FLOOR_NO_UNIQUE_MATCH", "没有唯一的同号已有楼层，保留当前处理方式")); continue; }
                var target = matches.get(0);
                boolean occupied = floors.stream().anyMatch(f -> active(f) && !Objects.equals(f.get("id"), floor.get("id"))
                    && (("MATCH".equals(f.get("action")) && Objects.equals(id(f.get("targetFloorId")), id(target.get("id"))))
                        || Objects.equals(id(f.get("proposedFloorNo")), id(floor.get("proposedFloorNo")))));
                if (occupied) { skip(skipped, "FLOOR", floor, new Issue("FLOOR_SHARED_TARGET", "多个候选指向同一楼层，请人工处理")); continue; }
                change(changes, "FLOOR", floor, Map.of("action", "MATCH", "targetFloorId", target.get("id"), "proposedFloorNo", target.get("floorNo")), "关联已有楼层：" + target.get("name"));
                for (var room : rooms) if (Objects.equals(room.get("floorCandidateId"), floor.get("id"))) resetConfirmation(changes, "ROOM", room, "楼层关联变化，需要重新确认");
                for (var point : points) if (Objects.equals(point.get("floorCandidateId"), floor.get("id"))) resetConfirmation(changes, "POINT", point, "楼层关联变化，需要重新确认");
                continue;
            }
            Issue floorIssue = floorIssue(floor, floors, sheets, existingFloors);
            List<Map<String, Object>> floorRooms = rooms.stream().filter(r -> Objects.equals(r.get("floorCandidateId"), floor.get("id"))).toList();
            if (Set.of("MATCH_ROOMS", "CONFIRM_ROOMS", "CONFIRM_ALL").contains(operation)) {
                for (var room : floorRooms) {
                    if (!active(room)) { unchanged++; continue; }
                    if (floorIssue != null) { skip(skipped, "ROOM", room, floorIssue); continue; }
                    if ("MATCH_ROOMS".equals(operation)) {
                        if (!"CREATE".equals(room.get("action"))) { unchanged++; continue; }
                        if (!"MATCH".equals(floor.get("action"))) { skip(skipped, "ROOM", room, new Issue("FLOOR_NOT_LINKED", "请先关联已有楼层")); continue; }
                        var targets = existingRooms.stream().filter(r -> Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId")))).toList();
                        var matches = targets.stream().filter(r -> normalized(r.get("code")).equals(normalized(room.get("proposedCode")))).toList();
                        boolean byCode = !matches.isEmpty();
                        if (matches.isEmpty()) matches = targets.stream().filter(r -> normalized(r.get("name")).equals(normalized(room.get("proposedName")))).toList();
                        if (matches.size() != 1 || !Objects.equals(matches.get(0).get("candidateRoomType"), room.get("proposedRoomType"))) {
                            skip(skipped, "ROOM", room, new Issue("ROOM_NO_UNIQUE_MATCH", "未找到编号或名称唯一且类型一致的已有房间")); continue;
                        }
                        var target = matches.get(0);
                        String matchingField = byCode ? "proposedCode" : "proposedName";
                        if (floorRooms.stream().anyMatch(r -> active(r) && !Objects.equals(r.get("id"), room.get("id")) && normalized(r.get(matchingField)).equals(normalized(room.get(matchingField))))) {
                            skip(skipped, "ROOM", room, new Issue("ROOM_SHARED_MATCH", "多个候选与同一已有房间匹配，请人工核对")); continue;
                        }
                        if (floorRooms.stream().anyMatch(r -> active(r) && Objects.equals(id(r.get("targetRoomId")), id(target.get("id"))))) {
                            skip(skipped, "ROOM", room, new Issue("ROOM_TARGET_IN_USE", "已有候选关联此房间，请核对是否重复")); continue;
                        }
                        change(changes, "ROOM", room, Map.of("action", "MATCH", "targetRoomId", target.get("id"), "confirmed", false), "关联已有房间：" + target.get("name") + "（" + target.get("code") + "）");
                        for (var point : points) if (Objects.equals(id(point.get("roomCandidateId")), id(room.get("id")))) resetConfirmation(changes, "POINT", point, "所属房间关联变化，需要重新确认");
                    } else {
                        Issue reason = roomIssue(room, floor, floorRooms, existingRooms);
                        if (reason != null) skip(skipped, "ROOM", room, reason);
                        else if (Boolean.TRUE.equals(room.get("confirmed"))) unchanged++;
                        else confirm(changes, "ROOM", room, "位置、编号及处理方式符合批量确认条件");
                    }
                }
            }
            if (Set.of("ASSIGN_ROOM", "CONFIRM_POINTS", "CONFIRM_ALL").contains(operation)) {
                for (var point : points) {
                    if (!Objects.equals(point.get("floorCandidateId"), floor.get("id"))) continue;
                    if (!"CONFIRM_ALL".equals(operation) && !requestedPoints.contains(id(point.get("id")))) continue;
                    if (!active(point) || !"CREATE".equals(point.get("action"))) { unchanged++; continue; }
                    if (floorIssue != null) { skip(skipped, "POINT", point, floorIssue); continue; }
                    if ("ASSIGN_ROOM".equals(operation)) {
                        change(changes, "POINT", point, Map.of("roomCandidateId", assignedRoom.get("id"), "confirmed", false), "所属房间改为：" + assignedRoom.get("proposedName"));
                        continue;
                    }
                    Issue reason = pointIssue(point, floor, floorRooms, points, floors, existingCodes, existingRooms);
                    if (reason != null) skip(skipped, "POINT", point, reason);
                    else if (Boolean.TRUE.equals(point.get("confirmed"))) unchanged++;
                    else confirm(changes, "POINT", point, "已分配有效房间，位置及编号符合批量确认条件");
                }
            }
        }
        return Map.of("reviewVersion", job.get("reviewVersion"), "operation", operation, "changes", changes, "skipped", skipped,
            "unchanged", unchanged, "suggested", (int) changes.stream().filter(change -> SUGGESTED.equals(change.get("tier"))).count());
    }

    private static Issue floorIssue(Map<String, Object> floor, List<Map<String, Object>> floors, List<Map<String, Object>> sheets, List<Map<String, Object>> existing) {
        if (!active(floor)) return new Issue("FLOOR_NOT_SELECTED", "楼层未纳入发布");
        Long floorNo = id(floor.get("proposedFloorNo"));
        if (floorNo == null || floorNo == 0) return new Issue("FLOOR_NUMBER_MISSING", "楼层号缺失或为0");
        if (sheets.stream().noneMatch(s -> Objects.equals(id(s.get("id")), id(floor.get("primarySheetId"))) && Boolean.TRUE.equals(s.get("selected")) && Objects.equals(s.get("floorLabel"), floor.get("detectedLabel")))) return new Issue("FLOOR_NO_PRIMARY_SHEET", "未选择有效主图");
        if ("MATCH".equals(floor.get("action"))) {
            if (existing.stream().noneMatch(f -> Objects.equals(id(f.get("id")), id(floor.get("targetFloorId"))) && Objects.equals(id(f.get("floorNo")), floorNo))) return new Issue("FLOOR_TARGET_MISMATCH", "关联楼层与当前楼层号不一致");
            if (floors.stream().anyMatch(f -> active(f) && !Objects.equals(f.get("id"), floor.get("id")) && "MATCH".equals(f.get("action")) && Objects.equals(id(f.get("targetFloorId")), id(floor.get("targetFloorId"))))) return new Issue("FLOOR_TARGET_SHARED", "多个候选关联同一楼层");
        } else if (!"CREATE".equals(floor.get("action"))) return new Issue("FLOOR_ACTION_INVALID", "楼层处理方式无效");
        else if (existing.stream().anyMatch(f -> Objects.equals(id(f.get("floorNo")), floorNo)) || floors.stream().anyMatch(f -> active(f) && "CREATE".equals(f.get("action")) && !Objects.equals(f.get("id"), floor.get("id")) && Objects.equals(id(f.get("proposedFloorNo")), floorNo))) return new Issue("FLOOR_NUMBER_DUPLICATE", "楼层号重复，请先关联已有楼层或处理重复候选");
        return null;
    }

    private static Issue roomIssue(Map<String, Object> room, Map<String, Object> floor, List<Map<String, Object>> rooms, List<Map<String, Object>> existing) {
        if (!active(room)) return new Issue("ROOM_NOT_SELECTED", "房间未纳入发布");
        Issue geometry = coordinateIssue(room, floor);
        if (geometry != null) return geometry;
        if (normalized(room.get("proposedName")).isEmpty() || normalized(room.get("proposedCode")).isEmpty()
            || string(room.get("proposedName")).length() > 128 || string(room.get("proposedCode")).length() > 64) return new Issue("ROOM_NAME_INVALID", "房间名称或编号为空或超长");
        if (!Set.of("WIRING", "NORMAL").contains(string(room.get("proposedRoomType")))) return new Issue("ROOM_TYPE_INVALID", "房间类型无效");
        if ("MATCH".equals(room.get("action"))) {
            if (!"MATCH".equals(floor.get("action")) || existing.stream().noneMatch(r -> Objects.equals(id(r.get("id")), id(room.get("targetRoomId"))) && Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId"))) && Objects.equals(r.get("candidateRoomType"), room.get("proposedRoomType")))) return new Issue("ROOM_TARGET_INVALID", "未关联同楼层、同类型的有效房间");
        } else if (!"CREATE".equals(room.get("action"))) return new Issue("ROOM_ACTION_INVALID", "房间处理方式无效");
        else {
            if (rooms.stream().anyMatch(r -> active(r) && "CREATE".equals(r.get("action")) && !Objects.equals(r.get("id"), room.get("id")) && normalized(r.get("proposedCode")).equals(normalized(room.get("proposedCode"))))) return new Issue("ROOM_CODE_DUPLICATE", "房间编号重复");
            if ("MATCH".equals(floor.get("action")) && existing.stream().anyMatch(r -> Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId"))) && normalized(r.get("code")).equals(normalized(room.get("proposedCode"))))) return new Issue("ROOM_CODE_EXISTS", "房间编号已存在，请关联已有房间");
        }
        if (!Boolean.TRUE.equals(room.get("confirmed"))) {
            Issue evidence = evidenceIssue(room, true);
            if (evidence != null) return evidence;
            if (string(room.get("sourceText")).matches(".*(引至|引自|设权限|排风|详见|说明|示意|注[:：]).*")) return new Issue("ROOM_INSTRUCTION_TEXT", "疑似说明文字，请对照原图逐项确认或跳过");
            if ("CREATE".equals(room.get("action")) && (rooms.stream().anyMatch(r -> active(r) && !Objects.equals(r.get("id"), room.get("id")) && normalized(r.get("proposedName")).equals(normalized(room.get("proposedName")))) || ("MATCH".equals(floor.get("action")) && existing.stream().anyMatch(r -> Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId"))) && normalized(r.get("name")).equals(normalized(room.get("proposedName"))))))) return new Issue("ROOM_SAME_NAME", "存在同名房间，请核对重复或关联后逐项确认");
        }
        return null;
    }

    private static Issue pointIssue(Map<String, Object> point, Map<String, Object> floor, List<Map<String, Object>> rooms, List<Map<String, Object>> points, List<Map<String, Object>> floors, Set<String> existingCodes, List<Map<String, Object>> existingRooms) {
        Issue geometry = coordinateIssue(point, floor);
        if (geometry != null) return geometry;
        Issue evidence = evidenceIssue(point, false);
        if (evidence != null) return evidence;
        String code = string(point.get("proposedCode"));
        if (!code.matches("[A-Za-z0-9-]{1,64}")) return new Issue("POINT_CODE_INVALID", "信息点ID格式无效");
        if (!Set.of("DATA", "VOICE", "ACCESS_CONTROL", "SURVEILLANCE", "AP", "PRINTER", "OTHER").contains(string(point.get("serviceType")))) return new Issue("POINT_TYPE_INVALID", "信息点类型无效");
        if (point.get("mergedIntoId") != null) return new Issue("POINT_MERGED_SOURCE", "合并来源应跳过，不单独确认");
        if (existingCodes.contains(code)) return new Issue("POINT_CODE_EXISTS", "信息点ID已存在");
        if (points.stream().anyMatch(p -> active(p) && "CREATE".equals(p.get("action")) && !Objects.equals(p.get("id"), point.get("id")) && code.equals(p.get("proposedCode")) && floors.stream().anyMatch(f -> active(f) && Objects.equals(f.get("id"), p.get("floorCandidateId"))) ) ) return new Issue("POINT_CODE_DUPLICATE", "信息点ID重复，请合并或分别编号");
        var room = rooms.stream().filter(r -> Objects.equals(id(r.get("id")), id(point.get("roomCandidateId")))).findFirst().orElse(null);
        if (room == null || !active(room)) return new Issue("POINT_WITHOUT_ROOM", "尚未分配有效的同楼层房间");
        if (!Boolean.TRUE.equals(room.get("confirmed")) || roomIssue(room, floor, rooms, existingRooms) != null) return new Issue("POINT_ROOM_UNCONFIRMED", "所属房间尚未完成有效复核");
        return null;
    }

    /**
     * Evidence below the highest level. A point needs a recognized symbol behind its identifier, so text-only
     * candidates never enter batch confirmation; a room needs a named closed boundary. Accepted rows are suggested.
     */
    private static Issue evidenceIssue(Map<String, Object> row, boolean room) {
        if (!(row.get("confidenceLevel") instanceof String level) || "HIGH".equals(level)) return null;
        Map<String, Object> proof = row.get("evidence") instanceof Map<?, ?> evidence && evidence.get("evidence") instanceof Map<?, ?> details
            ? cast(details) : null;
        if (proof == null) return new Issue("LOW_EVIDENCE", "识别证据须逐项核对");
        if (room) {
            if ("LABEL_ONLY".equals(proof.get("boundary"))) return new Issue("ROOM_LABEL_ONLY", "只有房间名称，没有可校验的闭合边界，请对照原图逐项确认");
            if (!"ENCLOSED_LABEL".equals(proof.get("name"))) return new Issue("ROOM_UNNAMED", "房间边界内没有房间名称，可能是墙体碎片或无名空间");
            List<?> warnings = ((Map<?, ?>) row.get("evidence")).get("warnings") instanceof List<?> values ? values : List.of();
            if (!warnings.isEmpty()) return new Issue("ROOM_BOUNDARY_WARNING", warnings.stream().map(Object::toString).reduce((a, b) -> a + "；" + b).orElse(""));
            return null;
        }
        if ("LABEL_ONLY".equals(proof.get("identifier")) || !SYMBOL_METHODS.contains(string(proof.get("symbol")))) {
            return new Issue("POINT_TEXT_ONLY", "只有编号文字，没有识别到对应符号，请对照原图逐项确认");
        }
        if (Boolean.TRUE.equals(proof.get("identifierConflict"))) return new Issue("IDENTIFIER_CONFLICT", "编号证据冲突，须逐项核对");
        if (string(proof.get("identifier")).isBlank() || "MISSING".equals(proof.get("identifier"))) return new Issue("IDENTIFIER_MISSING", "缺少编号证据");
        return null;
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> cast(Map<?, ?> values) { return (Map<String, Object>) values; }

    private static Issue coordinateIssue(Map<String, Object> row, Map<String, Object> floor) {
        if (!Objects.equals(id(row.get("coordinateSheetId")), id(floor.get("primarySheetId")))) return new Issue("COORDINATE_UNREGISTERED", "坐标尚未配准到主图");
        for (String key : List.of("xPercent", "yPercent")) {
            Object value = row.get(key);
            if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() < 0 || n.doubleValue() > 100) return new Issue("COORDINATE_MISSING", "位置坐标缺失或超界");
        }
        return null;
    }

    private static void overlay(List<Map<String, Object>> originals, List<Map<String, Object>> edits, Set<String> fields) {
        Map<Long, Map<String, Object>> index = new HashMap<>();
        originals.forEach(r -> index.put(id(r.get("id")), r));
        Set<Long> seen = new HashSet<>();
        for (var edit : edits) {
            Long key = id(edit.get("id"));
            if (!index.containsKey(key) || !seen.add(key)) throw bad("草稿包含无效或重复的候选，请刷新");
            for (String field : fields) if (edit.containsKey(field)) index.get(key).put(field, edit.get(field));
        }
    }
    private static void resetConfirmation(List<Map<String, Object>> changes, String kind, Map<String, Object> row, String reason) {
        if (Boolean.TRUE.equals(row.get("confirmed"))) change(changes, kind, row, Map.of("confirmed", false), reason);
    }
    private static void change(List<Map<String, Object>> result, String kind, Map<String, Object> row, Map<String, Object> values, String reason) {
        result.add(Map.of("kind", kind, "id", row.get("id"), "label", label(row), "reason", reason, "values", values));
        row.putAll(values);
    }
    /** Confirmations carry their tier so the reviewer can spot-check suggestions below the highest level. */
    private static void confirm(List<Map<String, Object>> result, String kind, Map<String, Object> row, String reason) {
        result.add(Map.of("kind", kind, "id", row.get("id"), "label", label(row), "reason", reason,
            "values", Map.of("confirmed", true), "tier", tier(row)));
        row.put("confirmed", true);
    }
    private static String tier(Map<String, Object> row) {
        return !row.containsKey("confidenceLevel") || "HIGH".equals(row.get("confidenceLevel")) ? "HIGH" : SUGGESTED;
    }
    private static void skip(List<Map<String, Object>> result, String kind, Map<String, Object> row, Issue issue) {
        result.add(Map.of("kind", kind, "id", row.get("id"), "label", label(row), "reason", issue.message(), "code", issue.code()));
    }
    private static String label(Map<String, Object> row) { return string(row.getOrDefault("proposedName", row.get("proposedCode"))); }
    private static boolean active(Map<String, Object> row) { return Boolean.TRUE.equals(row.get("selected")) && !"SKIP".equals(row.get("action")); }
    private static String string(Object value) { return value == null ? "" : String.valueOf(value); }
    private static String normalized(Object value) { return string(value).trim().toLowerCase(Locale.ROOT); }
    private static Long id(Object value) {
        if (value == null) return null;
        if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() != n.longValue()) throw bad("候选ID或楼层号必须为整数");
        return n.longValue();
    }
    @SuppressWarnings("unchecked") private static Map<String, Object> object(Object value) {
        if (!(value instanceof Map<?, ?>)) throw bad("缺少复核草稿");
        return (Map<String, Object>) value;
    }
    @SuppressWarnings("unchecked") private static List<Map<String, Object>> rows(Object value) { return value instanceof List<?> ? (List<Map<String, Object>>) value : List.of(); }
    private static List<Map<String, Object>> copyRows(List<Map<String, Object>> value) { return value.stream().map(r -> (Map<String, Object>) new LinkedHashMap<>(r)).toList(); }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
