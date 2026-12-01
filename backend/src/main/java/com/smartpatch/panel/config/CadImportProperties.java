package com.smartpatch.panel.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.cad-import")
public class CadImportProperties {
    private String converterUrl = "http://127.0.0.1:8090";
    private long maxFileSizeBytes = 256L * 1024L * 1024L;
    private int queueCapacity = 20;
}
