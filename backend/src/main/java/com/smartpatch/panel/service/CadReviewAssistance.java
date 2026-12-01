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
    private static final Set<String> OPERATIONS = Set.of("MATCH_FLOORS", "MATCH_ROOMS", "ASSIGN_ROOM", "CONFIRM_ROOMS", "CONFIRM_POINTS", "CONFIRM_ALL");
    private static final Set<String> FLOOR_FIELDS = Set.of("proposedName", "proposedFloorNo", "action", "targetFloorId", "primarySheetId", "selected");
    private static final Set<String> ROOM_FIELDS = Set.of("proposedCode", "proposedName", "proposedRoomType", "action", "targetRoomId", "selected", "confirmed", "xPercent", "yPercent", "coordinateSheetId");
    private static final Set<String> POINT_FIELDS = Set.of("proposedCode", "serviceType", "roomCandidateId", "action", "selected", "confirmed", "xPercent", "yPercent", "coordinateSheetId", "mergedIntoId");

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
                if (matches.size() != 1) { skip(skipped, "FLOOR", floor, "没有唯一的同号已有楼层，保留当前处理方式"); continue; }
                var target = matches.get(0);
                boolean occupied = floors.stream().anyMatch(f -> active(f) && !Objects.equals(f.get("id"), floor.get("id"))
                    && (("MATCH".equals(f.get("action")) && Objects.equals(id(f.get("targetFloorId")), id(target.get("id"))))
                        || Objects.equals(id(f.get("proposedFloorNo")), id(floor.get("proposedFloorNo")))));
                if (occupied) { skip(skipped, "FLOOR", floor, "多个候选指向同一楼层，请人工处理"); continue; }
                change(changes, "FLOOR", floor, Map.of("action", "MATCH", "targetFloorId", target.get("id"), "proposedFloorNo", target.get("floorNo")), "关联已有楼层：" + target.get("name"));
                for (var room : rooms) if (Objects.equals(room.get("floorCandidateId"), floor.get("id"))) resetConfirmation(changes, "ROOM", room, "楼层关联变化，需要重新确认");
                for (var point : points) if (Objects.equals(point.get("floorCandidateId"), floor.get("id"))) resetConfirmation(changes, "POINT", point, "楼层关联变化，需要重新确认");
                continue;
            }
            String floorIssue = floorIssue(floor, floors, sheets, existingFloors);
            List<Map<String, Object>> floorRooms = rooms.stream().filter(r -> Objects.equals(r.get("floorCandidateId"), floor.get("id"))).toList();
            if (Set.of("MATCH_ROOMS", "CONFIRM_ROOMS", "CONFIRM_ALL").contains(operation)) {
                for (var room : floorRooms) {
                    if (!active(room)) { unchanged++; continue; }
                    if (floorIssue != null) { skip(skipped, "ROOM", room, floorIssue); continue; }
                    if ("MATCH_ROOMS".equals(operation)) {
                        if (!"CREATE".equals(room.get("action"))) { unchanged++; continue; }
                        if (!"MATCH".equals(floor.get("action"))) { skip(skipped, "ROOM", room, "请先关联已有楼层"); continue; }
                        var targets = existingRooms.stream().filter(r -> Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId")))).toList();
                        var matches = targets.stream().filter(r -> normalized(r.get("code")).equals(normalized(room.get("proposedCode")))).toList();
                        boolean byCode = !matches.isEmpty();
                        if (matches.isEmpty()) matches = targets.stream().filter(r -> normalized(r.get("name")).equals(normalized(room.get("proposedName")))).toList();
                        if (matches.size() != 1 || !Objects.equals(matches.get(0).get("candidateRoomType"), room.get("proposedRoomType"))) {
                            skip(skipped, "ROOM", room, "未找到编号或名称唯一且类型一致的已有房间"); continue;
                        }
                        var target = matches.get(0);
                        String matchingField = byCode ? "proposedCode" : "proposedName";
                        if (floorRooms.stream().anyMatch(r -> active(r) && !Objects.equals(r.get("id"), room.get("id")) && normalized(r.get(matchingField)).equals(normalized(room.get(matchingField))))) {
                            skip(skipped, "ROOM", room, "多个候选与同一已有房间匹配，请人工核对"); continue;
                        }
                        if (floorRooms.stream().anyMatch(r -> active(r) && Objects.equals(id(r.get("targetRoomId")), id(target.get("id"))))) {
                            skip(skipped, "ROOM", room, "已有候选关联此房间，请核对是否重复"); continue;
                        }
                        change(changes, "ROOM", room, Map.of("action", "MATCH", "targetRoomId", target.get("id"), "confirmed", false), "关联已有房间：" + target.get("name") + "（" + target.get("code") + "）");
                        for (var point : points) if (Objects.equals(id(point.get("roomCandidateId")), id(room.get("id")))) resetConfirmation(changes, "POINT", point, "所属房间关联变化，需要重新确认");
                    } else {
                        String reason = roomIssue(room, floor, floorRooms, existingRooms);
                        if (reason != null) skip(skipped, "ROOM", room, reason);
                        else if (Boolean.TRUE.equals(room.get("confirmed"))) unchanged++;
                        else change(changes, "ROOM", room, Map.of("confirmed", true), "位置、编号及处理方式符合批量确认条件");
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
                    String reason = pointIssue(point, floor, floorRooms, points, floors, existingCodes, existingRooms);
                    if (reason != null) skip(skipped, "POINT", point, reason);
                    else if (Boolean.TRUE.equals(point.get("confirmed"))) unchanged++;
                    else change(changes, "POINT", point, Map.of("confirmed", true), "已分配有效房间，位置及编号符合批量确认条件");
                }
            }
        }
        return Map.of("reviewVersion", job.get("reviewVersion"), "operation", operation, "changes", changes, "skipped", skipped, "unchanged", unchanged);
    }

    private static String floorIssue(Map<String, Object> floor, List<Map<String, Object>> floors, List<Map<String, Object>> sheets, List<Map<String, Object>> existing) {
        if (!active(floor)) return "楼层未纳入发布";
        Long floorNo = id(floor.get("proposedFloorNo"));
        if (floorNo == null || floorNo == 0) return "楼层号缺失或为0";
        if (sheets.stream().noneMatch(s -> Objects.equals(id(s.get("id")), id(floor.get("primarySheetId"))) && Boolean.TRUE.equals(s.get("selected")) && Objects.equals(s.get("floorLabel"), floor.get("detectedLabel")))) return "未选择有效主图";
        if ("MATCH".equals(floor.get("action"))) {
            if (existing.stream().noneMatch(f -> Objects.equals(id(f.get("id")), id(floor.get("targetFloorId"))) && Objects.equals(id(f.get("floorNo")), floorNo))) return "关联楼层与当前楼层号不一致";
            if (floors.stream().anyMatch(f -> active(f) && !Objects.equals(f.get("id"), floor.get("id")) && "MATCH".equals(f.get("action")) && Objects.equals(id(f.get("targetFloorId")), id(floor.get("targetFloorId"))))) return "多个候选关联同一楼层";
        } else if (!"CREATE".equals(floor.get("action"))) return "楼层处理方式无效";
        else if (existing.stream().anyMatch(f -> Objects.equals(id(f.get("floorNo")), floorNo)) || floors.stream().anyMatch(f -> active(f) && "CREATE".equals(f.get("action")) && !Objects.equals(f.get("id"), floor.get("id")) && Objects.equals(id(f.get("proposedFloorNo")), floorNo))) return "楼层号重复，请先关联已有楼层或处理重复候选";
        return null;
    }

    private static String roomIssue(Map<String, Object> room, Map<String, Object> floor, List<Map<String, Object>> rooms, List<Map<String, Object>> existing) {
        if (!active(room)) return "房间未纳入发布";
        String geometry = coordinateIssue(room, floor);
        if (geometry != null) return geometry;
        if (normalized(room.get("proposedName")).isEmpty() || normalized(room.get("proposedCode")).isEmpty()
            || string(room.get("proposedName")).length() > 128 || string(room.get("proposedCode")).length() > 64) return "房间名称或编号为空或超长";
        if (!Set.of("WIRING", "NORMAL").contains(string(room.get("proposedRoomType")))) return "房间类型无效";
        if ("MATCH".equals(room.get("action"))) {
            if (!"MATCH".equals(floor.get("action")) || existing.stream().noneMatch(r -> Objects.equals(id(r.get("id")), id(room.get("targetRoomId"))) && Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId"))) && Objects.equals(r.get("candidateRoomType"), room.get("proposedRoomType")))) return "未关联同楼层、同类型的有效房间";
        } else if (!"CREATE".equals(room.get("action"))) return "房间处理方式无效";
        else {
            if (rooms.stream().anyMatch(r -> active(r) && "CREATE".equals(r.get("action")) && !Objects.equals(r.get("id"), room.get("id")) && normalized(r.get("proposedCode")).equals(normalized(room.get("proposedCode"))))) return "房间编号重复";
            if ("MATCH".equals(floor.get("action")) && existing.stream().anyMatch(r -> Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId"))) && normalized(r.get("code")).equals(normalized(room.get("proposedCode"))))) return "房间编号已存在，请关联已有房间";
        }
        if (!Boolean.TRUE.equals(room.get("confirmed"))) {
            if (requiresIndividualReview(room)) return "识别证据须逐项核对";
            if (string(room.get("sourceText")).matches(".*(引至|引自|设权限|排风|详见|说明|示意|注[:：]).*")) return "疑似说明文字，请对照原图逐项确认或跳过";
            if ("CREATE".equals(room.get("action")) && (rooms.stream().anyMatch(r -> active(r) && !Objects.equals(r.get("id"), room.get("id")) && normalized(r.get("proposedName")).equals(normalized(room.get("proposedName")))) || ("MATCH".equals(floor.get("action")) && existing.stream().anyMatch(r -> Objects.equals(id(r.get("floorId")), id(floor.get("targetFloorId"))) && normalized(r.get("name")).equals(normalized(room.get("proposedName"))))))) return "存在同名房间，请核对重复或关联后逐项确认";
        }
        return null;
    }

    private static String pointIssue(Map<String, Object> point, Map<String, Object> floor, List<Map<String, Object>> rooms, List<Map<String, Object>> points, List<Map<String, Object>> floors, Set<String> existingCodes, List<Map<String, Object>> existingRooms) {
        String geometry = coordinateIssue(point, floor);
        if (geometry != null) return geometry;
        if (requiresIndividualReview(point)) return "识别证据须逐项核对";
        String code = string(point.get("proposedCode"));
        if (!code.matches("[A-Za-z0-9-]{1,64}")) return "信息点ID格式无效";
        if (!Set.of("DATA", "VOICE", "ACCESS_CONTROL", "SURVEILLANCE", "AP", "PRINTER", "OTHER").contains(string(point.get("serviceType")))) return "信息点类型无效";
        if (point.get("mergedIntoId") != null) return "合并来源应跳过，不单独确认";
        if (existingCodes.contains(code)) return "信息点ID已存在";
        if (points.stream().anyMatch(p -> active(p) && "CREATE".equals(p.get("action")) && !Objects.equals(p.get("id"), point.get("id")) && code.equals(p.get("proposedCode")) && floors.stream().anyMatch(f -> active(f) && Objects.equals(f.get("id"), p.get("floorCandidateId")))) ) return "信息点ID重复，请合并或分别编号";
        var room = rooms.stream().filter(r -> Objects.equals(id(r.get("id")), id(point.get("roomCandidateId")))).findFirst().orElse(null);
        if (room == null || !active(room)) return "尚未分配有效的同楼层房间";
        if (!Boolean.TRUE.equals(room.get("confirmed")) || roomIssue(room, floor, rooms, existingRooms) != null) return "所属房间尚未完成有效复核";
        return null;
    }

    private static boolean requiresIndividualReview(Map<String, Object> row) {
        return !Boolean.TRUE.equals(row.get("confirmed")) && row.get("confidenceLevel") instanceof String level
            && !"HIGH".equals(level);
    }

    private static String coordinateIssue(Map<String, Object> row, Map<String, Object> floor) {
        if (!Objects.equals(id(row.get("coordinateSheetId")), id(floor.get("primarySheetId")))) return "坐标尚未配准到主图";
        for (String key : List.of("xPercent", "yPercent")) {
            Object value = row.get(key);
            if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() < 0 || n.doubleValue() > 100) return "位置坐标缺失或超界";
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
    private static void skip(List<Map<String, Object>> result, String kind, Map<String, Object> row, String reason) {
        result.add(Map.of("kind", kind, "id", row.get("id"), "label", label(row), "reason", reason));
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
