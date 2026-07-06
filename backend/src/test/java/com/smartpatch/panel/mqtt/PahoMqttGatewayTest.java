package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PahoMqttGatewayTest {

    @Test
    void subscriptionQosMatchesProtocolTable() {
        Map<String, Integer> qosByTopic = Arrays.stream(PahoMqttGateway.subscriptionSpecs("线架系统", 1))
            .collect(Collectors.toMap(PahoMqttGateway.SubscriptionSpec::topic, PahoMqttGateway.SubscriptionSpec::qos));

        assertThat(qosByTopic.get("线架系统/+/patchpanel/+/+/status")).isZero();
        assertThat(qosByTopic.get("线架系统/+/env/+/sensor")).isZero();
        assertThat(qosByTopic.get("线架系统/+/patchpanel/+/+/event")).isEqualTo(1);
        assertThat(qosByTopic.get("线架系统/+/patchpanel/+/+/alarm")).isEqualTo(1);
    }
}
