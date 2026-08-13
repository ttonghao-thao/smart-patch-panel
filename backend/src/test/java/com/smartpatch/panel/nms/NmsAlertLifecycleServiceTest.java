package com.smartpatch.panel.nms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.phase2.AlertWebSocketHandler;
import com.smartpatch.panel.phase2.NotificationService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class NmsAlertLifecycleServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final AlertWebSocketHandler webSocketHandler = org.mockito.Mockito.mock(AlertWebSocketHandler.class);
    private final NotificationService notificationService = org.mockito.Mockito.mock(NotificationService.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NmsAlertLifecycleService service = new NmsAlertLifecycleService(
        jdbcTemplate,
        webSocketHandler,
        notificationService,
        auditService,
        objectMapper
    );

    @Test
    void raiseMergesActiveAlertByMergeKey() {
        when(jdbcTemplate.queryForList(contains("where merge_key = ?"), eq("DTU_OFFLINE:DTU:7")))
            .thenReturn(List.of(Map.of("id", 9L)));
        when(jdbcTemplate.queryForMap(contains("update alerts"), any(Object[].class)))
            .thenReturn(Map.of("id", 9L, "alert_no", "AL-1", "lifecycle_status", "ACTIVE"));

        Map<String, Object> alert = service.raise("DTU_OFFLINE", "critical", "DTU", 7L, "DTU 离线", "DTU_001 离线", "DTU_OFFLINE:DTU:7", Map.of("dtu", "DTU_001"));

        assertThat(alert).containsEntry("id", 9L);
        verify(jdbcTemplate).queryForMap(contains("occurrence_count = occurrence_count + 1"), any(Object[].class));
        verify(webSocketHandler).broadcast(contains("DTU 离线"));
    }

    @Test
    void raiseCreatesNewAlertWhenNoActiveMergeExists() {
        when(jdbcTemplate.queryForList(contains("where merge_key = ?"), eq("MAC_CHANGED:PORT:3")))
            .thenReturn(List.of());
        when(jdbcTemplate.queryForMap(contains("insert into alerts"), any(Object[].class)))
            .thenReturn(Map.of("id", 12L, "alert_no", "AL-12", "lifecycle_status", "ACTIVE"));

        Map<String, Object> alert = service.raise("MAC_CHANGED", "warning", "PORT", 3L, "MAC 变化", "端口 MAC 与基线不一致", "MAC_CHANGED:PORT:3", Map.of("mac", "AA:BB"));

        assertThat(alert).containsEntry("id", 12L);
        verify(notificationService).notifyActiveUsers(eq("ALERT_CREATED"), eq("MAC 变化"), eq("端口 MAC 与基线不一致"));
    }

    @Test
    void transitionUpdatesLifecycleAndRecordsAction() {
        when(jdbcTemplate.queryForMap(contains("update alerts"), any(Object[].class)))
            .thenReturn(Map.of("id", 5L, "lifecycle_status", "ACKED"));

        Map<String, Object> alert = service.transition(5L, "ack", "operator", "已确认");

        assertThat(alert).containsEntry("lifecycle_status", "ACKED");
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(contains("insert into nms_alarm_actions"), args.capture());
        assertThat(args.getValue()).containsExactly(5L, "ACK", "operator", "已确认");
        verify(auditService).log(eq("operator"), eq("ALERT_ACK"), eq("ALERT"), eq(5L), any(), eq("SUCCESS"), eq("已确认"));
    }

    @Test
    void thirdContinuousWarningEscalatesOnceAndNotifies() {
        when(jdbcTemplate.queryForList(contains("where merge_key = ?"), eq("ILLEGAL_CONNECT:PATCH_PANEL_PORT:7")))
            .thenReturn(List.of(Map.of("id", 7L)));
        when(jdbcTemplate.queryForMap(contains("select severity, occurrence_count"), eq(7L)))
            .thenReturn(Map.of("severity", "warning", "occurrence_count", 2));
        when(jdbcTemplate.queryForMap(contains("update alerts"), any(Object[].class)))
            .thenReturn(Map.of("id", 7L, "severity", "critical", "lifecycle_status", "ACTIVE"));

        Map<String, Object> alert = service.raise(
            "ILLEGAL_CONNECT", "warning", "PATCH_PANEL_PORT", 7L, "端口异常", "连续异常",
            "ILLEGAL_CONNECT:PATCH_PANEL_PORT:7", Map.of("port", 7)
        );

        assertThat(alert).containsEntry("severity", "critical");
        verify(notificationService).notifyActiveUsers(eq("ALERT_ESCALATED"), eq("端口异常"), contains("CRITICAL"));
        verify(jdbcTemplate, times(2)).update(contains("'ESCALATE'"), eq(7L), eq("连续异常达到平台升级阈值，WARNING 已升级为 CRITICAL"));
    }
}
