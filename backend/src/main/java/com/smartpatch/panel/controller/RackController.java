package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.RackMapper;
import com.smartpatch.panel.model.entity.Rack;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import com.smartpatch.panel.rack.RackVisualizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/racks")
@RequiredArgsConstructor
public class RackController extends BaseCrudController<Rack> {

    private final RackMapper rackMapper;
    private final RackVisualizationService rackVisualizationService;
    private final JdbcTemplate jdbcTemplate;

    @Override
    protected BaseMapper<Rack> getMapper() {
        return rackMapper;
    }

    @Override
    @GetMapping
    public IPage<Rack> page(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "10") long size
    ) {
        HttpServletRequest request = currentRequest();
        Long roomId = longParam(request, "roomId");
        String keyword = request == null ? null : request.getParameter("keyword");
        QueryWrapper<Rack> wrapper = new QueryWrapper<Rack>().orderByDesc("id");
        if (roomId != null) {
            wrapper.eq("room_id", roomId);
        }
        if (StringUtils.hasText(keyword)) {
            String like = keyword.trim();
            wrapper.and(query -> query
                .like("code", like)
                .or()
                .like("name", like)
                .or()
                .like("remark", like)
            );
        }
        return rackMapper.selectPage(new Page<>(current, size), wrapper);
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private Long longParam(HttpServletRequest request, String name) {
        if (request == null || !StringUtils.hasText(request.getParameter(name))) {
            return null;
        }
        return Long.parseLong(request.getParameter(name));
    }

    @GetMapping("/{id}/visualization")
    public Map<String, Object> visualization(@PathVariable Long id) {
        findById(id);
        return rackVisualizationService.visualization(id);
    }

    @Override
    @DeleteMapping("/{id}")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        if (rackMapper.selectById(id) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        cleanRackResources(id);
        int deleted = rackMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        return Map.of("deleted", true, "id", id);
    }

    private void cleanRackResources(Long rackId) {
        jdbcTemplate.update("delete from planned_port_links where rack_id = ?", rackId);
        jdbcTemplate.update("delete from actual_port_links where rack_id = ?", rackId);
        jdbcTemplate.update(
            """
                delete from links
                where (source_type = 'PORT' and source_id in (
                    select p.id from ports p join devices d on d.id = p.device_id where d.rack_id = ?
                ))
                   or (target_type = 'PORT' and target_id in (
                    select p.id from ports p join devices d on d.id = p.device_id where d.rack_id = ?
                ))
                """,
            rackId,
            rackId
        );
        jdbcTemplate.update(
            """
                delete from ports
                where device_id in (select id from devices where rack_id = ?)
                """,
            rackId
        );
        jdbcTemplate.update("delete from devices where rack_id = ?", rackId);
    }
}
