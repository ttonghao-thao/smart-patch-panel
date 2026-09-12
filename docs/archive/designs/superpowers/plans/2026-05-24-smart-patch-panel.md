# Smart Patch Panel Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a runnable phase-1 smart patch panel admin system with Spring Boot backend, Vue admin frontend, Flyway schema, and Docker Compose deployment.

**Architecture:** The backend provides secured REST APIs and persistence through MyBatis-Plus. The frontend provides authenticated Element Plus management pages and custom map, rack, trace, and dashboard views. Docker Compose wires PostgreSQL, Redis, MinIO, backend, frontend, and Nginx.

**Tech Stack:** Java 17, Spring Boot 3, MyBatis-Plus, Spring Security, JWT, PostgreSQL, Redis, Vue 3, TypeScript, Vite, Element Plus, Pinia, Vue Router, Docker Compose.

---

### Task 1: Backend Foundation

**Files:**
- Create backend Maven project, application config, Dockerfile, Flyway migration, and Java package structure.
- Add security, JWT, MyBatis-Plus pagination, audit fill, upload resource mapping, and default admin initialization.

- [x] Create backend project files.
- [x] Add database schema migration.
- [x] Add authentication and security plumbing.
- [x] Add storage interface and local upload implementation.

### Task 2: Backend Domain APIs

**Files:**
- Create entities, mappers, generic CRUD controller, resource controllers, dashboard, map upload, rack visualization, and link tracing endpoints.

- [x] Add entities for all phase-1 domain objects.
- [x] Add MyBatis-Plus mapper interfaces.
- [x] Add REST controllers for CRUD resources.
- [x] Add specialized dashboard, map, rack visualization, and trace APIs.

### Task 3: Frontend Foundation

**Files:**
- Create Vite Vue TypeScript app, router, Pinia auth store, Axios client, layout, styles, and Dockerfile.

- [x] Add frontend project metadata.
- [x] Add authenticated route guard.
- [x] Add admin shell with menu navigation.
- [x] Add API helper and auth store.

### Task 4: Frontend Pages

**Files:**
- Create login, dashboard, generic CRUD pages, map marking page, rack page with 42U visualization, and link tracing page.

- [x] Add all requested pages and route entries.
- [x] Use Element Plus tables, forms, dialogs, and pagination on CRUD screens.
- [x] Implement map upload and coordinate marking.
- [x] Implement rack 42U display and link trace panel.

### Task 5: Deployment And Docs

**Files:**
- Create docker-compose.yml, Nginx config, README, and verification notes.

- [x] Add six-service Docker Compose deployment.
- [x] Add Nginx gateway config.
- [x] Document local and Docker startup.
- [x] Run available verification commands.
