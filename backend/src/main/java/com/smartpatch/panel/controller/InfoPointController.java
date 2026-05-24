package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.InfoPointMapper;
import com.smartpatch.panel.model.entity.InfoPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/info-points")
@RequiredArgsConstructor
public class InfoPointController extends BaseCrudController<InfoPoint> {

    private final InfoPointMapper infoPointMapper;

    @Override
    protected BaseMapper<InfoPoint> getMapper() {
        return infoPointMapper;
    }
}
