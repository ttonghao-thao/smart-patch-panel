package com.smartpatch.panel.resource;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class GenericCrudService {

    private final JdbcTemplate jdbcTemplate;
    private final ResourceRegistry registry;

    public Map<String, Object> page(String resourceKey, int current, int size, String keyword) {
        CrudResource resource = registry.require(resourceKey);
        return page(resource, current, size, keyword);
    }

    public Map<String, Object> page(String apiGroup, String resourceKey, int current, int size, String keyword) {
        return page(registry.require(resourceKey, apiGroup), current, size, keyword);
    }

    private Map<String, Object> page(CrudResource resource, int current, int size, String keyword) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        long offset = (safeCurrent - 1L) * safeSize;
        List<Object> params = new ArrayList<>();
        String where = buildWhere(resource, keyword, params);
        if ("device_models".equals(resource.tableName())) {
            where = StringUtils.hasText(where)
                ? where + " and configuration_status = 'READY' and panel_medium is distinct from 'FIBER'"
                : " where configuration_status = 'READY' and panel_medium is distinct from 'FIBER'";
        }

        Long total = jdbcTemplate.queryForObject("select count(*) from " + resource.tableName() + where, Long.class, params.toArray());
        String order = "basic-data".equals(resource.apiGroup()) ? "sort_order, id" : "id desc";
        params.add(safeSize);
        params.add(offset);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            "select * from " + resource.tableName() + where + " order by " + order + " limit ? offset ?",
            params.toArray()
        ).stream().map(record -> sanitize(resource, record)).toList();
        return Map.of("records", records, "total", total == null ? 0 : total, "current", safeCurrent, "size", safeSize);
    }

    public Map<String, Object> findById(String resourceKey, Long id) {
        CrudResource resource = registry.require(resourceKey);
        return findById(resource, id);
    }

    public Map<String, Object> findById(String apiGroup, String resourceKey, Long id) {
        return findById(registry.require(resourceKey, apiGroup), id);
    }

    private Map<String, Object> findById(CrudResource resource, Long id) {
        try {
            return sanitize(resource, jdbcTemplate.queryForMap("select * from " + resource.tableName() + " where id = ?", id));
        } catch (EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
    }

    @Transactional
    public Map<String, Object> create(String resourceKey, Map<String, Object> payload) {
        CrudResource resource = registry.require(resourceKey);
        return create(resource, payload);
    }

    @Transactional
    public Map<String, Object> create(String apiGroup, String resourceKey, Map<String, Object> payload) {
        return create(registry.require(resourceKey, apiGroup), payload);
    }

    private Map<String, Object> create(CrudResource resource, Map<String, Object> payload) {
        assertMutable(resource);
        rejectLegacyMqttMutation(resource);
        rejectDeviceModelMutation(resource);
        Map<String, Object> values = filterWritable(resource, payload);
        if (values.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No writable fields supplied");
        }
        normalizeMqttConfig(resource, values);
        assertMqttConfigRules(resource, null, values);
        normalizeDeviceModel(resource, values, true);

        String columns = String.join(", ", values.keySet());
        String placeholders = String.join(", ", values.keySet().stream().map(this::placeholder).toList());
        String sql = "insert into " + resource.tableName() + " (" + columns + ") values (" + placeholders + ")";

        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            jdbcTemplate.update(connection -> {
                PreparedStatement statement = connection.prepareStatement(sql, new String[] {"id"});
                int index = 1;
                for (Object value : values.values()) {
                    statement.setObject(index++, value);
                }
                return statement;
            }, keyHolder);
        } catch (DataIntegrityViolationException ex) {
            throw dataIntegrityException(resource, ex);
        }

        Long key = keyHolder.getKeyAs(Long.class);
        if (key == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "新增数据后未返回记录ID");
        }
        return findById(resource, key);
    }

    @Transactional
    public Map<String, Object> update(String resourceKey, Long id, Map<String, Object> payload) {
        CrudResource resource = registry.require(resourceKey);
        return update(resource, id, payload);
    }

    @Transactional
    public Map<String, Object> update(String apiGroup, String resourceKey, Long id, Map<String, Object> payload) {
        return update(registry.require(resourceKey, apiGroup), id, payload);
    }

    private Map<String, Object> update(CrudResource resource, Long id, Map<String, Object> payload) {
        assertMutable(resource);
        rejectLegacyMqttMutation(resource);
        rejectDeviceModelMutation(resource);
        Map<String, Object> values = filterWritable(resource, payload, true);
        if (values.isEmpty()) {
            return findById(resource, id);
        }
        normalizeMqttConfig(resource, values);
        assertMqttConfigRules(resource, id, values);
        normalizeDeviceModel(resource, values, false);

        List<Object> params = new ArrayList<>(values.values());
        params.add(id);
        String sets = String.join(", ", values.keySet().stream().map(column -> column + " = " + placeholder(column)).toList());
        int updated;
        try {
            updated = jdbcTemplate.update(
                "update " + resource.tableName() + " set " + sets + ", updated_at = now() where id = ?",
                params.toArray()
            );
        } catch (DataIntegrityViolationException ex) {
            throw dataIntegrityException(resource, ex);
        }
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return findById(resource, id);
    }

    @Transactional
    public Map<String, Object> delete(String resourceKey, Long id) {
        CrudResource resource = registry.require(resourceKey);
        return delete(resource, id);
    }

    @Transactional
    public Map<String, Object> delete(String apiGroup, String resourceKey, Long id) {
        return delete(registry.require(resourceKey, apiGroup), id);
    }

    private Map<String, Object> delete(CrudResource resource, Long id) {
        assertMutable(resource);
        rejectLegacyMqttMutation(resource);
        rejectDeviceModelMutation(resource);
        assertDeletable(resource, id);
        int deleted = jdbcTemplate.update("delete from " + resource.tableName() + " where id = ?", id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    private void assertDeletable(CrudResource resource, Long id) {
        if (!"device_models".equals(resource.tableName())) {
            return;
        }
        Long count = jdbcTemplate.queryForObject(
            "select count(*) from device_models where id = ? and system_default = true",
            Long.class,
            id
        );
        if (count != null && count > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "系统默认设备模板不可删除");
        }
    }

    private void assertMqttConfigRules(CrudResource resource, Long id, Map<String, Object> values) {
        if (!"mqtt_client_configs".equals(resource.tableName())) {
            return;
        }
        String customerId = text(values.get("customer_id"));
        if (!StringUtils.hasText(customerId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "租户ID不能为空");
        }
        int customerType = integerValue(values.get("customer_type"), 1);
        if (customerType != 0 && customerType != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "租户类型只能是 0 或 1");
        }
        if (customerType == 0) {
            String sql = id == null
                ? "select count(*) from mqtt_client_configs where customer_type = 0"
                : "select count(*) from mqtt_client_configs where customer_type = 0 and id <> ?";
            Long count = id == null
                ? jdbcTemplate.queryForObject(sql, Long.class)
                : jdbcTemplate.queryForObject(sql, Long.class, id);
            if (count != null && count > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "系统默认租户只能配置一条");
            }
        }
    }

    private void normalizeMqttConfig(CrudResource resource, Map<String, Object> values) {
        if (!"mqtt_client_configs".equals(resource.tableName())) {
            return;
        }
        if (values.containsKey("customer_id")) {
            values.put("customer_id", text(values.get("customer_id")));
        }
        if (!values.containsKey("customer_type")) {
            values.put("customer_type", 1);
        }
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private int integerValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private ResponseStatusException dataIntegrityException(CrudResource resource, DataIntegrityViolationException ex) {
        String message = String.valueOf(ex.getMostSpecificCause().getMessage());
        if ("mqtt_client_configs".equals(resource.tableName())) {
            if (message.contains("uk_mqtt_client_configs_customer_id")) {
                return new ResponseStatusException(HttpStatus.CONFLICT, "租户ID已存在", ex);
            }
            if (message.contains("uk_mqtt_client_configs_single_default")) {
                return new ResponseStatusException(HttpStatus.CONFLICT, "系统默认租户只能配置一条", ex);
            }
        }
        if ("basic-data".equals(resource.apiGroup()) && ex instanceof org.springframework.dao.DuplicateKeyException) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "分类编码已存在", ex);
        }
        if ("device_models".equals(resource.tableName())) {
            if (message.contains("uk_device_models_model_code")) {
                return new ResponseStatusException(HttpStatus.CONFLICT, "设备型号已存在", ex);
            }
        }
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "数据不满足唯一性或外键约束", ex);
    }

    private void rejectLegacyMqttMutation(CrudResource resource) {
        if ("mqtt_client_configs".equals(resource.tableName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请通过系统配置页面维护 MQTT 客户端配置");
        }
    }

    private void assertMutable(CrudResource resource) {
        if (!resource.mutable()) {
            throw new ResponseStatusException(
                HttpStatus.METHOD_NOT_ALLOWED,
                "该资源由设备上报或专用业务流程维护，通用接口只允许查询"
            );
        }
    }

    private void rejectDeviceModelMutation(CrudResource resource) {
        if ("device_models".equals(resource.tableName()) || "device_model_ports".equals(resource.tableName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请通过设备型号管理完成型号与端口配置");
        }
    }

    private void normalizeDeviceModel(CrudResource resource, Map<String, Object> values, boolean creating) {
        if (!"device_models".equals(resource.tableName())) {
            return;
        }
        if (values.containsKey("model_code")) {
            values.put("model_code", text(values.get("model_code")).toUpperCase(java.util.Locale.ROOT));
        }
        if (values.containsKey("device_category")) {
            String category = text(values.get("device_category")).toUpperCase(java.util.Locale.ROOT);
            if (!List.of("SWITCH", "ELECTRONIC_PATCH_PANEL", "DTU").contains(category)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备类型只能是交换机、配线架或DTU设备");
            }
            values.put("device_category", category);
        }
        if (creating) {
            if (!StringUtils.hasText(text(values.get("model_code")))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备型号不能为空");
            }
            if (values.get("brand_id") == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备品牌不能为空");
            }
            if (!values.containsKey("device_category")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备类型不能为空");
            }
        }
    }

    private String buildWhere(CrudResource resource, String keyword, List<Object> params) {
        if (!StringUtils.hasText(keyword) || resource.searchableColumns().isEmpty()) {
            return "";
        }
        String like = "%" + keyword.trim() + "%";
        String clauses = String.join(" or ", resource.searchableColumns().stream().map(column -> column + " ilike ?").toList());
        resource.searchableColumns().forEach(column -> params.add(like));
        return " where (" + clauses + ")";
    }

    private Map<String, Object> filterWritable(CrudResource resource, Map<String, Object> payload) {
        return filterWritable(resource, payload, false);
    }

    private Map<String, Object> filterWritable(CrudResource resource, Map<String, Object> payload, boolean updating) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String column : resource.writableColumns()) {
            if (payload.containsKey(column)) {
                Object value = payload.get(column);
                if (updating && resource.sensitiveColumns().contains(column)
                    && (value == null || String.valueOf(value).isBlank() || "********".equals(value))) {
                    continue;
                }
                values.put(column, normalizeValue(column, value));
            }
        }
        return values;
    }

    private Map<String, Object> sanitize(CrudResource resource, Map<String, Object> source) {
        if (resource.sensitiveColumns().isEmpty()) {
            return source;
        }
        Map<String, Object> sanitized = new LinkedHashMap<>(source);
        for (String column : resource.sensitiveColumns()) {
            Object value = sanitized.remove(column);
            sanitized.put(column + "_configured", value != null && !String.valueOf(value).isBlank());
        }
        return sanitized;
    }

    private Object normalizeValue(String column, Object value) {
        if (value == null || !isJsonColumn(column)) {
            return value;
        }
        if (value instanceof String text) {
            return text.isBlank() ? "{}" : text;
        }
        return String.valueOf(value);
    }

    private String placeholder(String column) {
        return isJsonColumn(column) ? "?::jsonb" : "?";
    }

    private boolean isJsonColumn(String column) {
        return column.endsWith("_json")
            || column.endsWith("_oids")
            || column.equals("payload")
            || column.equals("raw_payload")
            || column.equals("request_payload")
            || column.equals("raw_result")
            || column.equals("capability_json");
    }
}
