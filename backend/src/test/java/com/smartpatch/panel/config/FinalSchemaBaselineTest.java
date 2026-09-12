package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FinalSchemaBaselineTest {

    @Test
    void freshInstallUsesOneFinalSchemaWithoutBusinessSeedData() throws Exception {
        String sql = readResource("/db/final-schema/V1__final_schema.sql").toLowerCase();
        String policy = readResource("/db/final-schema/V2__dtu_panel_model_policy.sql").toLowerCase();
        String commandTracking = readResource("/db/final-schema/V3__mqtt_status_command_tracking.sql").toLowerCase();
        String manualPlanning = readResource("/db/final-schema/V4__manual_planned_link_optional_info_point.sql").toLowerCase();
        String combinedVerification = readResource("/db/final-schema/V5__planned_link_combined_verification.sql").toLowerCase();
        String modelLifecycle = readResource("/db/final-schema/V6__device_model_configuration_lifecycle.sql").toLowerCase();
        String mqttPortStateAndMappingDelivery = readResource("/db/final-schema/V7__mqtt_port_state_and_mapping_delivery.sql").toLowerCase();
        String mqttCommandAndBroadcastLifecycle = readResource("/db/final-schema/V9__mqtt_command_and_broadcast_lifecycle.sql").toLowerCase();
        String vctCliSshExecution = readResource("/db/final-schema/V10__vct_cli_ssh_execution.sql").toLowerCase();
        String confirmedDecisions = readResource("/db/final-schema/V17__confirmed_identity_legacy_cleanup_and_cad_rules.sql").toLowerCase();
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
        assertThat(sql).doesNotContain(
            "alter table",
            "drop table",
            "rack-001",
            "ip-001",
            "dtu-001",
            "cust_001"
        );
        assertThat(sql.lines())
            .noneMatch(line -> line.trim().startsWith("update "))
            .noneMatch(line -> line.trim().startsWith("delete "));
        assertThat(sql).contains("insert into notification_configs", "insert into device_models");
        assertThat(policy).contains("default_panel_model_id", "references device_models");
        assertThat(policy.lines())
            .noneMatch(line -> line.trim().startsWith("insert into")
                || line.trim().startsWith("update ")
                || line.trim().startsWith("delete "));
        assertThat(commandTracking).contains("create table command_status_expectations", "response_kind", "fulfilled_at");
        assertThat(manualPlanning).contains(
            "drop constraint if exists ck_planned_port_links_active_info_point",
            "source = 'manual'",
            "info_point_id is not null",
            "add column if not exists version bigint not null default 0"
        );
        assertThat(combinedVerification).contains(
            "create table planned_link_verifications",
            "add column device_id bigint references devices",
            "add column device_port_id bigint references ports",
            "dual_signal"
        );
        assertThat(combinedVerification.lines())
            .noneMatch(line -> line.trim().startsWith("insert into")
                || line.trim().startsWith("update ")
                || line.trim().startsWith("delete "));
        assertThat(modelLifecycle).contains(
            "configuration_status",
            "check (configuration_status in ('draft', 'ready'))",
            "version integer not null default 0",
            "idx_device_models_configuration_status"
        );
        assertThat(modelLifecycle).doesNotContain("delete from device_models");
        assertThat(mqttPortStateAndMappingDelivery).contains(
            "physical_payload_timestamp",
            "nms_mapping_sync_targets",
            "mapping_sync_status",
            "trg_sync_nms_relation_expected_mapping"
        );
        assertThat(mqttCommandAndBroadcastLifecycle).contains(
            "deadline_at",
            "mqtt_broadcast_operations",
            "mqtt_broadcast_responses"
        );
        assertThat(vctCliSshExecution).contains(
            "nms_switch_cli_configs",
            "encrypted_password",
            "uk_nms_vct_jobs_active_switch"
        );
        assertThat(confirmedDecisions).contains(
            "uk_devices_device_id",
            "uk_dtu_panels_identity_key",
            "drop table if exists nms_port_relations",
            "drop table if exists actual_port_links",
            "create table cad_recognition_rules"
        );
    }

    private String readResource(String path) throws Exception {
        try (var input = getClass().getResourceAsStream(path)) {
            assertThat(input).as("resource %s", path).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
