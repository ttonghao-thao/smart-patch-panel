package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MqttBrokerUriTest {

    @Test
    void normalizesCommonMqttSchemesForPaho() {
        assertThat(MqttBrokerUri.normalize("mqtt://broker.example:8581"))
            .isEqualTo("tcp://broker.example:8581");
        assertThat(MqttBrokerUri.normalize("mqtts://broker.example:8883"))
            .isEqualTo("ssl://broker.example:8883");
        assertThat(MqttBrokerUri.normalize("tcp://mosquitto:1883"))
            .isEqualTo("tcp://mosquitto:1883");
    }

    @Test
    void rejectsUnsupportedOrHostlessUris() {
        assertThrows(IllegalArgumentException.class, () -> MqttBrokerUri.normalize("http://broker.example:1883"));
        assertThrows(IllegalArgumentException.class, () -> MqttBrokerUri.normalize("tcp:///1883"));
    }
}
