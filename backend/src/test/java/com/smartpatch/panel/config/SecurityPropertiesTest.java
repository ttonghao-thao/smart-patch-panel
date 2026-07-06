package com.smartpatch.panel.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class SecurityPropertiesTest {

    @Test
    void corsOriginsAreTrimmedAndCanUseCommaOrSemicolonSeparators() {
        SecurityProperties.Cors cors = new SecurityProperties.Cors();
        cors.setAllowedOrigins(List.of(
            " http://localhost:8088, http://localhost:5173 ",
            "http://gx.ppy123.xyz:8088; "
        ));

        assertEquals(
            List.of("http://localhost:8088", "http://localhost:5173", "http://gx.ppy123.xyz:8088"),
            cors.getAllowedOrigins()
        );
    }
}
