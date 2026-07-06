# Smart Patch Panel Whole-System Optimization Design

## Goal

Optimize the implemented Smart Patch Panel system from the product-level target instead of the phase boundaries. The first optimization pass focuses on runtime reliability, predictable deployment, maintainable module boundaries, and preserving all existing Phase 1, Phase 2, and Phase 3 functions.

## Scope

This pass keeps the existing feature set intact:

- Authentication, admin console, asset CRUD, maps, racks, links, and dashboard.
- Batch operations, static and dynamic links, DTU, commands, alerts, reports, templates, search, and scan pages.
- Operations screen, 3D room, GIS campus, optical fiber, work orders, inspection, analysis, and integration pages.

The pass does not redesign product workflows or replace current UI pages. It improves the foundations those pages already use.

## Recommended Approach

Use a reliability-first optimization:

1. Stabilize database migrations and seed data relationships.
2. Tighten backend resource boundaries and shared services.
3. Make current-state business data consistent, especially dynamic links.
4. Align WebSocket security with the existing CORS policy.
5. Split oversized frontend configuration into domain files.
6. Improve import/export robustness and failure details.
7. Make startup and build expectations explicit in Docker and README.

This approach gives the largest immediate benefit with the smallest risk. Larger domain refactors and visual polish can follow after the system is easier to run and verify.

## Backend Design

### Database Migrations

Avoid hard-coded seed IDs in migration scripts. Seed relationships should be created through stable keys, CTEs, or follow-up lookup statements. If an existing migration may already have been applied in a user environment, add a new migration for indexes and constraints instead of mutating historical migrations.

Add safe consistency constraints where useful:

- Dynamic link current-state uniqueness by source and target endpoint.
- Common lookup indexes for alerts, commands, DTU status, work orders, and inspection records.
- Optional seed correction statements that are idempotent.

### Resource Registry

Replace the phase-specific resource registry naming with a neutral resource registry that can own all generic CRUD resources. Keep existing API paths working:

- `/api/phase2/{resource}`
- `/api/phase3/{resource}`

Internally, resources should carry a domain/group field so error messages and future menus can distinguish assets, operations, reports, GIS, inspection, and integrations.

### Dynamic Link State

Dynamic link events remain append-only in the event table. The dynamic link current-state table should behave as an upserted snapshot:

- `CONNECT` creates or updates the active current-state row.
- `DISCONNECT` marks the current-state row disconnected instead of leaving duplicate active rows.
- Illegal connect/disconnect detection continues to emit alert records.

### WebSocket Security

WebSocket origins should reuse the same configured allowed origins as normal API CORS. Local development can still allow localhost, but production should not silently accept all origins.

### Import And Export

Imports should use a small explicit module registry instead of silent fallback headers. CSV parsing should handle quoted values and commas inside fields. Import responses should keep row number, raw values, and error message so the frontend can show actionable failure details.

## Frontend Design

### Resource Configuration Split

Split the large `resourceConfigs.ts` file by product domain:

- Base assets and Phase 1 management resources.
- Operations resources from Phase 2.
- Visualization, GIS, work order, inspection, analysis, and integration resources from Phase 3.

Export a merged config from the existing import path so current pages keep working.

### Route And Menu Boundaries

Keep all existing routes accessible. Group route declarations by product domain while preserving paths. Confirm the intended post-login landing page is consistent: operations screen for big-screen entry, or dashboard for management entry.

### Visualization Robustness

The 3D room page should clean up Three.js resources safely when leaving the page. GIS should support a configured tile URL and a tile-less fallback so local demos do not depend on public map tiles being reachable.

## Deployment And Documentation

Document two startup modes:

- Local demo mode using the provided demo defaults.
- Production-like mode requiring explicit `JWT_SECRET`, bootstrap password, upload path, CORS origins, database, Redis, and MinIO settings.

If a package lock file is generated, Docker should use reproducible dependency installation. If no lock file exists, README should clearly state that dependencies must be installed before local frontend builds.

## Verification

Run the strongest available checks in the local environment:

- Backend unit or compile checks when Maven is available.
- Frontend build when dependencies are installed.
- Docker Compose config check when Docker is available.
- Static whitespace check.

If local tooling is unavailable, report the blocker clearly and keep code changes compatible with the declared toolchain.
