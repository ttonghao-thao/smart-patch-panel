package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.FloorMapper;
import com.smartpatch.panel.mapper.RoomMapper;
import com.smartpatch.panel.model.entity.Floor;
import com.smartpatch.panel.model.entity.Room;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class RoomControllerTest {

    @Test
    void createGeneratesRoomCodeAndAllowsBothRoomTypes() {
        RoomMapper roomMapper = mock(RoomMapper.class);
        FloorMapper floorMapper = mock(FloorMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RoomController controller = new RoomController(roomMapper, floorMapper, jdbcTemplate);
        when(floorMapper.selectById(3L)).thenReturn(new Floor());
        Room room = new Room();
        room.setFloorId(3L);
        room.setName("弱电办公室");
        room.setNormalRoom(true);
        room.setWiringRoom(true);

        controller.create(room);

        assertNotNull(room.getCode());
        assertEquals("NORMAL,WIRING", room.getRoomType());
        verify(roomMapper).insert(room);
    }

    @Test
    void createRejectsRoomWithoutAnyType() {
        RoomMapper roomMapper = mock(RoomMapper.class);
        FloorMapper floorMapper = mock(FloorMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RoomController controller = new RoomController(roomMapper, floorMapper, jdbcTemplate);
        when(floorMapper.selectById(3L)).thenReturn(new Floor());
        Room room = new Room();
        room.setFloorId(3L);
        room.setName("空房间");
        room.setNormalRoom(false);
        room.setWiringRoom(false);

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.create(room));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(roomMapper, never()).insert(room);
    }

    @Test
    void updatePreservesFloorAndRoomCodeButAllowsNameAndTypeChange() {
        RoomMapper roomMapper = mock(RoomMapper.class);
        FloorMapper floorMapper = mock(FloorMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RoomController controller = new RoomController(roomMapper, floorMapper, jdbcTemplate);
        Floor floor = new Floor();
        when(floorMapper.selectById(3L)).thenReturn(floor);
        Room existing = new Room();
        existing.setId(9L);
        existing.setFloorId(3L);
        existing.setCode("101");
        existing.setName("办公室");
        existing.setNormalRoom(true);
        existing.setWiringRoom(false);
        Room updated = new Room();
        updated.setId(9L);
        updated.setFloorId(3L);
        updated.setCode("101");
        updated.setName("弱电办公室");
        updated.setNormalRoom(true);
        updated.setWiringRoom(true);
        when(roomMapper.selectById(9L)).thenReturn(existing, updated);
        when(roomMapper.updateById(org.mockito.ArgumentMatchers.any(Room.class))).thenReturn(1);

        Room payload = new Room();
        payload.setFloorId(99L);
        payload.setCode("999");
        payload.setName("弱电办公室");
        payload.setNormalRoom(true);
        payload.setWiringRoom(true);

        controller.update(9L, payload);

        verify(roomMapper).updateById(org.mockito.ArgumentMatchers.<Room>argThat(room ->
            Long.valueOf(3L).equals(room.getFloorId())
                && "101".equals(room.getCode())
                && "弱电办公室".equals(room.getName())
                && Boolean.TRUE.equals(room.getNormalRoom())
                && Boolean.TRUE.equals(room.getWiringRoom())
                && "NORMAL,WIRING".equals(room.getRoomType())
        ));
    }

    @Test
    void deleteRoomCleansRoomResourcesBeforeDeletingRoom() {
        RoomMapper roomMapper = mock(RoomMapper.class);
        FloorMapper floorMapper = mock(FloorMapper.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        RoomController controller = new RoomController(roomMapper, floorMapper, jdbcTemplate);
        Room existing = new Room();
        existing.setId(9L);
        when(roomMapper.selectById(9L)).thenReturn(existing);
        when(roomMapper.deleteById(9L)).thenReturn(1);

        controller.delete(9L);

        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from links"), org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(9L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from ports"), org.mockito.ArgumentMatchers.eq(9L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from devices"), org.mockito.ArgumentMatchers.eq(9L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from racks"), org.mockito.ArgumentMatchers.eq(9L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from info_points"), org.mockito.ArgumentMatchers.eq(9L));
        verify(jdbcTemplate).update(org.mockito.ArgumentMatchers.contains("delete from floor_plan_markers"), org.mockito.ArgumentMatchers.eq(9L));
        verify(roomMapper).deleteById(9L);
    }
}
