package com.smartpatch.panel.service;

import com.smartpatch.panel.resource.GenericCrudService;
import com.smartpatch.panel.resource.ResourceRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class BasicDataService {

    private static final String GROUP = "basic-data";
    private final JdbcTemplate jdbc;
    private final ResourceRegistry registry;
    private final GenericCrudService crud;

    private static final Set<String> ICONS = loadIcons();

    private static Set<String> loadIcons() {
        try {
            return Set.copyOf(new ClassPathResource("mdi-keys.txt")
                .getContentAsString(StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new IllegalStateException("无法读取预置图标清单", e);
        }
    }

    private Map<String, Object> fields(Map<String, Object> payload) {
        var values = new LinkedHashMap<>(payload);
        if (values.containsKey("iconKey")) {
            values.put("icon_key", values.remove("iconKey"));
        }
        Object category = values.get("category_name");
        if (category != null && (!(category instanceof String group) || group.length() > 64)) {
            throw badRequest("设备分类最多 64 个字符");
        }
        Object key = values.get("icon_key");
        if (key != null && (!(key instanceof String text) || text.length() > 128 || !ICONS.contains(text))) {
            throw badRequest("请选择预置图标");
        }
        return values;
    }

    private Map<String, Object> present(Map<String, Object> row) {
        if (row.containsKey("icon_key")) row.put("iconKey", row.remove("icon_key"));
        return row;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> page(String type, int current, int size, String keyword) {
        var result = crud.page(GROUP, type, current, size, keyword);
        var records = (List<Map<String, Object>>) result.get("records");
        records.forEach(this::present);
        if ("device-types".equals(type)) {
            var codes = records.stream().filter(row -> !Boolean.TRUE.equals(row.get("builtin")))
                .map(row -> (String) row.get("code")).toList();
            var referenced = referencedDeviceTypes(codes);
            records.forEach(row -> row.put("assetCapabilitiesLocked",
                Boolean.TRUE.equals(row.get("builtin")) || referenced.contains(row.get("code"))));
        }
        return result;
    }

    public List<Map<String, Object>> options(String type) {
        return jdbc.queryForList("select * from " + table(type) + " order by sort_order, id").stream().map(this::present).toList();
    }

    @Transactional
    public Map<String, Object> create(String type, Map<String, Object> payload) {
        var values = fields(payload);
        String code = text(payload.get("code")).toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_+\\-]{0,63}")) {
            throw badRequest("编码须以字母开头，使用字母、数字、下划线、加号或连字符，最多 64 位");
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from " + table(type) + " where upper(code) = ?)", Boolean.class, code
        ))) {
            throw conflict("分类编码已存在");
        }
        values.put("code", code);
        values.put("name", name(payload.get("name")));
        return present(crud.create(GROUP, type, values));
    }

    @Transactional
    public Map<String, Object> update(String type, long id, Map<String, Object> payload) {
        Map<String, Object> stored = lock(type, id);
        var values = fields(payload);
        String code = (String) stored.get("code");
        if (values.containsKey("code") && !Objects.equals(values.remove("code"), code)) {
            throw badRequest("分类编码不可修改");
        }
        boolean builtin = Boolean.TRUE.equals(stored.get("builtin"));
        if (builtin && Boolean.TRUE.equals(stored.get("enabled")) && Boolean.FALSE.equals(values.get("enabled"))
            && required(type, code)) {
            throw conflict("系统必需分类不可停用");
        }
        if (values.containsKey("name")) {
            values.put("name", name(values.get("name")));
        }
        boolean attributesChanged = semanticFields(type).stream()
            .anyMatch(field -> values.containsKey(field) && !Objects.equals(values.get(field), stored.get(field)));
        if (attributesChanged && (builtin || referenced(type, code))) {
            throw conflict("内置或已有引用的分类不可修改业务属性");
        }
        return present(crud.update(GROUP, type, id, values));
    }

    @Transactional
    public Map<String, Object> delete(String type, long id) {
        Map<String, Object> stored = lock(type, id);
        if (Boolean.TRUE.equals(stored.get("builtin"))) {
            throw conflict("内置分类不可删除");
        }
        try {
            // The database rejects deletion even when a reference is being added concurrently.
            return crud.delete(GROUP, type, id);
        } catch (DataIntegrityViolationException error) {
            throw conflict("分类已有业务引用，可停用但不可删除");
        }
    }

    private String table(String type) {
        return registry.require(type, GROUP).tableName();
    }

    private Map<String, Object> lock(String type, long id) {
        return jdbc.queryForList("select * from " + table(type) + " where id = ? for update", id)
            .stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "分类不存在"));
    }

    private boolean required(String type, String code) {
        return switch (type) {
            case "port-types" -> "RJ45".equals(code);
            case "room-types" -> List.of("NORMAL", "WIRING").contains(code);
            default -> true;
        };
    }

    private List<String> semanticFields(String type) {
        return switch (type) {
            case "device-types" -> List.of("supports_ip", "supports_ports", "supports_rack");
            case "port-types" -> List.of("interface_category", "media");
            case "room-types" -> List.of("base_category");
            default -> List.of();
        };
    }

    private Set<String> referencedDeviceTypes(List<String> codes) {
        if (codes.isEmpty()) return Set.of();
        return Set.copyOf(new NamedParameterJdbcTemplate(jdbc).queryForList("""
            select device_type from devices where device_type in (:codes)
            union select device_category from device_models where device_category in (:codes)
            """, Map.of("codes", codes), String.class));
    }

    private boolean referenced(String type, String code) {
        if ("device-types".equals(type)) return referencedDeviceTypes(List.of(code)).contains(code);
        String sql = switch (type) {
            case "port-types" -> "select exists(select 1 from ports where port_type = ? union all select 1 from device_model_ports where port_type = ?)";
            case "room-types" -> "select exists(select 1 from rooms where classification_code = ?)";
            default -> throw badRequest("无效分类");
        };
        return Boolean.TRUE.equals("room-types".equals(type)
            ? jdbc.queryForObject(sql, Boolean.class, code)
            : jdbc.queryForObject(sql, Boolean.class, code, code));
    }

    private String name(Object value) {
        String name = text(value);
        if (name.isBlank() || name.length() > 128) {
            throw badRequest("名称不能为空且最多 128 个字符");
        }
        return name;
    }

    private String text(Object value) {
        return value instanceof String string ? string.trim() : "";
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
