package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.RoomMapper;
import com.smartpatch.panel.model.entity.Room;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
public class RoomController extends BaseCrudController<Room> {

    private final RoomMapper roomMapper;

    @Override
    protected BaseMapper<Room> getMapper() {
        return roomMapper;
    }
}
