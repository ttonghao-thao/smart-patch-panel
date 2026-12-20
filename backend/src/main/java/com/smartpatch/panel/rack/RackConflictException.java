package com.smartpatch.panel.rack;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Only use with a public, operator-facing explanation. */
public final class RackConflictException extends ResponseStatusException {
    public RackConflictException(String reason) {
        super(HttpStatus.CONFLICT, reason);
    }
}
