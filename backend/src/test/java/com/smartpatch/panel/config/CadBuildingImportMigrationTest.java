package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CadBuildingImportMigrationTest {

    @Test
    void migrationRestoresOnlyReviewFirstBuildingCadTablesAndVersionsMapAssets() throws Exception {
        String migration;
        try (var input = getClass().getResourceAsStream("/db/final-schema/V1__final_schema.sql")) {
            assertThat(input).isNotNull();
            migration = section(
                new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(),
                "-- folded from v14__building_cad_import.sql",
                "-- folded from v15__cable_manager_device_type.sql"
            );
        }

        assertThat(migration).contains("create table cad_import_jobs");
        assertThat(migration).contains("create table cad_floor_candidates");
        assertThat(migration).contains("create table cad_room_candidates");
        assertThat(migration).contains("create table cad_info_point_candidates");
        assertThat(migration).contains("create table cad_publish_batches");
        assertThat(migration).contains("source_type varchar(32) not null default 'manual_upload'");
        assertThat(migration).contains("constraint ck_cad_import_jobs_status");
        assertThat(migration).doesNotContain("create table gis_layers");
        assertThat(migration).doesNotContain("create table optical_cables");
    }

    @Test
    void reviewEvidenceMigrationIsAdditiveAndForcesUnsafeDraftsBackToReview() throws Exception {
        String migration;
        try (var input = getClass().getResourceAsStream("/db/final-schema/V1__final_schema.sql")) {
            assertThat(input).isNotNull();
            migration = section(
                new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase(),
                "-- folded from v16__cad_review_evidence.sql",
                "-- folded from v17__confirmed_identity_legacy_cleanup_and_cad_rules.sql"
            );
        }
        assertThat(migration).contains("parse_token", "review_version", "source_sheet_id", "source_x", "source_y");
        assertThat(migration).contains("coordinate_sheet_id", "confirmed", "merged_into_id", "manual_regions");
        assertThat(migration).contains("where status = 'ready_to_publish'");
        assertThat(migration).doesNotContain("drop table", "truncate table");
    }

    private String section(String sql, String start, String end) {
        int startIndex = sql.indexOf(start);
        int endIndex = sql.indexOf(end, startIndex + start.length());
        assertThat(startIndex).isGreaterThanOrEqualTo(0);
        assertThat(endIndex).isGreaterThan(startIndex);
        return sql.substring(startIndex, endIndex);
    }
}
