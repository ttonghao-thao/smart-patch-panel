package com.smartpatch.panel.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CadBuildingImportMigrationTest {

    @Test
    void migrationRestoresOnlyReviewFirstBuildingCadTablesAndVersionsMapAssets() throws Exception {
        String migration;
        try (var input = getClass().getResourceAsStream("/db/final-schema/V14__building_cad_import.sql")) {
            assertThat(input).isNotNull();
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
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
        try (var input = getClass().getResourceAsStream("/db/final-schema/V16__cad_review_evidence.sql")) {
            assertThat(input).isNotNull();
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8).toLowerCase();
        }
        assertThat(migration).contains("parse_token", "review_version", "source_sheet_id", "source_x", "source_y");
        assertThat(migration).contains("coordinate_sheet_id", "confirmed", "merged_into_id", "manual_regions");
        assertThat(migration).contains("where status = 'ready_to_publish'");
        assertThat(migration).doesNotContain("drop table", "truncate table");
    }
}
