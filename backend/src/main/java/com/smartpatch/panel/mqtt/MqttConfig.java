package com.smartpatch.panel.mqtt;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MqttConfig {

    @Bean
    public MqttTopicRouter mqttTopicRouter(MqttProperties properties) {
        return new MqttTopicRouter(properties.getRootTopic());
    }
}
