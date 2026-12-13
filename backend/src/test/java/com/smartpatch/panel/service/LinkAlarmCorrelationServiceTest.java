package com.smartpatch.panel.service;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class LinkAlarmCorrelationServiceTest {
    @Test
    void doesNotPromoteUnconfirmedOrAmbiguousMoves() {
        assertNull(LinkAlarmCorrelationService.primary("AMBIGUOUS"));
        assertNull(LinkAlarmCorrelationService.primary("UNCONFIRMED"));
        assertTrue(LinkAlarmCorrelationService.primary("SUSPECTED_SWITCH_PORT_MOVE").contains("现场确认"));
        assertTrue(LinkAlarmCorrelationService.primary("LINK_QUALITY").contains("VCT"));
    }
}
