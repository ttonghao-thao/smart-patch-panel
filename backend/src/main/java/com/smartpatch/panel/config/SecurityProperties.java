package com.smartpatch.panel.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties(prefix = "app.security")
public class SecurityProperties {

    private Cors cors = new Cors();

    public Cors getCors() {
        return cors;
    }

    public void setCors(Cors cors) {
        this.cors = cors;
    }

    public static class Cors {

        private List<String> allowedOrigins = new ArrayList<>(
            List.of("http://localhost", "http://localhost:5173", "http://127.0.0.1:5173")
        );

        public List<String> getAllowedOrigins() {
            return normalizeAllowedOrigins(allowedOrigins);
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = normalizeAllowedOrigins(allowedOrigins);
        }

        private List<String> normalizeAllowedOrigins(List<String> origins) {
            if (origins == null) {
                return List.of();
            }
            return origins.stream()
                .flatMap(origin -> Arrays.stream(String.valueOf(origin).split("[,;]")))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
        }
    }
}
