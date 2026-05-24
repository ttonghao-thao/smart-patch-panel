package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.PortMapper;
import com.smartpatch.panel.model.entity.Port;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ports")
@RequiredArgsConstructor
public class PortController extends BaseCrudController<Port> {

    private final PortMapper portMapper;

    @Override
    protected BaseMapper<Port> getMapper() {
        return portMapper;
    }
}
