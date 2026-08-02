package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class PortTopologyServiceTest {

    private final PortTopologyService service = new PortTopologyService(null, null, null, null);

    @Test
    void acceptsTwoDifferentUnusedEndpoints() {
        assertDoesNotThrow(() -> service.validateEndpointPair(1L, 2L, Set.of()));
    }

    @Test
    void rejectsSelfLink() {
        assertThrows(ResponseStatusException.class, () ->
            service.validateEndpointPair(1L, 1L, Set.of())
        );
    }

    @Test
    void rejectsEndpointAlreadyUsedByAnotherPlannedLink() {
        assertThrows(ResponseStatusException.class, () ->
            service.validateEndpointPair(1L, 2L, Set.of(2L))
        );
    }

    @Test
    void rejectsDtuInPlannedLinks() {
        assertThrows(ResponseStatusException.class, () ->
            service.validateLinkTypePair("DTU_SWITCH", "DTU", "SWITCH")
        );
        assertThrows(ResponseStatusException.class, () ->
            service.validateLinkTypePair("DTU_SWITCH", "DTU", "ELECTRONIC_PATCH_PANEL")
        );
    }

    @Test
    void validatesSwitchPatchLinkType() {
        assertDoesNotThrow(() -> service.validateLinkTypePair("SWITCH_PATCH", "SWITCH", "ELECTRONIC_PATCH_PANEL"));
        assertThrows(ResponseStatusException.class, () ->
            service.validateLinkTypePair("SWITCH_PATCH", "DTU", "ELECTRONIC_PATCH_PANEL")
        );
    }
}
