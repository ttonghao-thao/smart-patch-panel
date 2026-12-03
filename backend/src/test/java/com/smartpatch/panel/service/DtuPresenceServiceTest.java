package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class DtuPresenceServiceTest {

    @Test
    void marksOnlineDtusOfflineAfterOneHundredEightySeconds() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(contains("interval '180 seconds'"))).thenReturn(2);

        int updated = new DtuPresenceService(jdbcTemplate).markHeartbeatTimeouts();

        assertThat(updated).isEqualTo(2);
        verify(jdbcTemplate).update(contains("offline_reason = 'HEARTBEAT_TIMEOUT'"));
        verify(jdbcTemplate).update(contains("panel_offline = coalesce(panel_count,"));
    }
}
