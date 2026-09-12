# GIS Phase B + Phase C Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a unified GIS layer/feature model and move the floor map page onto OpenLayers with raster base maps, information point overlays, and imported vector layers.

**Architecture:** Backend adds `gis_layers` and `gis_features` in a new Flyway migration, plus dedicated `/api/gis/layers` and `/api/gis/features` APIs. Existing campus GIS and floor map data remain compatible through a `GisLayerService` that returns legacy assets plus the new normalized feature layers.

**Tech Stack:** Spring Boot 3, Java 17, PostgreSQL, Flyway, JdbcTemplate, Vue 3, TypeScript, Element Plus, OpenLayers.

---

### Task 1: Backend GIS Layer Schema And Service

**Files:**
- Create: `backend/src/main/resources/db/migration/V6__gis_layers_features.sql`
- Create: `backend/src/main/java/com/smartpatch/panel/service/GisLayerService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java`
- Test: `backend/src/test/java/com/smartpatch/panel/service/GisLayerServiceTest.java`

- [x] **Step 1: Write service tests**

Test that legacy campus rows are exposed as GeoJSON-compatible feature collections and that floor coordinates invert Y for OpenLayers percent projection.

- [x] **Step 2: Add migration**

Create `gis_layers` and `gis_features` without modifying existing migrations.

- [x] **Step 3: Implement service**

Implement campus overview enrichment, layer listing, feature CRUD helpers, and floor overview aggregation.

### Task 2: Backend REST API

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/controller/GisLayerController.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/GisController.java`

- [x] **Step 1: Add layer and feature endpoints**

Add:

```text
GET /api/gis/layers
POST /api/gis/layers
PUT /api/gis/layers/{id}
DELETE /api/gis/layers/{id}
GET /api/gis/layers/{id}/features
POST /api/gis/layers/{id}/features
PUT /api/gis/features/{id}
DELETE /api/gis/features/{id}
GET /api/gis/floors/{floorId}/overview
```

- [x] **Step 2: Update existing overview**

Keep existing fields and add `layers`, `features`, and `layerStyles`.

### Task 3: Frontend Shared OpenLayers Utilities

**Files:**
- Create: `frontend/src/utils/openlayers.ts`

- [x] **Step 1: Add projection and feature helpers**

Create helpers for percent-based floor projection, GeoJSON-like geometry parsing, style creation, and point coordinate conversion.

### Task 4: Campus GIS Layer Controls

**Files:**
- Modify: `frontend/src/pages/GisCampusPage.vue`
- Modify: `frontend/src/styles/app.css`

- [x] **Step 1: Consume unified layers**

Render persisted `gis_features` together with legacy campus features.

- [x] **Step 2: Add layer visibility panel**

Allow toggling buildings, ducts, cable paths, and custom GIS layers.

### Task 5: Floor Map OpenLayers Integration

**Files:**
- Modify: `frontend/src/pages/MapEditorPage.vue`
- Modify: `frontend/src/styles/app.css`

- [x] **Step 1: Replace image/button map with OpenLayers**

Use `ImageStatic` over extent `[0, 0, 100, 100]`.

- [x] **Step 2: Overlay information points and imported layers**

Render information points as vector features and floor `gis_features` as additional vector layers.

- [x] **Step 3: Preserve marking workflow**

Clicking the map saves selected information point coordinates. Existing search jump with `pointId` still flashes the target.

### Task 6: Verification

**Files:**
- No production files.

- [x] **Step 1: Backend**

Run:

```bash
cd backend
mvn -q test
```

- [x] **Step 2: Frontend**

Run:

```bash
cd frontend
npm run build
```
