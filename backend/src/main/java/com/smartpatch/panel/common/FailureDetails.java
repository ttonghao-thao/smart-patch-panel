package com.smartpatch.panel.common;

import java.sql.SQLException;
import java.util.StringJoiner;

/** Log exception locations without arbitrary driver messages, SQL parameters or device output. */
public final class FailureDetails {
    private FailureDetails() {}

    public static String describe(Throwable failure) {
        var chain = new StringJoiner(" <- ");
        for (int depth = 0; failure != null && depth < 8; depth++, failure = failure.getCause()) {
            var entry = new StringBuilder(failure.getClass().getSimpleName());
            if (failure instanceof SQLException sql) {
                entry.append(" sqlState=").append(sql.getSQLState()).append(" vendorCode=").append(sql.getErrorCode());
            }
            if (failure instanceof org.eclipse.paho.client.mqttv3.MqttException mqtt) {
                entry.append(" mqttReasonCode=").append(mqtt.getReasonCode());
            }
            if (failure instanceof org.springframework.validation.BindException binding) {
                entry.append(" fields=").append(binding.getFieldErrors().stream().limit(8)
                    .map(e -> field(e.getField()) + "=" + field(e.getCode())).toList());
            }
            var frames = failure.getStackTrace();
            if (frames.length > 0) entry.append(" at ").append(frames[0]);
            int included = 0;
            for (int i = 1; i < frames.length && included < 3; i++) {
                if (frames[i].getClassName().startsWith("com.smartpatch.panel.")) {
                    entry.append(" at ").append(frames[i]);
                    included++;
                }
            }
            chain.add(entry);
        }
        return chain.toString();
    }

    public static String field(Object value) {
        if (value == null) return "-";
        String text = value.toString();
        return text.substring(0, Math.min(text.length(), 256)).replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", " ");
    }
}
