package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class DevicePanelSampleMigrationTest {

    @Test
    void addsTwoUnitSwitchAndReplacesLegacyPanelImages() throws Exception {
        try (var input = getClass().getResourceAsStream(
            "/db/final-schema/V12__device_panel_samples_and_2u_switch.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(sql)
                .contains("'SW-2U'")
                .contains("'/device-panels/SWITCH-2U-48.png'")
                .contains("48, 2, true, 1000, 240")
                .contains("generate_series(1, 48)")
                .contains("'/device-panels/DTU-1U.png'")
                .contains("'/device-panels/PANEL-1U-24.png'")
                .contains("'/device-panels/SWITCH-1U-24.png'");
        }
    }
}
