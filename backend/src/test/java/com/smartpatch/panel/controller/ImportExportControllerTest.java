package com.smartpatch.panel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.NmsPortRelationImportService;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ImportExportControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final ImportExportController controller = new ImportExportController(
        jdbcTemplate,
        org.mockito.Mockito.mock(NmsPortRelationImportService.class)
    );

    @Test
    void importsInfoPointByChineseHeadersAndLocationPath() throws Exception {
        when(jdbcTemplate.queryForMap(any(String.class), eq("研发楼"), eq("1F"), eq("办公室"), eq("办公室")))
            .thenReturn(Map.of("floor_id", 2L, "room_id", 3L));
        when(jdbcTemplate.queryForMap(any(String.class), eq("IP-001"), eq("IP-001"), eq("研发楼｜1F｜办公室"), eq(2L), eq(3L), eq("IMPORTANT"), eq("DATA")))
            .thenReturn(Map.of("id", 9L));

        invokeInsert("info-points", Map.of(
            "编号", "IP-001",
            "位置", "研发楼｜1F｜办公室",
            "MAC地址", "AA:BB:CC:DD:EE:FF",
            "IP地址", "192.168.1.10",
            "归属部门", "研发部",
            "联系人", "小陈",
            "电话", "13800000000",
            "等级（重要/普通）", "重要",
            "类型（数据/语音）", "数据"
        ));

        verify(jdbcTemplate).update(
            any(String.class),
            eq(9L),
            eq("小陈"),
            eq("13800000000"),
            eq("研发部"),
            eq("192.168.1.10"),
            eq("AA:BB:CC:DD:EE:FF"),
            eq("IP-001 研发楼｜1F｜办公室 AA:BB:CC:DD:EE:FF 192.168.1.10 研发部 小陈 13800000000 IMPORTANT DATA")
        );
    }

    @Test
    void importsStaticLinkFromSampleColumns() throws Exception {
        when(jdbcTemplate.queryForMap(any(String.class), eq("研发楼"), eq("1F"), eq("办公室"), eq("办公室"), eq("IP-001")))
            .thenReturn(Map.of("info_point_id", 8L, "location", "研发楼｜1F｜办公室"));
        when(jdbcTemplate.queryForMap(any(String.class), any(), any(), any(), any(), any(), any()))
            .thenReturn(Map.of("id", 12L));
        when(jdbcTemplate.queryForObject(any(String.class), eq(Long.class), any(), any(), any(), any(), any()))
            .thenReturn(21L, 22L, 23L);

        invokeInsert("static-links", Map.of(
            "SwitchPortInfo", "研发楼｜1F｜弱电间｜核心机柜｜U18｜GE0/0/1",
            "PannelPortInfo", "研发楼｜1F｜弱电间｜配线机柜｜U10｜P01",
            "PointInfo", "研发楼｜1F｜办公室｜IP-001",
            "PointLevel", "普通"
        ));

        verify(jdbcTemplate).queryForMap(
            any(String.class),
            eq("SL-IP-001"),
            eq("IP-001 静态链路"),
            eq(8L),
            eq(null),
            eq("研发楼｜1F｜办公室｜IP-001"),
            eq("研发楼｜1F｜弱电间｜核心机柜｜U18｜GE0/0/1")
        );
    }

    private void invokeInsert(String module, Map<String, String> row) throws Exception {
        Method method = ImportExportController.class.getDeclaredMethod("insertImportedRow", String.class, Map.class);
        method.setAccessible(true);
        method.invoke(controller, module, row);
    }
}
