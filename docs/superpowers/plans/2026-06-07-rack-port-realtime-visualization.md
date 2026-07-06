# Rack Port Realtime Visualization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Add authoritative planned-versus-actual port state, SVG rack visualization, per-rack 3D visualization, realtime rack events, mock hardware discovery, and shared 2D/3D interaction without breaking existing link or room-3D features.

**Architecture:** Keep Vue 3, Pinia, Spring Boot, MyBatis/JDBC, PostgreSQL, and the existing room-level Three.js page. Add a focused port-topology domain beside the legacy static/dynamic link modules; a backend service calculates `IDLE`, `CORRECT`, `ERROR`, and `UNKNOWN`, while both rack renderers consume one aggregate DTO and one Pinia store. REST remains the snapshot and mutation transport, and a rack-scoped WebSocket carries incremental events.

**Tech Stack:** Java 17, Spring Boot 3, JdbcTemplate, Flyway, PostgreSQL, JUnit 5, Vue 3, TypeScript, Pinia, SVG, Three.js, Vitest.

---

### Task 1: Port topology schema

**Files:**
- Create: `backend/src/main/resources/db/migration/V10__rack_port_realtime_visualization.sql`

- [x] Add physical rack dimensions without changing existing capacity semantics.
- [x] Add device depth and complete template-port geometry fields.
- [x] Create planned link and actual link tables with two port endpoints, lifecycle state, discovery metadata, timestamps, indexes, and endpoint integrity checks.
- [x] Keep legacy `static_links`, `dynamic_links`, and `ports.status` untouched.

### Task 2: Authoritative port status service

**Files:**
- Create: `backend/src/test/java/com/smartpatch/panel/rack/PortLinkStatusServiceTest.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/PortLinkState.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/PortStatusView.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/PortLinkStatusService.java`

- [x] Write tests for adapter-offline `UNKNOWN`, no-actual `IDLE`, matching peers `CORRECT`, and mismatching peers `ERROR`.
- [x] Run the focused test and verify it fails because the service is absent.
- [x] Implement the pure state calculation and database-backed rack status query.
- [x] Run the focused test and verify all cases pass.

### Task 3: Device placement validation

**Files:**
- Create: `backend/src/test/java/com/smartpatch/panel/rack/DevicePlacementServiceTest.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/DevicePlacementService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/DeviceController.java`

- [x] Write tests for valid placement, U-range overflow, invalid height, and overlap.
- [x] Run the focused test and verify it fails.
- [x] Implement transactional create/update validation and wire it into the device controller.
- [x] Run the focused test and verify it passes.

### Task 4: Link discovery adapter and topology APIs

**Files:**
- Create: `backend/src/test/java/com/smartpatch/panel/rack/PortTopologyServiceTest.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/LinkDiscoveryAdapter.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/MockLinkDiscoveryAdapter.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java`
- Create: `backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java`

- [x] Test endpoint uniqueness and connect/disconnect behavior.
- [x] Implement planned-link CRUD, actual-link snapshot mutation, discovery metadata, and rack ownership validation.
- [x] Add REST endpoints for planned links, actual links, port statuses, and mock events.
- [x] Return clear `400` responses for self-links, cross-rack links, duplicate active endpoints, and unknown ports.

### Task 5: Rack aggregate and realtime event channel

**Files:**
- Create: `backend/src/test/java/com/smartpatch/panel/rack/RackEventWebSocketHandlerTest.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/RackEventWebSocketHandler.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/RackEventPublisher.java`
- Create: `backend/src/main/java/com/smartpatch/panel/rack/RackVisualizationService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/config/WebSocketConfig.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/RackController.java`
- Modify: `backend/src/test/java/com/smartpatch/panel/config/WebSocketConfigTest.java`

- [x] Test that a rack event reaches only sessions subscribed to that rack.
- [x] Add `/ws/racks?rackId={id}` without changing `/ws/alerts`.
- [x] Publish `PORT_STATUS_CHANGED`, `RACK_STATUS_SNAPSHOT`, `LINK_CHANGED`, and `LINK_ERROR_ALARM`.
- [x] Refactor the visualization endpoint to return rack dimensions, normalized devices, actual ports, template geometry, planned links, actual links, and calculated statuses.

### Task 6: Shared frontend rack model and layout

**Files:**
- Modify: `frontend/package.json`
- Create: `frontend/src/types/rackVisualization.ts`
- Create: `frontend/src/utils/rackLayout.ts`
- Create: `frontend/src/utils/rackLayout.test.ts`
- Create: `frontend/src/stores/rackVisualization.ts`

- [x] Add Vitest and a `test` script.
- [x] Test U-to-pixel placement, port geometry normalization, and cable endpoint calculation.
- [x] Implement shared typed models, layout helpers, selection state, cable visibility, 2D/3D mode, snapshot loading, and WebSocket reconnect.
- [x] Run focused frontend tests.

### Task 7: SVG 2D and rack-level Three.js

**Files:**
- Rewrite: `frontend/src/components/RackView.vue`
- Create: `frontend/src/components/RackThreeView.vue`
- Modify: `frontend/src/pages/RackPage.vue`
- Modify: `frontend/src/styles/app.css`

- [x] Render the rack, U scale, mounted devices, real/template front panels, colored ports, planned and actual cable overlays in SVG.
- [x] Add port hover details, click selection, cable toggle, state legend, and a right-side detail panel.
- [x] Render the same devices and ports in a rack-level Three.js scene with OrbitControls, reset view, click selection, and cable curves.
- [x] Keep unit-click device mounting and the existing room-level 3D page.
- [x] Keep 2D and 3D selection synchronized through Pinia.

### Task 8: Documentation and verification

**Files:**
- Modify: `README.md`

- [x] Document the port state semantics, planned/actual topology APIs, mock events, WebSocket messages, and 2D/3D operation.
- [x] Run backend focused tests and full Maven tests.
- [x] Run frontend tests and production build.
- [x] Inspect the final diff for accidental changes to legacy link semantics.
