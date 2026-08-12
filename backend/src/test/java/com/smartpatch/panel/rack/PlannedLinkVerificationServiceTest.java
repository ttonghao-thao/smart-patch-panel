package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

class PlannedLinkVerificationServiceTest {

    private final PlannedLinkVerificationService service = new PlannedLinkVerificationService(
        mock(JdbcTemplate.class), mock(RackEventPublisher.class), mock(ApplicationEventPublisher.class)
    );

    @Test
    void acceptsOnlyFreshPanelRfidAndFreshSwitchOperUp() {
        PlannedLinkVerificationService.Decision decision = service.decide(evidence("CONNECTED", "UID-1", "UP", "UP"));

        assertEquals("CORRECT", decision.state());
        assertEquals("DUAL_SIGNAL_ACTIVE", decision.reasonCode());
        assertEquals("DUAL_SIGNAL", decision.level());
    }

    @Test
    void treatsSwitchOperDownAsUnknownBecauseEndpointMayBePoweredOff() {
        PlannedLinkVerificationService.Decision decision = service.decide(evidence("CONNECTED", "UID-1", "UP", "DOWN"));

        assertEquals("UNKNOWN", decision.state());
        assertEquals("SWITCH_LINK_DOWN_UNCONFIRMED", decision.reasonCode());
    }

    @Test
    void treatsExplicitPanelDisconnectAsErrorEvenWhenSwitchEvidenceIsUnavailable() {
        Map<String, Object> evidence = evidence("DISCONNECTED", null, null, null);
        evidence.put("switch_online_status", "OFFLINE");

        PlannedLinkVerificationService.Decision decision = service.decide(evidence);

        assertEquals("ERROR", decision.state());
        assertEquals("PANEL_DISCONNECTED", decision.reasonCode());
    }

    @Test
    void neverPassesAnUnboundSwitchPort() {
        Map<String, Object> evidence = evidence("CONNECTED", "UID-1", "UP", "UP");
        evidence.put("bound_switch_port_id", null);

        PlannedLinkVerificationService.Decision decision = service.decide(evidence);

        assertEquals("UNKNOWN", decision.state());
        assertEquals("SWITCH_PORT_UNBOUND", decision.reasonCode());
    }

    private Map<String, Object> evidence(String panelStatus, String uid, String admin, String oper) {
        Timestamp now = Timestamp.from(Instant.now());
        Map<String, Object> row = new HashMap<>();
        row.put("panel_status", panelStatus);
        row.put("panel_jumper_uid", uid);
        row.put("panel_online", true);
        row.put("panel_observed_at", now);
        row.put("switch_online_status", "ONLINE");
        row.put("switch_admin_status", admin);
        row.put("switch_oper_status", oper);
        row.put("switch_observed_at", now);
        row.put("bound_switch_port_id", 11L);
        return row;
    }
}
