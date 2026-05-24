package com.smartpatch.panel;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cache.annotation.EnableCaching;

@MapperScan("com.smartpatch.panel.mapper")
@EnableCaching
@ConfigurationPropertiesScan
@SpringBootApplication
public class SmartPatchPanelApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartPatchPanelApplication.class, args);
    }
}
