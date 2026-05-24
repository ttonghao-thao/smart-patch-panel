package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.model.entity.Device;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices")
@RequiredArgsConstructor
public class DeviceController extends BaseCrudController<Device> {

    private final DeviceMapper deviceMapper;

    @Override
    protected BaseMapper<Device> getMapper() {
        return deviceMapper;
    }
}
