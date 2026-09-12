# Whole-System Optimization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Stabilize the completed Smart Patch Panel implementation so Phase 1, Phase 2, and Phase 3 functions remain available while runtime reliability and maintainability improve.

**Architecture:** Keep existing public REST paths and pages stable. Introduce neutral shared backend resource classes, add targeted data consistency migration, tighten WebSocket security, improve import parsing, split frontend configuration by product domain, and update startup documentation.

**Tech Stack:** Spring Boot 3, Java 17, JdbcTemplate, Flyway, Vue 3, TypeScript, Vite, Element Plus, Three.js, Leaflet, Docker Compose.

---

### Task 1: Backend Generic Resource Boundary

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/resource/CrudResource.java`
- Create: `backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java`
- Create: `backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/Phase2CrudController.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/Phase3CrudController.java`
- Modify: `backend/src/test/java/com/smartpatch/panel/phase2/Phase2ResourceRegistryTest.java`
- Delete: `backend/src/main/java/com/smartpatch/panel/phase2/Phase2Resource.java`
- Delete: `backend/src/main/java/com/smartpatch/panel/phase2/Phase2ResourceRegistry.java`
- Delete: `backend/src/main/java/com/smartpatch/panel/phase2/Phase2CrudService.java`

- [ ] **Step 1: Write the failing registry test**

```java
ResourceRegistry registry = new ResourceRegistry();
CrudResource resource = registry.require("work-orders");
assertEquals("operations", resource.domain());
assertEquals("work_orders", resource.tableName());
IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> registry.require("app_user"));
assertTrue(ex.getMessage().contains("Unsupported resource"));
```

- [ ] **Step 2: Run the focused backend test**

Run: `cd backend && mvn -q -Dtest=ResourceRegistryTest test`

Expected before implementation: compile failure because `ResourceRegistry` does not exist.

- [ ] **Step 3: Add neutral resource classes**

Move the existing whitelist entries into `ResourceRegistry`. Keep whitelisted table and column behavior unchanged. Add a `domain` field to each resource.

- [ ] **Step 4: Wire controllers to `GenericCrudService`**

Change both phase CRUD controllers to depend on `GenericCrudService` while preserving `/api/phase2/{resource}` and `/api/phase3/{resource}`.

- [ ] **Step 5: Run the focused backend test again**

Run: `cd backend && mvn -q -Dtest=ResourceRegistryTest test`

Expected after implementation: pass when Maven is available.

### Task 2: Dynamic Link Current-State Consistency

**Files:**
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/DynamicLinkController.java`
- Create: `backend/src/test/java/com/smartpatch/panel/controller/DynamicLinkControllerTest.java`
- Create: `backend/src/main/resources/db/migration/V5__whole_system_optimization.sql`

- [ ] **Step 1: Write a focused test for repeated dynamic events**

Use an in-memory mocked `JdbcTemplate` or controller-level slice to prove that a repeated `CONNECT` updates the same endpoint snapshot instead of inserting duplicate current-state rows.

- [ ] **Step 2: Run the focused test**

Run: `cd backend && mvn -q -Dtest=DynamicLinkControllerTest test`

Expected before implementation: failure because the controller only inserts.

- [ ] **Step 3: Implement lookup-then-update snapshot behavior**

Keep `dynamic_link_events` append-only. In `upsertDynamicLink`, query `dynamic_links` by source type/id and target type/id. Update the existing row when present; insert only when absent.

- [ ] **Step 4: Add safe indexes**

Add `V5__whole_system_optimization.sql` with non-destructive indexes for dynamic links, alerts, commands, DTU controllers, work orders, inspection records, and integration deliveries.

- [ ] **Step 5: Run the focused test again**

Run: `cd backend && mvn -q -Dtest=DynamicLinkControllerTest test`

Expected after implementation: pass when Maven is available.

### Task 3: WebSocket Origin Policy

**Files:**
- Modify: `backend/src/main/java/com/smartpatch/panel/config/WebSocketConfig.java`
- Create: `backend/src/test/java/com/smartpatch/panel/config/WebSocketConfigTest.java`

- [ ] **Step 1: Write the configuration test**

Verify that `WebSocketConfig` reads `SecurityProperties` and does not hard-code `*`.

- [ ] **Step 2: Run the focused test**

Run: `cd backend && mvn -q -Dtest=WebSocketConfigTest test`

Expected before implementation: failure because the config only calls `setAllowedOriginPatterns("*")`.

- [ ] **Step 3: Inject `SecurityProperties` into `WebSocketConfig`**

Use configured allowed origins for `/ws/alerts`. Keep local defaults from `application.yml`.

- [ ] **Step 4: Run the focused test again**

Run: `cd backend && mvn -q -Dtest=WebSocketConfigTest test`

Expected after implementation: pass when Maven is available.

### Task 4: Import And Export Robustness

**Files:**
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java`
- Create: `backend/src/main/java/com/smartpatch/panel/importing/ImportModule.java`
- Create: `backend/src/main/java/com/smartpatch/panel/importing/CsvParser.java`
- Create: `backend/src/test/java/com/smartpatch/panel/importing/CsvParserTest.java`

- [ ] **Step 1: Write CSV parser tests**

Cover quoted commas, escaped quotes, empty fields, and CRLF line endings.

- [ ] **Step 2: Run the parser test**

Run: `cd backend && mvn -q -Dtest=CsvParserTest test`

Expected before implementation: compile failure because `CsvParser` does not exist.

- [ ] **Step 3: Implement a small CSV parser**

Parse RFC-4180 style rows needed by templates without adding a new dependency. Preserve current `.xlsx` import behavior.

- [ ] **Step 4: Replace fallback module headers**

Unknown import modules should return HTTP 400 instead of a generic template. Export should also reject unsupported modules instead of silently returning report snapshots.

- [ ] **Step 5: Run the parser test again**

Run: `cd backend && mvn -q -Dtest=CsvParserTest test`

Expected after implementation: pass when Maven is available.

### Task 5: Frontend Configuration Split

**Files:**
- Create: `frontend/src/pages/resourceConfigs/shared.ts`
- Create: `frontend/src/pages/resourceConfigs/base.ts`
- Create: `frontend/src/pages/resourceConfigs/phase2.ts`
- Create: `frontend/src/pages/resourceConfigs/phase3.ts`
- Create: `frontend/src/pages/resourceConfigs/index.ts`
- Modify: `frontend/src/pages/resourceConfigs.ts`

- [ ] **Step 1: Preserve the existing import contract**

Keep `import { resourceConfigs } from './resourceConfigs'` working for current pages.

- [ ] **Step 2: Move base resources**

Move users, buildings, floors, rooms, racks, devices, ports, info points, and links into `base.ts`.

- [ ] **Step 3: Move operations resources**

Move import/export jobs, static and dynamic links, DTU, commands, alerts, reports, device templates, and scan resources into `phase2.ts`.

- [ ] **Step 4: Move visualization and integration resources**

Move screen, room layouts, GIS, optical fiber, work orders, inspection, analysis, webhooks, and integrations into `phase3.ts`.

- [ ] **Step 5: Run frontend type check**

Run: `cd frontend && npm run build`

Expected after implementation: pass when dependencies are installed.

### Task 6: Visualization And Startup Polish

**Files:**
- Modify: `frontend/src/pages/ThreeRoomPage.vue`
- Modify: `frontend/src/pages/GisCampusPage.vue`
- Modify: `README.md`
- Modify: `frontend/Dockerfile`

- [ ] **Step 1: Clean Three.js resources safely**

Replace direct `innerHTML` clearing with child removal and dispose renderer resources on unmount.

- [ ] **Step 2: Add GIS tile fallback behavior**

Use the configured tile layer when available and keep the map usable with markers and paths when tiles do not load.

- [ ] **Step 3: Clarify startup documentation**

Document demo defaults, production-required secrets, dependency installation, package-lock behavior, and available verification commands.

- [ ] **Step 4: Keep Dockerfile compatible with current lock-file state**

Use `npm ci` only if a lock file exists. Otherwise keep `npm install` and document why.

### Task 7: Verification

**Files:**
- No source changes unless verification reveals a defect.

- [ ] **Step 1: Run static whitespace check**

Run: `git diff --check`

- [ ] **Step 2: Run backend tests when Maven is available**

Run: `cd backend && mvn -q test`

- [ ] **Step 3: Run frontend build when dependencies are installed**

Run: `cd frontend && npm run build`

- [ ] **Step 4: Run Docker Compose config when Docker is available**

Run: `docker compose config`

- [ ] **Step 5: Report exact blockers**

If Maven, Docker, or frontend dependencies are unavailable, report the exact command output instead of claiming those checks passed.
