package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class ServiceCommandQueryServiceTest {

    @Test
    void distinguishesBroadcastResponseCoverageFromExecutionResults() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        ServiceCommandQueryService service = new ServiceCommandQueryService(jdbcTemplate);

        service.query(new ServiceCommandQueryService.QueryRequest(
            1, 20, null, null, null, null,
            null, null, null, null, "createdAt", null, null
        ));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), any(Object[].class));
        assertThat(sql.getValue())
            .contains("'RESPONSE_PROGRESS'")
            .contains("broadcast.expected_count::bigint")
            .contains("count(*) filter (where response.success = true)")
            .contains("count(*) filter (where response.success = false)")
            .contains("'已响应 ' || broadcast.response_count || ' / 目标 DTU '")
            .contains("log.message as result_message, 'EXECUTION_RESULT' as result_kind")
            .doesNotContain(" / 预期 ");
    }
}
