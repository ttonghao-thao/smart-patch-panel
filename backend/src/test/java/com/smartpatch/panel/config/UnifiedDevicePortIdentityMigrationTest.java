package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class UnifiedDevicePortIdentityMigrationTest {

    @Test
    void migratesInstancesPortsAndPlannedLinksToTheUnifiedBusinessIdentity() throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/V40__unified_device_port_and_planned_link_identity.sql"
        ));

        assertThat(migration).contains("rename column asset_no to device_id");
        assertThat(migration).contains("drop column if exists name");
        assertThat(migration).contains("rename column name to port_name");
        assertThat(migration).contains("add column if not exists port_id integer");
        assertThat(migration).contains("uk_ports_device_business_port");
        assertThat(migration).contains("info_point_id bigint references info_points(id)");
        assertThat(migration).contains("source in ('MANUAL', 'STATIC')");
        assertThat(migration).contains("status <> 'ACTIVE' or info_point_id is not null");
        assertThat(migration).contains("uk_planned_port_links_active_info_point");
    }
}
