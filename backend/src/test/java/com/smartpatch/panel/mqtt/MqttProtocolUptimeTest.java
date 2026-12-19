package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class MqttProtocolUptimeTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void rejectsUnixTimestampUsedAsRegisterUptime() throws Exception {
        var payload = objectMapper.readTree("""
            {"firmware_version":"v1","network_type":"ethernet","panel_count":0,
             "uptime":1785773574000,"panels":[]}
            """);

        assertThatThrownBy(() -> MqttProtocolValidator.validateRegisterPayload(payload, "DTU_001"))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("not a Unix timestamp");
    }
}
