package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class SwitchLogicalObservedPortMigrationTest {

    @Test
    void separatesStableDevicePortsFromObservedSnmpInterfaces() throws Exception {
        try (var input = getClass().getResourceAsStream(
            "/db/final-schema/V13__switch_logical_and_observed_port_boundary.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
            assertThat(sql).contains(
                "add column if_type integer",
                "physical_interface boolean",
                "medium_type varchar",
                "where binding_method = 'if_index_exact'",
                "add column device_port_id bigint references ports",
                "references nms_switch_ports(id) on delete set null",
                "status = 'inactive'",
                "历史 ifindex 端口关系不可靠",
                "idx_nms_mac_policies_device_port"
            );
            assertThat(sql).contains("observed.binding_method is distinct from 'if_index_exact'");
            assertThat(sql).doesNotContain("set switch_port_id = null\nfrom nms_switch_ports observed");
        }
    }
}
