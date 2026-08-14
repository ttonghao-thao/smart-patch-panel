package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class VctCliSshMigrationTest {

    @Test
    void migrationAddsEncryptedCliConfigAndSerializedPerSwitchJobs() throws Exception {
        String sql;
        try (var input = getClass().getResourceAsStream("/db/final-schema/V10__vct_cli_ssh_execution.sql")) {
            assertThat(input).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
        }

        assertThat(sql).contains(
            "create table nms_switch_cli_configs",
            "encrypted_password text not null",
            "host_key_fingerprint varchar(255) not null",
            "execution_mode varchar(32) not null default 'ssh_cli'",
            "where status in ('pending', 'running')"
        );
        assertThat(sql).doesNotContain("ssh_password varchar", "\n    password text not null");
    }
}
