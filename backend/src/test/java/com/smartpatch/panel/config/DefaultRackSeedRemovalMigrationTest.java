package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DefaultRackSeedRemovalMigrationTest {

    @Test
    void removesOnlyTheBuiltInRackAndItsDependentSeedResources() throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/V39__remove_default_rack_seed.sql"
        ));

        assertThat(migration).contains("code = 'RACK-001'");
        assertThat(migration).contains("name = '核心机柜'");
        assertThat(migration).contains("task_no = 'INS-001'");
        assertThat(migration).contains("delete from links");
        assertThat(migration).contains("delete from ports");
        assertThat(migration).contains("delete from devices where rack_id = default_rack_id");
        assertThat(migration).contains("delete from racks where id = default_rack_id");
        assertThat(migration).doesNotContain("delete from racks;");
    }
}
