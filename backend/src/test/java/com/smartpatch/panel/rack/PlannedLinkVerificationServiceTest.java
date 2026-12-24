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
    private final String uid = "65C3893F751F5301";

    @Test
    void platformMatchNeedsNeitherSwitchTelemetryNorDeviceDelivery() {
        var row = evidence();
        row.put("mapping_sync_status", "FAILED");
        assertDecision(row, "CORRECT", "PANEL_UID_MATCH");
        row.put("switch_admin_status", "DOWN");
        assertDecision(row, "CORRECT", "PANEL_UID_MATCH");
        row.put("expected_jumper_uid", "65C3893F751F5302");
        assertDecision(row, "ERROR", "PANEL_UID_MISMATCH");
        row.remove("expected_jumper_uid");
        assertDecision(row, "UNKNOWN", "PANEL_EXPECTED_UID_MISSING");
    }

    @Test
    void checksPortIdentityFreshnessAndPhysicalEvidenceBeforeComparingUid() {
        var row = evidence();
        row.put("panel_status", "DISCONNECTED");
        assertDecision(row, "ERROR", "PANEL_DISCONNECTED");
        row.put("panel_observed_at", Timestamp.from(Instant.now().minusSeconds(301)));
        assertDecision(row, "UNKNOWN", "PANEL_EVIDENCE_STALE");
        row.put("panel_online", false);
        assertDecision(row, "UNKNOWN", "PANEL_OFFLINE");
        row.remove("panel_binding_id");
        assertDecision(row, "UNKNOWN", "LINK_OR_ENDPOINT_MAPPING_INVALID");
    }

    @Test
    void malformedOrAbsentTagCannotMatchEvenIfSavedAsExpected() {
        var row = evidence();
        for (String invalid : new String[] {null, "", "UNKNOWN", "0000000000000000", "65c3893f751f5301"}) {
            row.put("panel_jumper_uid", invalid);
            row.put("expected_jumper_uid", invalid);
            assertDecision(row, "UNKNOWN", "PANEL_JUMPER_UID_MISSING");
        }
    }

    @Test
    void comparesUidsByHardwareCardNumber() {
        var row = evidence();
        row.put("expected_jumper_uid", "893F751F5301");
        assertDecision(row, "CORRECT", "PANEL_UID_MATCH");
        row.put("expected_jumper_uid", "FFFF893F751F5302");
        assertDecision(row, "ERROR", "PANEL_UID_MISMATCH");
        row.put("expected_jumper_uid", "000000000000");
        assertDecision(row, "UNKNOWN", "PANEL_EXPECTED_UID_MISSING");
    }

    private void assertDecision(Map<String, Object> row, String state, String reason) {
        var decision = service.decide(row);
        assertEquals(state, decision.state());
        assertEquals(reason, decision.reasonCode());
    }

    private Map<String, Object> evidence() {
        return new HashMap<>(Map.of("panel_status", "CONNECTED", "panel_binding_id", 1L,
            "panel_online", true, "panel_observed_at", Timestamp.from(Instant.now()),
            "panel_jumper_uid", uid, "expected_jumper_uid", uid));
    }
}
