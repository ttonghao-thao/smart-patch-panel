package com.smartpatch.panel.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestOperations;
import org.springframework.web.client.RestTemplate;

@Configuration
public class CadConverterConfig {

    @Bean
    public RestOperations cadConverterRestOperations() {
        return new RestTemplate();
    }
}
