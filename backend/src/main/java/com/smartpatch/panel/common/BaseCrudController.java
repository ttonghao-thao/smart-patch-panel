package com.smartpatch.panel.common;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

public abstract class BaseCrudController<T> {

    protected abstract BaseMapper<T> getMapper();

    @GetMapping
    public IPage<T> page(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "10") long size
    ) {
        return getMapper().selectPage(new Page<>(current, size), new QueryWrapper<T>().orderByDesc("id"));
    }

    @GetMapping("/{id}")
    public T findById(@PathVariable Long id) {
        T entity = getMapper().selectById(id);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return entity;
    }

    @PostMapping
    @CacheEvict(value = "dashboard", allEntries = true)
    public T create(@Valid @RequestBody T entity) {
        getMapper().insert(entity);
        return entity;
    }

    @PutMapping("/{id}")
    @CacheEvict(value = "dashboard", allEntries = true)
    public T update(@PathVariable Long id, @Valid @RequestBody T entity) {
        new BeanWrapperImpl(entity).setPropertyValue("id", id);
        int updated = getMapper().updateById(entity);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return getMapper().selectById(id);
    }

    @DeleteMapping("/{id}")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        int deleted = getMapper().deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }
}
