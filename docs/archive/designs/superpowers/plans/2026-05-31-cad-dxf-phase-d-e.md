# CAD/DXF Phase D + Phase E Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a secure CAD/DXF import pipeline that parses DXF files, lets users select CAD layers, converts selected layers into GIS layers/features, and keeps DWG disabled by default with a clear extension path.

**Architecture:** Spring Boot owns authentication, job lifecycle, metadata, GIS writes, and failure records. A separate stateless `cad-converter` service parses DXF from the shared uploads volume and returns normalized GeoJSON so CAD parsing does not live inside the business service. The frontend adds an import workflow page that reuses the existing GIS layer model and OpenLayers rendering already implemented in earlier phases.

**Tech Stack:** Spring Boot 3, Java 17, JdbcTemplate, Flyway, PostgreSQL, Vue 3, Element Plus, Python 3 stdlib HTTP service, Docker Compose.

---

### Task 1: Backend CAD Import Lifecycle

**Files:**
- Create: `backend/src/main/resources/db/migration/V7__cad_import_schema.sql`
- Create: `backend/src/main/java/com/smartpatch/panel/config/CadImportProperties.java`
- Create: `backend/src/main/java/com/smartpatch/panel/config/CadConverterConfig.java`
- Create: `backend/src/main/java/com/smartpatch/panel/service/CadImportService.java`
- Create: `backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java`
- Modify: `backend/src/main/resources/application.yml`
- Modify: `backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java`
- Test: `backend/src/test/java/com/smartpatch/panel/service/CadImportServiceTest.java`

- [x] **Step 1: Write failing tests**

Cover default DWG rejection and selected DXF layer conversion into `gis_layers` / `gis_features`.

- [x] **Step 2: Add migration**

Create `cad_import_jobs`, `cad_import_layers`, and `cad_import_failures` with timestamps, indexes, and foreign keys to existing GIS tables.

- [x] **Step 3: Add service and properties**

Implement upload validation, converter calls, layer discovery, layer selection, calibration persistence, conversion, feature transform, and failure recording.

- [x] **Step 4: Add REST API**

Expose `/api/cad/imports`, parse, layer selection, calibration, convert, failures, and artifacts endpoints.

### Task 2: Converter Service

**Files:**
- Create: `cad-converter/Dockerfile`
- Create: `cad-converter/app.py`

- [x] **Step 1: Implement service endpoints**

Add `GET /health`, `POST /convert/parse`, and `POST /convert/dxf-to-geojson`.

- [x] **Step 2: Implement pure-DXF parser**

Parse common ASCII DXF entities: `LINE`, `LWPOLYLINE`, `POLYLINE`/`VERTEX`, `POINT`, `CIRCLE`, `ARC`, `TEXT`, and `MTEXT`. Unsupported entities become failure records.

- [x] **Step 3: Normalize output**

Return layer summaries, bounds, entity counts, GeoJSON feature collections, and conversion failures.

### Task 3: Frontend Import Workflow

**Files:**
- Create: `frontend/src/pages/CadImportPage.vue`
- Modify: `frontend/src/router/index.ts`
- Modify: `frontend/src/layout/AdminLayout.vue`
- Modify: `frontend/src/styles/app.css`

- [x] **Step 1: Add route and menu**

Add `/phase3/cad-imports` and a visible “CAD/DXF 导入” menu entry.

- [x] **Step 2: Add upload and job list**

Support target type, target ID, DXF upload, job refresh, parse, convert, and failure display.

- [x] **Step 3: Add layer selection and calibration**

Show detected CAD layers, allow selecting layers, save calibration parameters, and trigger conversion.

### Task 4: Deployment And Documentation

**Files:**
- Modify: `docker-compose.yml`
- Modify: `.env.example`
- Modify: `README.md`

- [x] **Step 1: Add cad-converter service**

Reference `CAD_CONVERTER_IMAGE`, mount `backend-uploads`, add healthcheck, and pass converter URL to backend.

- [x] **Step 2: Update README**

Describe CAD/DXF import, DWG policy, build commands, environment variables, and API endpoints.

### Task 5: Verification

- [x] **Step 1: Backend**

Run `cd backend && mvn -q test`.

- [x] **Step 2: Converter**

Run `python3 -m py_compile cad-converter/app.py`.

- [x] **Step 3: Frontend**

Run `cd frontend && npm run build`.

- [x] **Step 4: Static checks**

Run `git diff --check`.
