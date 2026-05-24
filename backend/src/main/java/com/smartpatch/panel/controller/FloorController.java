package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.FloorMapper;
import com.smartpatch.panel.model.entity.Floor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/floors")
@RequiredArgsConstructor
public class FloorController extends BaseCrudController<Floor> {

    private final FloorMapper floorMapper;

    @Override
    protected BaseMapper<Floor> getMapper() {
        return floorMapper;
    }
}
