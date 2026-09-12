package com.smartpatch.panel.service;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CadRecognitionRuleService {

    private static final Set<String> SERVICE_TYPES = Set.of(
        "DATA", "VOICE", "ACCESS_CONTROL", "SURVEILLANCE", "AP", "PRINTER", "OTHER"
    );
    private final JdbcTemplate jdbcTemplate;
    private final NmsOperationAuditService auditService;

    public List<Map<String, Object>> list(Long buildingId) {
        requireBuilding(buildingId);
        return jdbcTemplate.queryForList(
            """
            select id, building_id as "buildingId", source_pattern as "sourcePattern",
                   service_type as "serviceType", enabled, created_by as "createdBy",
                   created_at as "createdAt", updated_at as "updatedAt"
            from cad_recognition_rules where building_id = ? order by id
            """,
            buildingId
        );
    }

    @Transactional
    public Map<String, Object> create(Map<String, Object> payload, String operator) {
        Long buildingId = positiveLong(payload.get("buildingId"), "请选择楼栋");
        requireBuilding(buildingId);
        Rule rule = validate(payload);
        try {
            Long id = jdbcTemplate.queryForObject(
                "insert into cad_recognition_rules(building_id, source_pattern, service_type, enabled, created_by) values (?, ?, ?, ?, ?) returning id",
                Long.class, buildingId, rule.sourcePattern(), rule.serviceType(), rule.enabled(), operator
            );
            Map<String, Object> result = find(id);
            auditService.log(operator, "CAD_RECOGNITION_RULE_CREATE", "BUILDING", buildingId, result, "SUCCESS", "CAD识别规则已创建");
            return result;
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该楼栋已存在相同来源格式", error);
        }
    }

    @Transactional
    public Map<String, Object> update(Long id, Map<String, Object> payload, String operator) {
        Rule rule = validate(payload);
        try {
            int updated = jdbcTemplate.update(
                "update cad_recognition_rules set source_pattern = ?, service_type = ?, enabled = ?, updated_at = now() where id = ?",
                rule.sourcePattern(), rule.serviceType(), rule.enabled(), id
            );
            if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD识别规则不存在");
            Map<String, Object> result = find(id);
            auditService.log(operator, "CAD_RECOGNITION_RULE_UPDATE", "CAD_RECOGNITION_RULE", id, result, "SUCCESS", "CAD识别规则已更新");
            return result;
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该楼栋已存在相同来源格式", error);
        }
    }

    @Transactional
    public Map<String, Object> delete(Long id, String operator) {
        Map<String, Object> existing = find(id);
        jdbcTemplate.update("delete from cad_recognition_rules where id = ?", id);
        auditService.log(operator, "CAD_RECOGNITION_RULE_DELETE", "CAD_RECOGNITION_RULE", id, existing, "SUCCESS", "CAD识别规则已删除");
        return Map.of("deleted", true, "id", id);
    }

    private Rule validate(Map<String, Object> payload) {
        String sourcePattern = String.valueOf(payload.getOrDefault("sourcePattern", "")).trim().toUpperCase(Locale.ROOT);
        if (sourcePattern.isBlank() || sourcePattern.length() > 128 || sourcePattern.chars().filter(ch -> ch == '#').count() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "来源格式必须包含且只包含一个 # 数字占位符，最长128字符");
        }
        String serviceType = String.valueOf(payload.getOrDefault("serviceType", "")).trim().toUpperCase(Locale.ROOT);
        if (!SERVICE_TYPES.contains(serviceType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点类型不合法");
        }
        // Compile the exact converter expression here so invalid or pathological
        // syntax cannot enter the persisted rule set.
        Pattern.compile("^" + Pattern.quote(sourcePattern).replace("#", "\\E\\d+\\Q") + "$", Pattern.CASE_INSENSITIVE);
        return new Rule(sourcePattern, serviceType, !Boolean.FALSE.equals(payload.get("enabled")));
    }

    private Map<String, Object> find(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "select id, building_id as \"buildingId\", source_pattern as \"sourcePattern\", service_type as \"serviceType\", enabled, created_by as \"createdBy\", created_at as \"createdAt\", updated_at as \"updatedAt\" from cad_recognition_rules where id = ?",
            id
        );
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CAD识别规则不存在");
        return rows.get(0);
    }

    private void requireBuilding(Long id) {
        if (id == null || Boolean.FALSE.equals(jdbcTemplate.queryForObject("select exists(select 1 from buildings where id = ?)", Boolean.class, id))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "楼栋不存在");
        }
    }

    private Long positiveLong(Object value, String message) {
        try {
            long result = Long.parseLong(String.valueOf(value));
            if (result > 0) return result;
        } catch (RuntimeException ignored) {
            // handled below
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private record Rule(String sourcePattern, String serviceType, boolean enabled) { }
}
