package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

class LoggingConfigurationTest {

    @Test
    void projectPackageDefaultsToDebugWhileRootStaysInfo() throws IOException {
        var propertySources = new YamlPropertySourceLoader().load(
            "application",
            new ClassPathResource("application.yml")
        );

        assertThat(propertySources)
            .anySatisfy(source -> assertThat(source.getProperty("logging.level.com.smartpatch.panel"))
                .isEqualTo("${LOGGING_LEVEL_COM_SMARTPATCH_PANEL:DEBUG}"));
        assertThat(propertySources)
            .anySatisfy(source -> assertThat(source.getProperty("logging.level.root"))
                .isEqualTo("${LOGGING_LEVEL_ROOT:INFO}"));
    }
}
