package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class WorkOrderActionServiceTest {

    @Test
    void fromAlertLocksAlertBeforeCheckingExistingWorkOrder() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        WorkOrderActionService service = new WorkOrderActionService(jdbcTemplate);
        Map<String, Object> alert = Map.of("id", 12L, "title", "端口告警", "severity", "major");
        Map<String, Object> existing = Map.of("id", 31L, "alert_id", 12L);
        when(jdbcTemplate.queryForMap("select * from alerts where id = ? for update", 12L)).thenReturn(alert);
        when(jdbcTemplate.queryForList("select * from work_orders where alert_id = ? order by id desc limit 1", 12L))
            .thenReturn(List.of(existing));

        assertEquals(existing, service.fromAlert(12L, "operator-one"));

        InOrder order = inOrder(jdbcTemplate);
        order.verify(jdbcTemplate).queryForMap("select * from alerts where id = ? for update", 12L);
        order.verify(jdbcTemplate).queryForList("select * from work_orders where alert_id = ? order by id desc limit 1", 12L);
    }

    @Test
    void fromAlertReturnsNotFoundWhenAlertDoesNotExist() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        WorkOrderActionService service = new WorkOrderActionService(jdbcTemplate);
        when(jdbcTemplate.queryForMap("select * from alerts where id = ? for update", 99L))
            .thenThrow(new EmptyResultDataAccessException(1));

        ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> service.fromAlert(99L, "operator-one")
        );

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }
}
