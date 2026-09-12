# Phase 2 Enhancement Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Phase 2 operational modules on top of the Phase 1 smart patch panel system.

**Architecture:** Keep Phase 1 tables and APIs intact. Add a Phase 2 Flyway migration and use a safe generic JDBC CRUD layer for the large set of Phase 2 management tables, plus focused controllers for import/export, static trace, mock dynamic events, alerts, reports, search, QR batches, and scans. Extend the Vue admin with grouped menus, generic Phase 2 CRUD pages, and custom operational pages.

**Tech Stack:** Spring Boot 3, Java 17, PostgreSQL, Redis, WebSocket, Apache POI, ZXing, Vue 3, TypeScript, Element Plus, ECharts.

---

### Task 1: Phase 2 Schema And Backend Dependencies

- [ ] Add `V3__phase2_schema.sql` with Phase 2 tables.
- [ ] Add backend dependencies for JDBC, WebSocket, Excel, and QR generation.
- [ ] Add tests for the generic Phase 2 resource registry and mock event comparison.

### Task 2: Generic Phase 2 Resource API

- [ ] Add whitelisted resource metadata for Phase 2 tables.
- [ ] Add `Phase2CrudService` using `JdbcTemplate`.
- [ ] Add REST endpoints for Phase 2 CRUD resources.

### Task 3: Specialized Phase 2 APIs

- [ ] Add import template, import job, and import failure APIs.
- [ ] Add CSV/Excel export and QR batch download APIs.
- [ ] Add static link trace API.
- [ ] Add mock dynamic link event API and comparison/alert generation.
- [ ] Add alert action APIs and WebSocket push.
- [ ] Add report, search, dashboard, and mock scan APIs.

### Task 4: Frontend Phase 2 Pages

- [ ] Add Phase 2 resource configs and routes.
- [ ] Group admin navigation.
- [ ] Add import/export, static trace, dynamic mock, alert center, report center, search, and scan pages.
- [ ] Enhance dashboard with Phase 2 metrics.

### Task 5: Documentation And Verification

- [ ] Update README with Phase 2 modules, startup, and test flows.
- [ ] Run available backend/frontend checks.
- [ ] Record environment blockers if local Maven/Docker/npm dependencies are unavailable.
