package com.smartpatch.panel.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class MqttTopicRouterTest {

    private final MqttTopicRouter router = new MqttTopicRouter("线架系统");

    @Test
    void parsesDtuRegisterTopic() {
        MqttTopic topic = router.parse("线架系统/CUST_001/dtu/DTU_001/register");

        assertThat(topic.kind()).isEqualTo(MqttTopic.Kind.DTU_REGISTER);
        assertThat(topic.customerId()).isEqualTo("CUST_001");
        assertThat(topic.dtuId()).isEqualTo("DTU_001");
        assertThat(topic.panelId()).isNull();
    }

    @Test
    void parsesPatchPanelEventTopic() {
        MqttTopic topic = router.parse("线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/event");

        assertThat(topic.kind()).isEqualTo(MqttTopic.Kind.PATCH_PANEL_EVENT);
        assertThat(topic.customerId()).isEqualTo("CUST_001");
        assertThat(topic.dtuId()).isEqualTo("DTU_001");
        assertThat(topic.panelId()).isEqualTo("PANEL_001");
    }

    @Test
    void parsesJumperStatusAndSensorTopic() {
        assertThat(router.parse("线架系统/CUST_001/jumper/DTU_001/status").kind())
            .isEqualTo(MqttTopic.Kind.JUMPER_STATUS);
        assertThat(router.parse("线架系统/CUST_001/env/DTU_001/sensor").kind())
            .isEqualTo(MqttTopic.Kind.ENV_SENSOR);
    }

    @Test
    void parsesBroadcastTopics() {
        MqttTopic discover = router.parse("线架系统/broadcast/dtu/discover");
        MqttTopic config = router.parse("线架系统/broadcast/dtu/config");

        assertThat(discover.kind()).isEqualTo(MqttTopic.Kind.BROADCAST_DISCOVER);
        assertThat(config.kind()).isEqualTo(MqttTopic.Kind.BROADCAST_CONFIG);
        assertThat(discover.customerId()).isNull();
        assertThat(discover.dtuId()).isNull();
    }

    @Test
    void rejectsUnknownRootOrShape() {
        assertThatThrownBy(() -> router.parse("other/CUST_001/dtu/DTU_001/status"))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("root topic");
        assertThatThrownBy(() -> router.parse("线架系统/CUST_001/dtu/DTU_001/unknown"))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("Unsupported MQTT topic");
    }

    @Test
    void parsesEveryTopicShapeWithMultiLevelRoot() {
        MqttTopicRouter nested = new MqttTopicRouter("company/campus/线架系统/");

        assertThat(nested.parse("company/campus/线架系统/CUST_001/dtu/DTU_001/register").kind())
            .isEqualTo(MqttTopic.Kind.DTU_REGISTER);
        assertThat(nested.parse("company/campus/线架系统/CUST_001/patchpanel/DTU_001/PANEL_001/status").kind())
            .isEqualTo(MqttTopic.Kind.PATCH_PANEL_STATUS);
        assertThat(nested.parse("company/campus/线架系统/CUST_001/jumper/DTU_001/status").kind())
            .isEqualTo(MqttTopic.Kind.JUMPER_STATUS);
        assertThat(nested.parse("company/campus/线架系统/CUST_001/env/DTU_001/sensor").kind())
            .isEqualTo(MqttTopic.Kind.ENV_SENSOR);
        assertThat(nested.parse("company/campus/线架系统/broadcast/dtu/config").kind())
            .isEqualTo(MqttTopic.Kind.BROADCAST_CONFIG);
    }

    @Test
    void rejectsSimilarPrefixEmptySegmentsAndWildcards() {
        MqttTopicRouter nested = new MqttTopicRouter("company/campus/线架系统");

        assertThatThrownBy(() -> nested.parse("company/campus/线架系统2/CUST_001/dtu/DTU_001/status"))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("root topic");
        assertThatThrownBy(() -> nested.parse("company/campus/线架系统//CUST_001/dtu/DTU_001/status"))
            .isInstanceOf(MqttProtocolException.class);
        assertThatThrownBy(() -> new MqttTopicRouter("company/+/线架系统"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("通配符");
    }

    @Test
    void readsTheCurrentRootTopicForEveryMessage() {
        AtomicReference<String> root = new AtomicReference<>("site/one");
        MqttTopicRouter dynamic = new MqttTopicRouter(root::get);

        assertThat(dynamic.parse("site/one/C/dtu/D/status").kind()).isEqualTo(MqttTopic.Kind.DTU_STATUS);
        root.set("site/two/");
        assertThat(dynamic.parse("site/two/C/dtu/D/status").kind()).isEqualTo(MqttTopic.Kind.DTU_STATUS);
        assertThatThrownBy(() -> dynamic.parse("site/one/C/dtu/D/status"))
            .isInstanceOf(MqttProtocolException.class)
            .hasMessageContaining("root topic mismatch");
    }
}
