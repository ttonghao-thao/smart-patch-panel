package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class MqttDiscoveryTrackerTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final MqttDiscoveryTracker tracker = new MqttDiscoveryTracker(jdbcTemplate);

    @Test
    void exposesTimedOutDiscoveryWithNoResponses() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("request_id", "BCAST-1");
        row.put("topic", "线架系统/broadcast/dtu/discover");
        row.put("customer_id", null);
        row.put("effective_status", "TIMED_OUT");
        row.put("response_count", 0);
        row.put("published_at", null);
        row.put("expires_at", null);
        row.put("last_response_at", null);
        row.put("error_message", null);
        when(jdbcTemplate.queryForMap(contains("from mqtt_discovery_requests"), eq("BCAST-1"))).thenReturn(row);
        when(jdbcTemplate.queryForList(contains("from mqtt_discovery_responses"), eq("BCAST-1"))).thenReturn(List.of());

        Map<String, Object> status = tracker.status("BCAST-1");

        assertThat(status.get("status")).isEqualTo("TIMED_OUT");
        assertThat(status.get("responseCount")).isEqualTo(0);
        assertThat(status.get("customerId")).isEqualTo("");
    }

    @Test
    void recordsUniqueRegisterResponseAndRefreshesCount() {
        when(jdbcTemplate.update(
            contains("insert into mqtt_discovery_responses"),
            eq("BCAST-1"), eq("CUST_001"), eq("DTU_001"), eq("REG-1"), eq("BCAST-1")
        )).thenReturn(1);

        tracker.recordResponse("BCAST-1", "CUST_001", "DTU_001", "REG-1");

        verify(jdbcTemplate).update(
            contains("update mqtt_discovery_requests"),
            eq("BCAST-1"),
            eq("BCAST-1")
        );
    }
}
