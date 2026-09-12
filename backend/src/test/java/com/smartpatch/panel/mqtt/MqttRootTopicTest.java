package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MqttRootTopicTest {

    @Test
    void keepsMultiLevelRootAndRemovesTrailingSeparator() {
        assertThat(MqttRootTopic.normalize(" company/campus/线架系统/ "))
            .isEqualTo("company/campus/线架系统");
    }

    @Test
    void rejectsAmbiguousOrSubscriptionRoots() {
        assertThatThrownBy(() -> MqttRootTopic.normalize("/company/system"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MqttRootTopic.normalize("company//system"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MqttRootTopic.normalize("company/#"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
