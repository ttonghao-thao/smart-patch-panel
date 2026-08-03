package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MqttManagedDeviceAssetsMigrationTest {

    @Test
    void migrationDefinesMqttAssetsAndArchivesLegacyCustomDtus() throws Exception {
        String sql;
        try (var input = getClass().getResourceAsStream("/db/migration/V42__mqtt_managed_device_assets.sql")) {
            assertThat(input).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(sql).contains("source_type", "PENDING_MODEL", "uk_devices_mqtt_identity");
        assertThat(sql).contains("record_source = 'ARCHIVED'", "last_presence_at", "last_status_timestamp");
        assertThat(sql).contains("alter column start_u drop not null", "alter column u_height drop not null");
        assertThat(sql).contains("已经通过 REGISTER 入库的设备", "update dtu_controllers dtu", "update nms_patch_panels nms");
    }
}
