package com.smartpatch.panel.rack;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class MockLinkDiscoveryAdapter implements LinkDiscoveryAdapter {

    @Override
    public String type() {
        return "MOCK";
    }

    @Override
    public DiscoveryEvent normalize(Long rackId, Map<String, Object> payload) {
        Long portAId = number(payload, "portAId", "port_a_id");
        Long portBId = number(payload, "portBId", "port_b_id");
        if (portAId == null || portBId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择两个端口");
        }
        String action = text(payload, "action", "CONNECT").toUpperCase();
        if (!"CONNECT".equals(action) && !"DISCONNECT".equals(action)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action 仅支持 CONNECT 或 DISCONNECT");
        }
        return new DiscoveryEvent(
            rackId,
            action,
            portAId,
            portBId,
            text(payload, "detectedBy", text(payload, "detected_by", "MOCK")).toUpperCase(),
            decimal(payload.getOrDefault("confidence", 1)),
            !Boolean.FALSE.equals(payload.getOrDefault("adapterOnline", payload.getOrDefault("adapter_online", true))),
            String.valueOf(payload.getOrDefault("metadata", "{}"))
        );
    }

    private Long number(Map<String, Object> payload, String camel, String snake) {
        Object value = payload.containsKey(camel) ? payload.get(camel) : payload.get(snake);
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private double decimal(Object value) {
        return value instanceof Number number ? number.doubleValue() : Double.parseDouble(String.valueOf(value));
    }

    private String text(Map<String, Object> payload, String key, String fallback) {
        Object value = payload.get(key);
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
    }
}

