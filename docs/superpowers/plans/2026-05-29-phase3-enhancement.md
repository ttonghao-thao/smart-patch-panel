# Phase 3 Enhancement Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Phase 3 operations screen, 3D room visualization, GIS campus, optical fiber, work order, inspection, analytics, and integration modules on top of the Phase 1 and Phase 2 system.

**Architecture:** Keep Phase 1 and Phase 2 behavior intact. Add a `V4__phase3_schema.sql` migration for Phase 3 ownership tables, extend the existing whitelisted JDBC CRUD layer, and add focused aggregation/action controllers for screen, GIS, 3D scene, work orders, inspection, analysis, and webhooks. Extend the Vue admin with standalone operations screen plus management pages for the new modules.

**Tech Stack:** Spring Boot 3, Java 17, PostgreSQL, JdbcTemplate, Vue 3, TypeScript, Element Plus, ECharts, Three.js, Leaflet.

---

### Task 1: Phase 3 Schema And Resource Registry

- [ ] Add `V4__phase3_schema.sql` with screen, room/rack layout, GIS, optical fiber, work order, inspection, analysis, webhook, and integration tables.
- [ ] Seed useful demo rows that reference Phase 1 and Phase 2 demo data.
- [ ] Register Phase 3 tables in the whitelisted resource registry.
- [ ] Add a `/api/phase3/{resource}` CRUD controller that reuses the existing generic service.

### Task 2: Phase 3 Aggregation And Action APIs

- [ ] Add `/api/screen/overview` and `/api/screen/config`.
- [ ] Add `/api/rooms/{id}/three-scene`.
- [ ] Add `/api/gis/overview`.
- [ ] Add work order actions, including alert-to-work-order, assign, process, close, and logs.
- [ ] Add inspection exception-to-work-order action and QR lookup.
- [ ] Add analysis trend/suggestion APIs.
- [ ] Add webhook test delivery API.

### Task 3: Phase 3 Frontend Pages

- [ ] Add Three.js and Leaflet dependencies.
- [ ] Add standalone operations screen with fullscreen support and backend entry cube.
- [ ] Add 3D room page with clickable racks and double-click to 2D rack view.
- [ ] Add GIS campus page with buildings, ducts, paths, and building-to-floor navigation.
- [ ] Add optical fiber, work order, inspection, analysis, and integration pages.
- [ ] Add Phase 3 routes and grouped navigation.

### Task 4: Documentation And Verification

- [ ] Update README with Phase 3 modules, APIs, and mock verification flows.
- [ ] Run available checks and record local environment blockers.
