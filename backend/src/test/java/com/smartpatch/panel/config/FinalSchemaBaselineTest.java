package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class FinalSchemaBaselineTest {

    @Test
    void freshInstallUsesOneMergedFinalSchema() throws Exception {
        String sql = readResource("/db/final-schema/V1__final_schema.sql").toLowerCase();
        String application = readResource("/application.yml");

        assertThat(application).contains(
            "locations: classpath:db/final-schema",
            "baseline-on-migrate: false"
        );
        assertThat(sql).contains(
            "create table app_user",
            "create table mqtt_client_configs",
            "create table mqtt_inbound_inbox",
            "create table nms_port_relations",
            "create table nms_role_permissions",
            "create table nms_user_modes",
            "create or replace view nms_relation_status_view",
            "create trigger trg_validate_rack_wiring_room",
            "uk_mqtt_client_configs_client_id_broker",
            "uk_devices_mqtt_identity",
            "trg_planned_port_endpoint_unique"
        );
        assertThat(sql).doesNotContain("rack-001", "ip-001", "dtu-001", "cust_001");
        assertThat(sql).contains("insert into notification_configs", "insert into device_models");
        assertThat(sql).contains("default_panel_model_id", "references device_models");
        assertThat(sql).contains("create table command_status_expectations", "response_kind", "fulfilled_at");
        assertThat(sql).contains(
            "drop constraint if exists ck_planned_port_links_active_info_point",
            "source = 'manual'",
            "info_point_id is not null",
            "add column if not exists version bigint not null default 0"
        );
        assertThat(sql).contains(
            "create table planned_link_verifications",
            "add column device_id bigint references devices",
            "add column device_port_id bigint references ports",
            "dual_signal"
        );
        assertThat(sql).contains(
            "configuration_status",
            "check (configuration_status in ('draft', 'ready'))",
            "version integer not null default 0",
            "idx_device_models_configuration_status"
        );
        assertThat(sql).doesNotContain("delete from device_models");
        assertThat(sql).contains(
            "physical_payload_timestamp",
            "nms_mapping_sync_targets",
            "mapping_sync_status",
            "trg_sync_nms_relation_expected_mapping"
        );
        assertThat(sql).contains(
            "deadline_at",
            "mqtt_broadcast_operations",
            "mqtt_broadcast_responses"
        );
        assertThat(sql).contains(
            "nms_switch_cli_configs",
            "encrypted_password",
            "uk_nms_vct_jobs_active_switch"
        );
        assertThat(sql).contains(
            "uk_devices_device_id",
            "uk_dtu_panels_identity_key",
            "drop table if exists nms_port_relations",
            "drop table if exists actual_port_links",
            "create table cad_recognition_rules"
        );
        try (var migrations = Files.list(Path.of("src/main/resources/db/final-schema"))) {
            assertThat(migrations.filter(path -> path.getFileName().toString().endsWith(".sql")).toList())
                .extracting(path -> path.getFileName().toString())
                .containsExactlyInAnyOrder("V1__final_schema.sql", "V2__cad_recognition_engine.sql",
                    "V3__cad_recognition_review_protection.sql", "V4__panel_rfid_verification.sql",
                    "V5__device_model_rear_image.sql", "V6__basic_data.sql", "V7__system_config.sql", "V8__dtu_config_tasks.sql",
                    "V9__spp_network_operations.sql", "V10__spp_operations_account_roles.sql",
                    "V11__rename_default_device_panel_images.sql", "V12__panel_monitoring.sql",
                    "V13__switch_observation.sql", "V14__port_observation.sql", "V15__monitor_freshness.sql",
                    "V16__trap_packets.sql", "V17__panel_outage_timezone.sql",
                    "V18__asset_ownership_and_mac_context.sql", "V19__link_health.sql", "V20__switch_poll_diagnostic.sql",
                    "V21__direct_links_and_cli_transport.sql", "V22__switch_port_purpose_override.sql", "V23__access.sql",
                    "V24__type_icons_access.sql", "V25__retire_legacy_point_types.sql", "V26__dtu_monitor.sql",
                    "V27__register_gaps.sql", "V28__runtime_panel_offline.sql", "V29__dtu_last_online.sql",
                    "V30__sparse_panel_census.sql",
                    "V31__physical_panel_inventory.sql", "V32__rack_domains.sql", "V33__cross_rack.sql", "V34__mib_evidence.sql", "V35__rack_mapping_reviews.sql",
                    "V36__cad_floor_review.sql",
                    "V37__account_menus.sql", "V38__floor_drawing_scale.sql", "V39__campus.sql", "V40__cad_record_delete.sql", "V41__passive_patch_panel.sql", "V42__panel_medium.sql",
                    "V43__passive_link_endpoints.sql", "V44__direct_route_device.sql");
        }
    }

    private String readResource(String path) throws Exception {
        try (var input = getClass().getResourceAsStream(path)) {
            assertThat(input).as("resource %s", path).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
