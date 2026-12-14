package com.smartpatch.panel.service.vct;

import java.util.List;

public interface SwitchCliClient {

    String execute(Target target, List<VctVendorProfile.CliCommandStep> commands);

    String probeHostKey(String host, int port, int connectTimeoutSeconds);

    final class ExecutionFailure extends IllegalStateException {

        public ExecutionFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    record Target(
        String host,
        int port,
        String username,
        String password,
        String hostKeyFingerprint,
        int connectTimeoutSeconds,
        int commandTimeoutSeconds
    ) {
    }
}
