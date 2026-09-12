package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class RetiredCompatibilityActionTest {

    @Test
    void genericCommandRunAndCancelAreGone() {
        CommandActionController controller = new CommandActionController();

        assertGone(() -> controller.run(1L));
        assertGone(() -> controller.cancel(1L));
    }

    @Test
    void httpHeartbeatFactWriterIsGone() {
        DtuActionController controller = new DtuActionController();

        assertGone(() -> controller.heartbeat(1L, "ONLINE", "fake"));
    }

    private void assertGone(Runnable action) {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(HttpStatus.GONE, exception.getStatusCode());
    }
}
