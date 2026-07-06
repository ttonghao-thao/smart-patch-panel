# OpenLayers GIS Phase A Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the current Leaflet renderer on `/phase3/gis` with OpenLayers while keeping the existing `/api/gis/overview` response compatible.

**Architecture:** The backend remains unchanged for Phase A. The frontend GIS page uses OpenLayers map, vector layers, feature styles, and click interactions to render campus, buildings, ducts, and cable paths from the current response shape.

**Tech Stack:** Vue 3, TypeScript, Vite, Element Plus, OpenLayers.

---

### Task 1: Add OpenLayers Dependency

**Files:**
- Modify: `frontend/package.json`
- Modify after dependency install: `frontend/package-lock.json`

- [ ] **Step 1: Add OpenLayers to frontend dependencies**

Add `"ol": "^10.2.1"` to `frontend/package.json` dependencies.

- [ ] **Step 2: Install dependency**

Run:

```bash
cd frontend
npm install ol@^10.2.1
```

Expected: `package-lock.json` records `ol` and its transitive dependencies.

### Task 2: Replace Leaflet Renderer

**Files:**
- Modify: `frontend/src/pages/GisCampusPage.vue`

- [ ] **Step 1: Replace imports**

Remove Leaflet imports and import OpenLayers modules:

```ts
import Map from 'ol/Map';
import View from 'ol/View';
import Feature from 'ol/Feature';
import Point from 'ol/geom/Point';
import LineString from 'ol/geom/LineString';
import TileLayer from 'ol/layer/Tile';
import VectorLayer from 'ol/layer/Vector';
import OSM from 'ol/source/OSM';
import XYZ from 'ol/source/XYZ';
import VectorSource from 'ol/source/Vector';
import { fromLonLat } from 'ol/proj';
import { Style, Circle as CircleStyle, Fill, Stroke, Text } from 'ol/style';
import 'ol/ol.css';
```

- [ ] **Step 2: Render existing data**

Use building `lng/lat` as OpenLayers points, duct `lng/lat` as points, and `path_json` as line strings. Preserve building click routing to `/maps?floorId=...`.

- [ ] **Step 3: Keep no-tile fallback**

When `VITE_GIS_TILE_URL` is empty or `none`, render vector data on an empty map background instead of loading external tiles.

### Task 3: Verify

**Files:**
- No production files.

- [ ] **Step 1: Build frontend**

Run:

```bash
cd frontend
npm run build
```

Expected: Vue TypeScript and Vite build pass.

- [ ] **Step 2: Server deployment check**

Run after rebuild:

```bash
docker build -t smart-patch-panel-frontend:latest ./frontend
docker compose --env-file .env up -d --force-recreate frontend nginx
```
