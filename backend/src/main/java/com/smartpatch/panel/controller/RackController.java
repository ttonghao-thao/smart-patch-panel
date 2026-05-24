package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.mapper.RackMapper;
import com.smartpatch.panel.model.entity.Device;
import com.smartpatch.panel.model.entity.Rack;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/racks")
@RequiredArgsConstructor
public class RackController extends BaseCrudController<Rack> {

    private final RackMapper rackMapper;
    private final DeviceMapper deviceMapper;

    @Override
    protected BaseMapper<Rack> getMapper() {
        return rackMapper;
    }

    @GetMapping("/{id}/visualization")
    public Map<String, Object> visualization(@PathVariable Long id) {
        Rack rack = findById(id);
        return Map.of(
            "rack",
            rack,
            "devices",
            deviceMapper.selectList(
                new LambdaQueryWrapper<Device>()
                    .eq(Device::getRackId, id)
                    .orderByDesc(Device::getStartU)
            )
        );
    }
}
