package com.smartpatch.panel.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/system/device-brands")
@RequiredArgsConstructor
public class DeviceBrandController {

    private final JdbcTemplate jdbcTemplate;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> page(
        @RequestParam(defaultValue = "1") int current,
        @RequestParam(defaultValue = "10") int size,
        @RequestParam(required = false) String keyword
    ) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int offset = (safeCurrent - 1) * safeSize;
        List<Object> params = new ArrayList<>();
        String where = "";
        if (StringUtils.hasText(keyword)) {
            where = " where code ilike ? or name ilike ?";
            String like = "%" + keyword.trim() + "%";
            params.add(like);
            params.add(like);
        }
        Long total = jdbcTemplate.queryForObject(
            "select count(*) from device_brands" + where,
            Long.class,
            params.toArray()
        );
        params.add(safeSize);
        params.add(offset);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            "select id, code, name, remark, created_at, updated_at from device_brands" + where + " order by id desc limit ? offset ?",
            params.toArray()
        );
        return Map.of(
            "records", records,
            "total", total == null ? 0 : total,
            "current", safeCurrent,
            "size", safeSize
        );
    }

    @PostMapping
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> create(@Valid @RequestBody DeviceBrandRequest request) {
        String code = normalizeCode(request.code());
        String name = request.name().trim();
        assertUnique(code, name, null);
        try {
            return jdbcTemplate.queryForMap(
                "insert into device_brands(code, name, remark) values (?, ?, ?) returning *",
                code,
                name,
                trimmedOrNull(request.remark())
            );
        } catch (DataIntegrityViolationException ex) {
            throw uniqueConflict(ex);
        }
    }

    @PutMapping("/{id}")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> update(@PathVariable Long id, @Valid @RequestBody DeviceBrandRequest request) {
        requireBrand(id);
        String code = normalizeCode(request.code());
        String name = request.name().trim();
        assertUnique(code, name, id);
        try {
            jdbcTemplate.update(
                "update device_brands set code = ?, name = ?, remark = ?, updated_at = now() where id = ?",
                code,
                name,
                trimmedOrNull(request.remark()),
                id
            );
        } catch (DataIntegrityViolationException ex) {
            throw uniqueConflict(ex);
        }
        return requireBrand(id);
    }

    @DeleteMapping("/{id}")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> delete(@PathVariable Long id) {
        requireBrand(id);
        Long modelCount = jdbcTemplate.queryForObject("select count(*) from device_models where brand_id = ?", Long.class, id);
        if (modelCount != null && modelCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该品牌已被设备型号使用，不能删除");
        }
        int deleted = jdbcTemplate.update("delete from device_brands where id = ?", id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备品牌不存在");
        }
        return Map.of("deleted", true, "id", id);
    }

    private Map<String, Object> requireBrand(Long id) {
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            "select id, code, name, remark, created_at, updated_at from device_brands where id = ?",
            id
        );
        if (records.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备品牌不存在");
        }
        return records.get(0);
    }

    private void assertUnique(String code, String name, Long id) {
        String suffix = id == null ? "" : " and id <> ?";
        Long codeCount = id == null
            ? jdbcTemplate.queryForObject("select count(*) from device_brands where lower(code) = lower(?)", Long.class, code)
            : jdbcTemplate.queryForObject("select count(*) from device_brands where lower(code) = lower(?)" + suffix, Long.class, code, id);
        if (codeCount != null && codeCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "品牌编号已存在");
        }
        Long nameCount = id == null
            ? jdbcTemplate.queryForObject("select count(*) from device_brands where lower(name) = lower(?)", Long.class, name)
            : jdbcTemplate.queryForObject("select count(*) from device_brands where lower(name) = lower(?)" + suffix, Long.class, name, id);
        if (nameCount != null && nameCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "品牌名称已存在");
        }
    }

    private String normalizeCode(String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private String trimmedOrNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private ResponseStatusException uniqueConflict(DataIntegrityViolationException ex) {
        String message = String.valueOf(ex.getMostSpecificCause().getMessage());
        if (message.contains("uk_device_brands_code_ci")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "品牌编号已存在", ex);
        }
        if (message.contains("uk_device_brands_name_ci") || message.contains("device_brands_name_key")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "品牌名称已存在", ex);
        }
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备品牌不满足唯一性或关联约束", ex);
    }

    public record DeviceBrandRequest(
        @NotBlank(message = "品牌编号不能为空")
        @Size(max = 64, message = "品牌编号不能超过64个字符")
        String code,
        @NotBlank(message = "品牌名称不能为空")
        @Size(max = 128, message = "品牌名称不能超过128个字符")
        String name,
        @Size(max = 500, message = "备注不能超过500个字符")
        String remark
    ) {
    }
}
