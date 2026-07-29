package com.smartpatch.panel.mqtt;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import org.springframework.util.StringUtils;

public final class MqttBrokerUri {

    private static final Set<String> SUPPORTED_SCHEMES = Set.of("tcp", "ssl", "ws", "wss");

    private MqttBrokerUri() {
    }

    public static String normalize(String value) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException("Broker URI 不能为空");
        }
        String normalized = value.trim();
        if (normalized.regionMatches(true, 0, "mqtt://", 0, "mqtt://".length())) {
            normalized = "tcp://" + normalized.substring("mqtt://".length());
        } else if (normalized.regionMatches(true, 0, "mqtts://", 0, "mqtts://".length())) {
            normalized = "ssl://" + normalized.substring("mqtts://".length());
        }
        try {
            URI uri = new URI(normalized);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!SUPPORTED_SCHEMES.contains(scheme) || !StringUtils.hasText(uri.getHost())) {
                throw new IllegalArgumentException("Broker URI 仅支持 mqtt/tcp、mqtts/ssl、ws 或 wss");
            }
            return normalized;
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Broker URI 格式不正确", ex);
        }
    }
}
