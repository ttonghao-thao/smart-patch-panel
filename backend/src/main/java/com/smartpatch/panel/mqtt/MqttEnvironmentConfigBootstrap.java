package com.smartpatch.panel.mqtt;

import lombok.RequiredArgsConstructor;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MqttEnvironmentConfigBootstrap implements SmartLifecycle {

    private final MqttClientConfigService configService;
    private volatile boolean running;

    @Override
    public void start() {
        configService.synchronizeEnvironmentConfig();
        running = true;
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MIN_VALUE;
    }
}
