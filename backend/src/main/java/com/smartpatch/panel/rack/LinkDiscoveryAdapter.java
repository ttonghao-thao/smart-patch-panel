package com.smartpatch.panel.rack;

import java.util.Map;

public interface LinkDiscoveryAdapter {

    String type();

    DiscoveryEvent normalize(Long rackId, Map<String, Object> payload);

    record DiscoveryEvent(
        Long rackId,
        String action,
        Long portAId,
        Long portBId,
        String detectedBy,
        double confidence,
        boolean adapterOnline,
        String metadata
    ) {
    }
}

