package com.smartpatch.panel.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.phase2.AlertService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DynamicLinkControllerTest {

    @Test
    void repeatedEndpointEventUpdatesExistingCurrentState() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        AlertService alertService = mock(AlertService.class);
        DynamicLinkController controller = new DynamicLinkController(jdbcTemplate, alertService);

        Map<String, Object> event = Map.of("id", 11L);
        Map<String, Object> existing = Map.of("id", 7L);
        Map<String, Object> dynamicLink = Map.of(
            "id", 7L,
            "source_id", 1L,
            "target_id", 2L,
            "target_label", "PORT:2"
        );
        Map<String, Object> comparison = Map.of("id", 3L, "result_type", "MATCHED");

        when(jdbcTemplate.queryForMap(contains("insert into dynamic_link_events"), any(Object[].class))).thenReturn(event);
        when(jdbcTemplate.queryForList(contains("from dynamic_links"), any(Object[].class))).thenReturn(List.of(existing));
        when(jdbcTemplate.queryForMap(contains("update dynamic_links"), any(Object[].class))).thenReturn(dynamicLink);
        when(jdbcTemplate.queryForList(eq("select id from static_links where info_point_id = ? order by id desc"), any(Object[].class)))
            .thenReturn(List.of(Map.of("id", 5L)));
        when(jdbcTemplate.queryForList(contains("from static_links sl"), any(Object[].class))).thenReturn(List.of(Map.of("id", 5L)));
        when(jdbcTemplate.queryForMap(contains("insert into link_comparisons"), any(Object[].class))).thenReturn(comparison);

        controller.mockEvent(Map.of(
            "event_type", "CONNECT",
            "source_type", "INFO_POINT",
            "source_id", 1,
            "target_type", "PORT",
            "target_id", 2
        ));

        verify(jdbcTemplate).queryForMap(contains("update dynamic_links"), any(Object[].class));
    }
}
