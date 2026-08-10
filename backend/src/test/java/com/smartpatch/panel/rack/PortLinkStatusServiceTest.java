package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PortLinkStatusServiceTest {

    private final PortLinkStatusService service = new PortLinkStatusService(null);

    @Test
    void returnsUnknownWhenDiscoveryAdapterIsOffline() {
        PortStatusView status = service.calculate(10L, 20L, 20L, false);

        assertEquals(PortLinkState.UNKNOWN, status.state());
    }

    @Test
    void returnsIdleWhenThereIsNeitherPlanNorActualPeer() {
        PortStatusView status = service.calculate(10L, null, null, true);

        assertEquals(PortLinkState.IDLE, status.state());
    }

    @Test
    void returnsErrorWhenPlannedPeerIsNotPhysicallyConnected() {
        PortStatusView status = service.calculate(10L, 20L, null, true);

        assertEquals(PortLinkState.ERROR, status.state());
    }

    @Test
    void returnsCorrectWhenActualPeerMatchesPlan() {
        PortStatusView status = service.calculate(10L, 20L, 20L, true);

        assertEquals(PortLinkState.CORRECT, status.state());
    }

    @Test
    void returnsErrorWhenActualPeerDiffersFromPlan() {
        PortStatusView status = service.calculate(10L, 20L, 30L, true);

        assertEquals(PortLinkState.ERROR, status.state());
    }
}
