package com.smartpatch.panel.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Plans and applies room or point candidate deletion. Blocked candidates are reported and never attempted.
 * CadImportService owns job status, review version, audit and the transaction.
 */
final class CadCandidateRemoval {
    private CadCandidateRemoval() {
    }

    record Target(String kind, long id) {
        boolean room() {
            return "ROOM".equals(kind);
        }

        String table() {
            return room() ? "cad_room_candidates" : "cad_info_point_candidates";
        }

        /** Points refer to their room, or to the point they are merged into. */
        String reference() {
            return room() ? "room_candidate_id" : "merged_into_id";
        }
    }

    record Item(String kind, long id, String code, String label, int dependents) {
        Map<String, Object> row() {
            return Map.of("kind", kind, "id", id, "code", code, "label", label, "dependents", dependents);
        }
    }

    record Plan(List<Item> deletable, List<Map<String, Object>> blocked, int affectedPoints, int unmergedSources) { }

    record Outcome(int affectedPoints, int unmergedSources, List<Map<String, Object>> records) { }

    /** Rooms come before points so a batch may contain a room and the points that depended on it. */
    static Plan plan(JdbcTemplate jdbc, CadPlanPublication publication, long jobId, List<Target> targets) {
        List<Item> rooms = new ArrayList<>(), points = new ArrayList<>();
        List<Map<String, Object>> blocked = new ArrayList<>();
        int affectedPoints = 0, unmergedSources = 0;
        for (Target target : targets) {
            List<Map<String, Object>> rows = jdbc.queryForList("select "
                + (target.room() ? "coalesce(nullif(proposed_name, ''), proposed_code, '')" : "coalesce(nullif(cad_local_id, ''), proposed_code, '')")
                + " as label, coalesce(proposed_code, '') as code from " + target.table()
                + " where id = ? and job_id = ?", target.id(), jobId);
            if (rows.isEmpty()) {
                blocked.add(blocked(target, "#" + target.id(), "复核数据已变化，请刷新后重试"));
                continue;
            }
            String label = String.valueOf(rows.get(0).get("label")).trim();
            label = label.isBlank() ? "待编号" : label;
            String code = String.valueOf(rows.get(0).get("code")).trim();
            int dependents = jdbc.queryForObject("select count(*) from cad_info_point_candidates where job_id = ? and "
                + target.reference() + " = ?", Integer.class, jobId, target.id());
            // Both foreign keys use ON DELETE SET NULL. Never let a deletion modify another import.
            if (jdbc.queryForObject("select count(*) from cad_info_point_candidates where " + target.reference()
                    + " = ? and job_id <> ?", Integer.class, target.id(), jobId) > 0) {
                blocked.add(blocked(target, label, "存在跨任务的候选引用，请先核对关联"));
            } else if (target.room() && publication.roomCreatesCabinet(jobId, target.id())) {
                blocked.add(blocked(target, label, "该房间已用于新建机柜，请先调整机柜归属或处理方式并保存复核"));
            } else if (target.room()) {
                rooms.add(new Item(target.kind(), target.id(), code, label, dependents));
                affectedPoints += dependents;
            } else {
                points.add(new Item(target.kind(), target.id(), code, label, dependents));
                unmergedSources += dependents;
            }
        }
        List<Item> deletable = new ArrayList<>(rooms);
        deletable.addAll(points);
        return new Plan(List.copyOf(deletable), List.copyOf(blocked), affectedPoints, unmergedSources);
    }

    static Outcome apply(JdbcTemplate jdbc, CadPlanPublication publication, long jobId, Plan plan) {
        int affectedPoints = 0, unmergedSources = 0;
        List<Map<String, Object>> records = new ArrayList<>();
        for (Item item : plan.deletable()) {
            if ("ROOM".equals(item.kind())) {
                publication.detachRoom(jobId, item.id());
                affectedPoints += jdbc.update("""
                    update cad_info_point_candidates set room_candidate_id = null, confirmed = false,
                        review_protected = true, updated_at = now() where job_id = ? and room_candidate_id = ?
                    """, jobId, item.id());
            } else {
                unmergedSources += jdbc.update("""
                    update cad_info_point_candidates set merged_into_id = null, action = 'CREATE', confirmed = false,
                        review_protected = true, updated_at = now() where job_id = ? and merged_into_id = ?
                    """, jobId, item.id());
            }
            jdbc.update("delete from cad_candidate_evidence where job_id = ? and candidate_type = ? and candidate_id = ?",
                jobId, item.kind(), item.id());
            jdbc.update("delete from " + new Target(item.kind(), item.id()).table() + " where job_id = ? and id = ?",
                jobId, item.id());
            records.add(item.row());
        }
        return new Outcome(affectedPoints, unmergedSources, List.copyOf(records));
    }

    private static Map<String, Object> blocked(Target target, String label, String reason) {
        return Map.of("kind", target.kind(), "id", target.id(), "label", label, "reason", reason);
    }
}
