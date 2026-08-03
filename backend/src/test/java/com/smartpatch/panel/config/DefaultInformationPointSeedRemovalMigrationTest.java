package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DefaultInformationPointSeedRemovalMigrationTest {

    @Test
    void removesOnlyTheBuiltInInformationPointAndItsExampleLinks() throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/V41__remove_default_information_point_seed.sql"
        ));

        assertThat(migration).contains("code = 'IP-001'");
        assertThat(migration).contains("name = '信息点 001'");
        assertThat(migration).contains("update planned_port_links");
        assertThat(migration).contains("status = 'INACTIVE'");
        assertThat(migration).contains("cable_code = 'CABLE-001'");
        assertThat(migration).contains("link_code = 'SL-001'");
        assertThat(migration).contains("delete from info_points");
        assertThat(migration).doesNotContain("delete from info_points;");
    }
}
