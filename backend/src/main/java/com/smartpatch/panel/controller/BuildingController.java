package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.BuildingMapper;
import com.smartpatch.panel.model.entity.Building;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/buildings")
@RequiredArgsConstructor
public class BuildingController extends BaseCrudController<Building> {

    private final BuildingMapper buildingMapper;

    @Override
    protected BaseMapper<Building> getMapper() {
        return buildingMapper;
    }
}
