# GIS + CAD/DXF Enhancement Design

## Goal

Upgrade the existing GIS capability from a lightweight Leaflet view into an OpenLayers-based operational map, and add a CAD/DXF import pipeline that converts floor drawings and campus drawings into reusable map layers. The enhancement must reuse the current Phase 3 GIS schema where possible, avoid breaking existing floor map and asset workflows, and keep CAD conversion isolated from the Spring Boot business service.

## Current State

The project already has a GIS baseline:

- Frontend: `frontend/src/pages/GisCampusPage.vue` renders campus data with Leaflet.
- Backend: `GET /api/gis/overview` returns campus, building markers, ducts, cable paths, and optical cables.
- Schema: `campuses`, `building_geo`, `ducts`, `cable_paths`, `optical_cables`, `fiber_cores`, and related Phase 3 tables already exist in `V4__phase3_schema.sql`.
- Floor map: `MapEditorPage.vue` supports uploaded floor base maps and information point percentage coordinates.

The main gaps are:

- GIS is display-only and uses latitude/longitude fields plus JSON strings instead of a unified feature model.
- No layer manager, editing tools, snapping, measurement, or feature metadata workflow.
- No CAD/DXF upload, parsing, layer selection, coordinate calibration, or conversion result tracking.
- No dedicated conversion runtime in Docker.

## Technology Decision

Use OpenLayers as the primary GIS frontend library.

Reasons:

- OpenLayers supports raster tile layers, static image layers, GeoJSON/vector layers, vector styling, feature selection, drawing, modifying, snapping, overlays, and projection handling in one mature library.
- It fits both campus GIS and indoor/floor map use cases.
- It can display DXF-converted GeoJSON without a MapLibre vector tile pipeline.
- It is more suitable than Leaflet for editing-heavy workflows and coordinate calibration.

Keep MapLibre GL as a future option only if the project later needs large vector-tile maps or city-scale rendering.

Use GeoJSON as the primary exchange format between backend and frontend.

Recommended CAD/DXF conversion stack:

- DXF: GDAL/OGR as the first-choice conversion engine, producing GeoJSON.
- DXF metadata/preview: optional `ezdxf` sidecar support for layer audit and preview.
- DWG: do not promise native first-class support in this iteration. Either require users to convert DWG to DXF, or later add a dedicated converter image using LibreDWG or a licensed conversion tool.

## Architecture

```text
Browser
  -> OpenLayers GIS page
  -> Spring Boot REST API
  -> PostgreSQL metadata + GeoJSON payloads
  -> MinIO/local storage for original CAD/DXF and generated artifacts
  -> cad-converter service for DXF -> GeoJSON/SVG/PNG conversion
```

Spring Boot remains the owner of authentication, file metadata, import records, and business entities. The converter is stateless from the business perspective: it receives a file path or object key, converts it, and returns normalized artifacts.

## Data Model

Do not modify existing migrations. Add a new Flyway migration such as:

`backend/src/main/resources/db/migration/V6__gis_cad_dxf_enhancement.sql`

### New Tables

`gis_layers`

- `id`
- `campus_id` nullable, references `campuses`
- `floor_id` nullable, references `floors`
- `layer_code`
- `layer_name`
- `layer_type`: `BASE_MAP`, `CAD_VECTOR`, `BUILDING`, `DUCT`, `CABLE_PATH`, `INFO_POINT`, `CUSTOM`
- `geometry_type`: `POINT`, `LINESTRING`, `POLYGON`, `MIXED`, `RASTER`
- `source_type`: `MANUAL`, `DXF`, `CAD`, `GEOJSON`, `SYSTEM`
- `visible`
- `editable`
- `z_index`
- `style_json`
- `created_at`, `updated_at`

Purpose: one layer registry shared by campus GIS and floor maps.

`gis_features`

- `id`
- `layer_id`, references `gis_layers`
- `feature_code`
- `feature_name`
- `feature_type`
- `geometry_json`: GeoJSON geometry
- `properties_json`: metadata, including original CAD entity data
- `source_entity_id`
- `source_entity_type`
- `created_at`, `updated_at`

Purpose: normalized GeoJSON feature storage. Existing `building_geo`, `ducts`, and `cable_paths` can be mirrored into this table over time while keeping current APIs compatible.

`cad_import_jobs`

- `id`
- `job_no`
- `file_name`
- `file_type`: `DXF`, `DWG`, `CAD`
- `storage_url`
- `status`: `UPLOADED`, `PARSING`, `READY_FOR_MAPPING`, `CONVERTING`, `SUCCESS`, `FAILED`
- `target_type`: `CAMPUS`, `FLOOR`
- `target_id`
- `selected_layers_json`
- `calibration_json`
- `result_summary_json`
- `error_message`
- `operator_name`
- `created_at`, `updated_at`

Purpose: conversion lifecycle and user-facing progress.

`cad_import_layers`

- `id`
- `job_id`, references `cad_import_jobs`
- `cad_layer_name`
- `entity_count`
- `entity_types_json`
- `bounds_json`
- `selected`
- `target_gis_layer_id`
- `created_at`, `updated_at`

Purpose: expose CAD layer selection before importing.

`cad_import_failures`

- `id`
- `job_id`, references `cad_import_jobs`
- `cad_layer_name`
- `entity_handle`
- `entity_type`
- `error_message`
- `raw_payload`
- `created_at`

Purpose: failure details for unsupported entities, invalid geometries, and conversion errors.

### Optional Later Extension

If spatial querying becomes important, add PostGIS and replace or supplement `geometry_json` with real `geometry` columns. Do not require PostGIS for the first implementation because the project currently uses plain PostgreSQL and JSON text fields.

## REST API

### GIS Aggregation

`GET /api/gis/overview?campusId=1`

Keep the existing response, but add:

- `layers`: registered GIS layers.
- `features`: GeoJSON feature collections grouped by layer.
- `layerStyles`: style configuration.

`GET /api/gis/layers?campusId=1&floorId=2`

Returns layer registry for a campus or floor.

`POST /api/gis/layers`

Creates a manual/custom layer.

`PUT /api/gis/layers/{id}`

Updates visibility, editability, style, z-index, and name.

`DELETE /api/gis/layers/{id}`

Deletes a layer and its imported features after confirmation.

### Feature Editing

`GET /api/gis/layers/{id}/features`

Returns a GeoJSON feature collection.

`POST /api/gis/layers/{id}/features`

Creates a point, line, or polygon feature from OpenLayers draw tools.

`PUT /api/gis/features/{id}`

Updates geometry or properties.

`DELETE /api/gis/features/{id}`

Deletes a feature.

### CAD/DXF Import

`POST /api/cad/imports`

Uploads DXF/CAD file and creates `cad_import_jobs`.

`GET /api/cad/imports`

Lists import jobs.

`GET /api/cad/imports/{id}`

Returns job metadata, detected layers, bounds, selected mappings, and conversion status.

`POST /api/cad/imports/{id}/parse`

Starts metadata parsing and layer discovery.

`PUT /api/cad/imports/{id}/layers`

Saves selected CAD layers and target GIS layer mappings.

`PUT /api/cad/imports/{id}/calibration`

Saves transformation settings:

- scale
- rotation
- x/y translation
- optional two-point calibration
- source coordinate system label

`POST /api/cad/imports/{id}/convert`

Runs conversion and writes `gis_layers` / `gis_features`.

`GET /api/cad/imports/{id}/failures`

Returns conversion failure details.

`GET /api/cad/imports/{id}/artifacts/{type}`

Downloads original file, generated GeoJSON, SVG, or PNG preview when available.

## Frontend Pages

### GIS Campus Page

Replace Leaflet with OpenLayers while preserving the route:

`/phase3/gis`

Expected UI:

- full map canvas
- layer switcher
- campus selector
- drawing tools: point, line, polygon
- modify and snap tools
- measurement tool
- feature detail drawer
- building click -> floor map
- cable path click -> optical cable/fiber details
- alert/abnormal feature highlight

Existing CRUD panels can remain below or move into side tabs once OpenLayers map is stable.

### Floor Map Page

Keep `/maps`, but move floor drawing display toward OpenLayers `ImageStatic` or vector layer rendering.

Expected behavior:

- show uploaded raster floor base map
- overlay information points
- overlay imported CAD vector layers
- click search result -> flash target point
- edit information point coordinates with drag interaction
- optional CAD layer visibility toggles

### CAD/DXF Import Page

Add a new page:

`/phase3/cad-imports`

Workflow:

1. Upload DXF.
2. Parse and show detected layers.
3. Select target: campus or floor.
4. Select CAD layers to import.
5. Preview bounds and feature count.
6. Calibrate coordinates.
7. Convert to GIS layers and features.
8. Show success/failure details.

## Conversion Flow

```text
User uploads DXF
  -> backend stores original file
  -> cad_import_jobs: UPLOADED
  -> parse command sent to converter
  -> cad_import_layers created
  -> user selects layers and target
  -> user calibrates
  -> convert command sent to converter
  -> generated GeoJSON returned
  -> backend writes gis_layers and gis_features
  -> job status SUCCESS or FAILED
```

The converter response should be normalized:

```json
{
  "layers": [
    {
      "name": "弱电桥架",
      "entityCount": 120,
      "bounds": [0, 0, 123.4, 88.2],
      "featureCollection": {
        "type": "FeatureCollection",
        "features": []
      }
    }
  ],
  "failures": []
}
```

## Docker Changes

Add a dedicated service later, once implementation begins:

```yaml
cad-converter:
  image: smart-patch-panel-cad-converter:latest
  container_name: smart-patch-cad-converter
  volumes:
    - backend-uploads:/app/uploads
  environment:
    CONVERTER_WORK_DIR: /app/uploads/cad-work
```

The backend should call it through HTTP or a command queue. Prefer HTTP for the first implementation:

- `POST /convert/parse`
- `POST /convert/dxf-to-geojson`
- `GET /health`

Add `.env` entries:

```env
CAD_CONVERTER_URL=http://cad-converter:8090
CAD_IMPORT_MAX_FILE_SIZE_BYTES=52428800
CAD_IMPORT_ALLOWED_EXTENSIONS=dxf
```

DWG support should stay disabled by default:

```env
CAD_IMPORT_ENABLE_DWG=false
```

## Security And Validation

- Require authentication for all CAD/GIS APIs.
- Validate file extension and content type.
- Limit file size independently from image upload size.
- Store original CAD files outside public static paths.
- Do not execute user-provided CAD content directly in Spring Boot.
- Record conversion failures instead of returning raw converter stack traces.
- Add server-side validation for target campus/floor and selected layers.

## Implementation Phases

### Phase A: OpenLayers Foundation

- Add `ol` dependency to frontend.
- Replace `GisCampusPage.vue` Leaflet map with OpenLayers.
- Keep current `/api/gis/overview` response compatible.
- Render campus center, building markers, ducts, and cable paths.
- Keep existing CRUD panels working.

### Phase B: GIS Layer Registry

- Add `gis_layers` and `gis_features`.
- Add CRUD and feature APIs.
- Render `gis_features` as OpenLayers vector layers.
- Add layer visibility and style controls.

### Phase C: Floor Map Integration

- Render floor raster base map through OpenLayers.
- Overlay information points and imported vector layers.
- Add drag-to-update coordinate behavior for information points.
- Keep existing map upload API.

### Phase D: DXF Import

- Add CAD import schema and REST APIs.
- Add converter Docker service.
- Support DXF upload, parse, layer selection, calibration, conversion, and failure details.
- Convert selected DXF layers into `gis_layers` and `gis_features`.

### Phase E: CAD/DWG Extension

- Evaluate DWG conversion strategy after DXF is stable.
- Prefer requiring DXF export unless a reliable converter is available.

## Testing Plan

Frontend:

- `npm run build`
- Open `/phase3/gis` and verify map renders without external tile URL.
- Verify building click routes to `/maps`.
- Verify layer toggles and feature selection.

Backend:

- `mvn test`
- API tests for GIS layer CRUD.
- API tests for CAD job lifecycle and invalid file rejection.
- Integration test with a small sample DXF when converter service exists.

Docker:

- `docker compose config`
- Start converter service healthcheck.
- Upload DXF through Nginx path and verify backend can access stored file.

## Acceptance Criteria

- GIS campus page uses OpenLayers and no longer depends on Leaflet for primary rendering.
- Existing campus/building/duct/cable path data still displays.
- GIS layers and features can be listed, created, edited, and deleted through REST APIs.
- A DXF file can be uploaded, parsed into layer metadata, selectively imported, and displayed as GeoJSON on the map.
- Failed CAD entities are visible as import failure details.
- Docker Compose includes a clear path for the CAD converter service.
- Existing Phase 1/2/3 functions continue to work.
