package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DefaultDtuSeedRemovalMigrationTest {

    @Test
    void removesOnlyTheNeverRegisteredBuiltInDtu() throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/V43__remove_default_dtu_seed.sql"
        ));

        assertThat(migration).contains("code = 'DTU-001'");
        assertThat(migration).contains("name = '默认 DTU 控制器'");
        assertThat(migration).contains("serial_no = 'DTU-DEMO-001'");
        assertThat(migration).contains("last_register_at is null");
        assertThat(migration).contains("archived = true");
        assertThat(migration).contains("record_source = 'ARCHIVED'");
        assertThat(migration).doesNotContain("delete from dtu_controllers;");
    }
}
