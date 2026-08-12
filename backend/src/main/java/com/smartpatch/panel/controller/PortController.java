package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.PortMapper;
import com.smartpatch.panel.model.entity.Port;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ports")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class PortController extends BaseCrudController<Port> {

    private final PortMapper portMapper;

    @Override
    protected BaseMapper<Port> getMapper() {
        return portMapper;
    }

    @Override
    @PostMapping
    @PreAuthorize("denyAll()")
    public Port create(@Valid @RequestBody Port entity) {
        return super.create(entity);
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("denyAll()")
    public Port update(@PathVariable Long id, @Valid @RequestBody Port entity) {
        return super.update(id, entity);
    }

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("denyAll()")
    public Map<String, Object> delete(@PathVariable Long id) {
        return super.delete(id);
    }
}
