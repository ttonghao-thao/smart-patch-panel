package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PortLinkStatusServiceTest {

    private final PortLinkStatusService service = new PortLinkStatusService(null);

    @Test
    void returnsUnknownWhenEvidenceIsUnavailable() {
        PortStatusView status = service.calculate(10L, 1L, 20L, "UNKNOWN", "SNMP_UNAVAILABLE");

        assertEquals(PortLinkState.UNKNOWN, status.state());
    }

    @Test
    void returnsIdleWhenThereIsNoPlan() {
        PortStatusView status = service.calculate(10L, null, null, null, null);

        assertEquals(PortLinkState.IDLE, status.state());
    }

    @Test
    void returnsPendingBeforeEvidenceHasBeenEvaluated() {
        PortStatusView status = service.calculate(10L, 1L, 20L, null, "AWAITING_EVIDENCE");

        assertEquals(PortLinkState.PENDING, status.state());
    }

    @Test
    void returnsCorrectForDualSignalVerification() {
        PortStatusView status = service.calculate(10L, 1L, 20L, "CORRECT", "DUAL_SIGNAL_ACTIVE");

        assertEquals(PortLinkState.CORRECT, status.state());
    }

    @Test
    void returnsErrorForExplicitPanelMismatch() {
        PortStatusView status = service.calculate(10L, 1L, 20L, "ERROR", "PANEL_ILLEGAL");

        assertEquals(PortLinkState.ERROR, status.state());
    }
}
