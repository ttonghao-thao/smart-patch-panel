package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class CadReviewAssistanceTest {
    private Map<String, Object> row(Object... values) {
        Map<String, Object> row = new HashMap<>();
        for (int i = 0; i < values.length; i += 2) row.put((String) values[i], values[i + 1]);
        return row;
    }
    private Map<String, Object> room(long id, String name) {
        return row("id", id, "sourceText", name, "proposedName", name, "proposedCode", "R" + id,
            "action", "CREATE", "proposedRoomType", "NORMAL", "selected", true, "confirmed", false,
            "coordinateSheetId", 10L, "xPercent", 20.0, "yPercent", 30.0);
    }
    private Map<String, Object> point(long id, String code, Long roomId) {
        return row("id", id, "proposedCode", code, "serviceType", "DATA", "roomCandidateId", roomId,
            "action", "CREATE", "selected", true, "confirmed", false, "coordinateSheetId", 10L,
            "xPercent", 25.0, "yPercent", 35.0);
    }
    private Map<String, Object> job(List<Map<String, Object>> rooms, List<Map<String, Object>> points) {
        return row("reviewVersion", 2L, "floors", List.of(row("id", 1L, "proposedName", "1层", "proposedFloorNo", 1,
            "detectedLabel", "1层", "primarySheetId", 10L, "selected", true, "action", "CREATE", "rooms", rooms, "points", points)),
            "sheets", List.of(row("id", 10L, "floorLabel", "1层", "selected", true)));
    }
    @SuppressWarnings("unchecked") private List<Map<String, Object>> rows(Map<String, Object> result, String key) { return (List<Map<String, Object>>) result.get(key); }
    private Map<String, Object> request(String op) { return row("operation", op, "floorCandidateId", 1L, "draft", Map.of()); }
    private Map<String, Object> preview(Map<String, Object> job, Map<String, Object> request) {
        return CadReviewAssistance.preview(job, request, List.of(), List.of(), Set.of());
    }

    @Test void confirmsRoomsBeforeTheirPointsWithoutMutatingInput() {
        var room = room(2L, "办公室"); var point = point(3L, "B1-F1-D1", 2L);
        var result = preview(job(List.of(room), List.of(point)), request("CONFIRM_ALL"));
        assertEquals(List.of("ROOM", "POINT"), rows(result, "changes").stream().map(r -> r.get("kind")).toList());
        assertEquals(false, room.get("confirmed")); assertEquals(false, point.get("confirmed"));
        assertTrue(rows(result, "skipped").isEmpty());
    }
    @Test void missingRegistrationAndRoomAreReportedInsteadOfConfirmed() {
        var room = room(2L, "办公室"); room.put("confirmed", true);
        var sourcePoint = point(3L, "D1", 2L); sourcePoint.put("coordinateSheetId", 11L);
        var result = preview(job(List.of(room), List.of(sourcePoint, point(4L, "D2", null))), request("CONFIRM_ALL"));
        assertTrue(rows(result, "changes").isEmpty());
        assertTrue(rows(result, "skipped").stream().anyMatch(r -> r.get("reason").toString().contains("配准")));
        assertTrue(rows(result, "skipped").stream().anyMatch(r -> r.get("reason").toString().contains("分配")));
    }
    @Test void instructionTextAndDuplicateRoomNamesRequireManualReview() {
        var result = preview(job(List.of(room(2L, "引至一层数据库房"), room(3L, "库房"), room(4L, "库房")), List.of()), request("CONFIRM_ALL"));
        assertEquals(3, rows(result, "skipped").size()); assertTrue(rows(result, "changes").isEmpty());
    }
    @Test void explicitManualConfirmationCanResolveLegitimateSameNameRooms() {
        var a = room(2L, "楼梯间"); var b = room(3L, "楼梯间"); a.put("confirmed", true); b.put("confirmed", true);
        var result = preview(job(List.of(a, b), List.of(point(4L, "D1", 2L))), request("CONFIRM_ALL"));
        assertEquals(1, rows(result, "changes").size()); assertEquals("POINT", rows(result, "changes").get(0).get("kind"));
    }
    @Test void duplicatesAndExistingCodesRemainUnconfirmed() {
        var room = room(2L, "办公室"); room.put("confirmed", true);
        var result = CadReviewAssistance.preview(job(List.of(room), List.of(point(3L, "D1", 2L), point(4L, "D1", 2L), point(5L, "D2", 2L))), request("CONFIRM_ALL"), List.of(), List.of(), Set.of("D2"));
        assertEquals(3, rows(result, "skipped").size()); assertTrue(rows(result, "changes").isEmpty());
    }
    @Test void skippedCandidatesDoNotCreateDuplicateConflicts() {
        var duplicate = point(4L, "D1", null); duplicate.put("action", "SKIP");
        var result = preview(job(List.of(room(2L, "办公室")), List.of(point(3L, "D1", 2L), duplicate)), request("CONFIRM_ALL"));
        assertEquals(2, rows(result, "changes").size()); assertTrue(rows(result, "skipped").isEmpty());
    }
    @Test void batchAssignmentUsesOnlyExplicitIdsAndResetsConfirmation() {
        var req = request("ASSIGN_ROOM"); req.put("pointIds", List.of(3L)); req.put("roomCandidateId", 2L);
        var result = preview(job(List.of(room(2L, "办公室")), List.of(point(3L, "D1", null), point(4L, "D2", null))), req);
        assertEquals(1, rows(result, "changes").size());
        assertEquals(Map.of("roomCandidateId", 2L, "confirmed", false), rows(result, "changes").get(0).get("values"));
    }
    @Test void cannotAssignUnknownOrCrossFloorPointIds() {
        var req = request("ASSIGN_ROOM"); req.put("pointIds", List.of(99L)); req.put("roomCandidateId", 2L);
        assertThrows(ResponseStatusException.class, () -> preview(job(List.of(room(2L, "办公室")), List.of()), req));
    }
    @Test void maliciousDraftCannotChangeCandidateOwnership() {
        var req = request("CONFIRM_ALL"); req.put("draft", Map.of("rooms", List.of(Map.of("id", 999L, "confirmed", true))));
        assertThrows(ResponseStatusException.class, () -> preview(job(List.of(room(2L, "办公室")), List.of()), req));
    }
    @Test void assistanceUsesUnsavedDraftAndHonorsFilteredPointScope() {
        var req = request("CONFIRM_POINTS"); req.put("pointIds", List.of(3L));
        req.put("draft", Map.of("rooms", List.of(Map.of("id", 2L, "confirmed", true)), "points", List.of(Map.of("id", 3L, "roomCandidateId", 2L))));
        var result = preview(job(List.of(room(2L, "办公室")), List.of(point(3L, "D1", null), point(4L, "D2", null))), req);
        assertEquals(1, rows(result, "changes").size()); assertEquals(3L, rows(result, "changes").get(0).get("id"));
    }
    @Test void uniqueFloorNumberProducesMatchInsteadOfDuplicateCreate() {
        var result = CadReviewAssistance.preview(job(List.of(), List.of()), request("MATCH_FLOORS"), List.of(row("id", 21L, "floorNo", 1, "name", "一楼")), List.of(), Set.of());
        assertEquals(Map.of("action", "MATCH", "targetFloorId", 21L, "proposedFloorNo", 1), rows(result, "changes").get(0).get("values"));
    }
    @Test void noExistingFloorKeepsCreateAndExplainsReason() {
        var result = preview(job(List.of(), List.of()), request("MATCH_FLOORS"));
        assertTrue(rows(result, "changes").isEmpty()); assertEquals(1, rows(result, "skipped").size());
    }
    @Test void roomMatchingUsesExistingFloorAndTypeAndDoesNotPickFirstAmbiguousCandidate() {
        var job = job(List.of(room(2L, "办公室"), room(3L, "办公室")), List.of());
        var req = request("MATCH_ROOMS"); req.put("draft", Map.of("floors", List.of(Map.of("id", 1L, "action", "MATCH", "targetFloorId", 21L))));
        var result = CadReviewAssistance.preview(job, req, List.of(row("id", 21L, "floorNo", 1)), List.of(row("id", 30L, "floorId", 21L, "code", "OLD1", "name", "办公室", "candidateRoomType", "NORMAL")), Set.of());
        assertTrue(rows(result, "changes").isEmpty()); assertEquals(2, rows(result, "skipped").size());
    }
    @Test void roomMatchingProposesUniqueNameWithSameType() {
        var req = request("MATCH_ROOMS"); req.put("draft", Map.of("floors", List.of(Map.of("id", 1L, "action", "MATCH", "targetFloorId", 21L))));
        var result = CadReviewAssistance.preview(job(List.of(room(2L, "办公室")), List.of()), req, List.of(row("id", 21L, "floorNo", 1)), List.of(row("id", 30L, "floorId", 21L, "code", "OLD1", "name", "办公室", "candidateRoomType", "NORMAL")), Set.of());
        assertEquals(Map.of("action", "MATCH", "targetRoomId", 30L, "confirmed", false), rows(result, "changes").get(0).get("values"));
    }
    @Test void outOfRangeCoordinatesAndInvalidTypesCannotBeBulkConfirmed() {
        var r = room(2L, "办公室"); r.put("xPercent", 101);
        var p = point(3L, "D1", 2L); p.put("serviceType", "INVALID");
        var result = preview(job(List.of(r), List.of(p)), request("CONFIRM_ALL"));
        assertEquals(2, rows(result, "skipped").size()); assertTrue(rows(result, "changes").isEmpty());
    }
    @Test void matchingAnExistingFloorInvalidatesOldConfirmationsInThePreview() {
        var room = room(2L, "办公室"); room.put("confirmed", true);
        var point = point(3L, "D1", 2L); point.put("confirmed", true);
        var result = CadReviewAssistance.preview(job(List.of(room), List.of(point)), request("MATCH_FLOORS"), List.of(row("id", 21L, "floorNo", 1, "name", "一楼")), List.of(), Set.of());
        assertEquals(3, rows(result, "changes").size());
        assertEquals(Map.of("confirmed", false), rows(result, "changes").get(2).get("values"));
        assertEquals(true, point.get("confirmed"));
    }
    @Test void matchingAnExistingRoomInvalidatesDependentPointConfirmation() {
        var req = request("MATCH_ROOMS"); req.put("draft", Map.of("floors", List.of(Map.of("id", 1L, "action", "MATCH", "targetFloorId", 21L))));
        var point = point(3L, "D1", 2L); point.put("confirmed", true);
        var result = CadReviewAssistance.preview(job(List.of(room(2L, "办公室")), List.of(point)), req, List.of(row("id", 21L, "floorNo", 1)), List.of(row("id", 30L, "floorId", 21L, "code", "OLD1", "name", "办公室", "candidateRoomType", "NORMAL")), Set.of());
        assertEquals(2, rows(result, "changes").size());
        assertEquals(Map.of("confirmed", false), rows(result, "changes").get(1).get("values"));
    }

    private void evidence(Map<String, Object> row, String level, Map<String, Object> proof) {
        evidence(row, level, proof, List.of());
    }

    private void evidence(Map<String, Object> row, String level, Map<String, Object> proof, List<String> warnings) {
        row.put("confidenceLevel", level);
        row.put("evidence", Map.of("evidence", proof, "warnings", warnings));
    }

    @Test void symbolBackedPointsBelowTheHighestLevelAreSuggestedWhileTextOnlyPointsStayManual() {
        var room = room(2L, "办公室"); room.put("confirmed", true);
        var suggested = point(3L, "D1", 2L);
        evidence(suggested, "LOW", Map.of("symbol", "LAYER_GLYPH", "identifier", "LOCAL_OPTIMAL_MATCH"));
        var textOnly = point(4L, "D2", 2L);
        evidence(textOnly, "LOW", Map.of("identifier", "LABEL_ONLY", "room", "REVIEW_REQUIRED"));
        var result = preview(job(List.of(room), List.of(suggested, textOnly)), request("CONFIRM_ALL"));
        assertEquals(1, rows(result, "changes").size());
        assertEquals(CadReviewAssistance.SUGGESTED, rows(result, "changes").get(0).get("tier"));
        assertEquals(1, result.get("suggested"));
        assertEquals(List.of("POINT_TEXT_ONLY"), rows(result, "skipped").stream().map(r -> r.get("code")).toList());
        assertEquals(false, suggested.get("confirmed"));
    }

    @Test void highestLevelStaysVerifiedWhileConflictsAndMissingIdentifiersStayManual() {
        var room = room(2L, "办公室"); room.put("confirmed", true);
        var high = point(3L, "D1", 2L);
        evidence(high, "HIGH", Map.of("symbol", "BLOCK_TEMPLATE", "identifier", "INSERT_ATTRIB"));
        var conflict = point(4L, "D2", 2L);
        evidence(conflict, "LOW", Map.of("symbol", "NAMED_BLOCK", "identifier", "LEADER", "identifierConflict", true));
        var missing = point(5L, "D3", 2L);
        evidence(missing, "UNKNOWN", Map.of("symbol", "VECTOR_TEMPLATE", "identifier", "MISSING"));
        var unproofed = point(6L, "D4", 2L); unproofed.put("confidenceLevel", "LOW");
        var result = preview(job(List.of(room), List.of(high, conflict, missing, unproofed)), request("CONFIRM_ALL"));
        assertEquals(List.of("HIGH"), rows(result, "changes").stream().map(r -> r.get("tier")).toList());
        assertEquals(0, result.get("suggested"));
        assertEquals(List.of("IDENTIFIER_CONFLICT", "IDENTIFIER_MISSING", "LOW_EVIDENCE"),
            rows(result, "skipped").stream().map(r -> r.get("code")).toList());
    }

    @Test void roomsWithoutNamedClosedBoundariesExplainWhyTheyAreHeldBack() {
        var labelOnly = room(2L, "办公室");
        evidence(labelOnly, "LOW", Map.of("boundary", "LABEL_ONLY", "name", "LABEL_ONLY"), List.of("尚无可校验的闭合边界"));
        var unnamed = room(3L, "待命名空间");
        evidence(unnamed, "UNKNOWN", Map.of("boundary", "POLYGONIZED_WALL", "name", "POLYGONIZED_WALL"), List.of("房间边界缺少名称"));
        var overlapping = room(4L, "机房");
        evidence(overlapping, "UNKNOWN", Map.of("boundary", "POLYGONIZED_WALL", "name", "ENCLOSED_LABEL"), List.of("房间边界重叠"));
        var named = room(5L, "库房");
        evidence(named, "MEDIUM", Map.of("boundary", "CLOSED_BOUNDARY", "name", "ENCLOSED_LABEL"));
        var result = preview(job(List.of(labelOnly, unnamed, overlapping, named), List.of()), request("CONFIRM_ROOMS"));
        assertEquals(List.of("ROOM_LABEL_ONLY", "ROOM_UNNAMED", "ROOM_BOUNDARY_WARNING"),
            rows(result, "skipped").stream().map(r -> r.get("code")).toList());
        assertEquals("房间边界重叠", rows(result, "skipped").get(2).get("reason"));
        assertEquals(1, rows(result, "changes").size());
        assertEquals(CadReviewAssistance.SUGGESTED, rows(result, "changes").get(0).get("tier"));
        assertEquals(1, result.get("suggested"));
    }

    @Test void heldBackCandidatesCarryStableReasonCodesForGroupSelection() {
        var room = room(2L, "引至一层数据库房");
        var unregistered = point(3L, "D1", null); unregistered.put("coordinateSheetId", 11L);
        var result = preview(job(List.of(room), List.of(unregistered, point(4L, "D2", null))), request("CONFIRM_ALL"));
        assertEquals(List.of("ROOM_INSTRUCTION_TEXT", "COORDINATE_UNREGISTERED", "POINT_WITHOUT_ROOM"),
            rows(result, "skipped").stream().map(r -> r.get("code")).toList());
        assertEquals(List.of("FLOOR_NOT_LINKED"), rows(preview(job(List.of(room), List.of()), request("MATCH_ROOMS")), "skipped")
            .stream().map(r -> r.get("code")).toList());
    }

}
