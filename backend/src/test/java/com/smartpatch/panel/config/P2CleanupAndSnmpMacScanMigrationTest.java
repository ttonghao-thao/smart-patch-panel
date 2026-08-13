package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class P2CleanupAndSnmpMacScanMigrationTest {

    @Test
    void migrationAddsTraceableRealScanFieldsAndDropsRemovedModuleTables() throws IOException {
        String migration;
        try (var stream = getClass().getResourceAsStream("/db/final-schema/V8__p2_menu_cleanup_and_snmp_mac_scan.sql")) {
            assertThat(stream).isNotNull();
            migration = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(migration).contains("add column switch_id bigint references nms_switches");
        assertThat(migration).contains("add column scan_job_id bigint references scan_jobs");
        assertThat(migration).contains("uk_scan_results_job_mac_port");
        assertThat(migration).contains("drop table if exists links");
        assertThat(migration).contains("drop table if exists inspection_tasks");
        assertThat(migration).contains("drop table if exists gis_layers");
        assertThat(migration).contains("drop table if exists integration_configs");
        assertThat(migration).doesNotContain("drop table if exists static_links");
        assertThat(migration).doesNotContain("drop table if exists planned_port_links");
        assertThat(migration).doesNotContain("drop table if exists map_assets");
    }
}
