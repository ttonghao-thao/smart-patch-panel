# NMS Phase 2 Operations Productization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the Stage 2 NMS productization layer: alert lifecycle, MAC monitoring, VCT detection, RBAC/audit, service health, NMS reports, and operator-focused frontend workflows.

**Architecture:** Keep the existing Spring Boot backend and Vue frontend. Add a Stage 2 Flyway migration, focused backend services/controllers, and workflow-oriented Vue pages. MQTT behavior must remain compliant with `docs/线架系统功能需求与MQTT协议设计.md`; all DTU interactions go through existing standard command publishing.

**Tech Stack:** Spring Boot 3, Java 17, JdbcTemplate, Flyway, PostgreSQL, SNMP4J, Vue 3, TypeScript, Element Plus, ECharts.

---

## File Structure

Create backend files:

- `backend/src/main/resources/db/migration/V14__nms_phase2_operations_productization.sql`
- `backend/src/main/java/com/smartpatch/panel/nms/NmsOperationAuditService.java`
- `backend/src/main/java/com/smartpatch/panel/nms/NmsServiceHealthService.java`
- `backend/src/main/java/com/smartpatch/panel/nms/NmsAlertLifecycleService.java`
- `backend/src/main/java/com/smartpatch/panel/nms/NmsMacMonitoringService.java`
- `backend/src/main/java/com/smartpatch/panel/nms/NmsVctService.java`
- `backend/src/main/java/com/smartpatch/panel/controller/NmsHealthController.java`
- `backend/src/main/java/com/smartpatch/panel/controller/NmsMacController.java`
- `backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java`
- `backend/src/main/java/com/smartpatch/panel/controller/NmsAuditController.java`

Modify backend files:

- `backend/src/main/java/com/smartpatch/panel/phase2/AlertService.java`
- `backend/src/main/java/com/smartpatch/panel/controller/AlertCenterController.java`
- `backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java`
- `backend/src/main/java/com/smartpatch/panel/service/NmsCorrelationService.java`
- `backend/src/main/java/com/smartpatch/panel/controller/ReportController.java`
- `backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java`
- `backend/src/main/java/com/smartpatch/panel/security/UserPrincipal.java`
- `backend/src/main/java/com/smartpatch/panel/security/JwtAuthenticationFilter.java`
- `backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java`

Create frontend files:

- `frontend/src/pages/NmsHealthPage.vue`
- `frontend/src/pages/NmsMacMonitorPage.vue`
- `frontend/src/pages/NmsVctPage.vue`
- `frontend/src/pages/NmsAuditPage.vue`

Modify frontend files:

- `frontend/src/layout/AdminLayout.vue`
- `frontend/src/router/index.ts`
- `frontend/src/pages/AlertCenterPage.vue`
- `frontend/src/pages/NmsCorePage.vue`
- `frontend/src/pages/ReportCenterPage.vue`
- `frontend/src/pages/resourceConfigs/nms.ts`
- `frontend/src/api/http.ts`
- `frontend/src/stores/auth.ts`
- `frontend/src/styles/app.css`

Modify docs:

- `README.md`

---

### Task 1: Database Model

**Files:**
- Create: `backend/src/main/resources/db/migration/V14__nms_phase2_operations_productization.sql`

- [ ] **Step 1: Write the migration**

Create tables and safe extensions:

```sql
alter table alerts
    add column if not exists lifecycle_status varchar(32) not null default 'ACTIVE',
    add column if not exists merge_key varchar(255),
    add column if not exists occurrence_count integer not null default 1,
    add column if not exists recovered_at timestamp,
    add column if not exists closed_at timestamp,
    add column if not exists location_summary varchar(1000),
    add column if not exists last_payload jsonb not null default '{}'::jsonb;

create unique index if not exists uk_alerts_active_merge_key
    on alerts(merge_key)
    where lifecycle_status in ('ACTIVE', 'ACKED', 'PROCESSING');

create table if not exists nms_service_health (
    id bigserial primary key,
    component varchar(64) not null unique,
    display_name varchar(128) not null,
    enabled boolean not null default true,
    status varchar(32) not null default 'UNKNOWN',
    last_success_at timestamp,
    last_failure_at timestamp,
    success_count bigint not null default 0,
    failure_count bigint not null default 0,
    last_error varchar(2000),
    detail_json jsonb not null default '{}'::jsonb,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table if not exists nms_scheduler_runs (
    id bigserial primary key,
    job_name varchar(128) not null,
    status varchar(32) not null,
    started_at timestamp not null default now(),
    finished_at timestamp,
    duration_ms bigint,
    result_json jsonb not null default '{}'::jsonb,
    error_message varchar(2000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);
create index if not exists idx_nms_scheduler_runs_job_time on nms_scheduler_runs(job_name, started_at desc);

create table if not exists nms_mac_policies (
    id bigserial primary key,
    relation_id bigint references nms_port_relations(id) on delete cascade,
    switch_port_id bigint references nms_switch_ports(id) on delete cascade,
    policy_name varchar(128) not null,
    port_role varchar(64) not null default 'NORMAL_TERMINAL',
    mac_policy varchar(64) not null default 'STRICT_SINGLE',
    mac_limit integer not null default 1,
    lost_grace_seconds integer not null default 180,
    flapping_window_seconds integer not null default 300,
    flapping_threshold integer not null default 5,
    status varchar(32) not null default 'ACTIVE',
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

create table if not exists nms_mac_policy_lists (
    id bigserial primary key,
    policy_id bigint not null references nms_mac_policies(id) on delete cascade,
    list_type varchar(32) not null,
    mac_address varchar(64) not null,
    remark varchar(500),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(policy_id, list_type, mac_address)
);

create table if not exists nms_mac_analysis_runs (
    id bigserial primary key,
    started_at timestamp not null default now(),
    finished_at timestamp,
    snapshot_since timestamp,
    snapshots_scanned integer not null default 0,
    events_created integer not null default 0,
    alerts_created integer not null default 0,
    status varchar(32) not null default 'SUCCESS',
    error_message varchar(2000),
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

alter table nms_mac_events
    add column if not exists severity varchar(32) not null default 'warning',
    add column if not exists closed_at timestamp,
    add column if not exists detail_json jsonb not null default '{}'::jsonb;

create table if not exists nms_vct_jobs (
    id bigserial primary key,
    job_no varchar(128) not null unique,
    switch_id bigint references nms_switches(id) on delete set null,
    switch_port_id bigint references nms_switch_ports(id) on delete set null,
    trigger_type varchar(64) not null,
    trigger_alert_id bigint references alerts(id) on delete set null,
    trigger_work_order_id bigint,
    requested_by varchar(128),
    status varchar(32) not null default 'PENDING',
    error_message varchar(2000),
    requested_at timestamp not null default now(),
    finished_at timestamp,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now()
);

alter table nms_vct_test_records
    add column if not exists job_id bigint references nms_vct_jobs(id) on delete set null,
    add column if not exists test_status varchar(64) not null default 'UNKNOWN',
    add column if not exists error_message varchar(2000),
    add column if not exists trigger_alert_id bigint references alerts(id) on delete set null,
    add column if not exists trigger_work_order_id bigint;

create table if not exists nms_role_permissions (
    id bigserial primary key,
    role varchar(32) not null,
    permission varchar(128) not null,
    created_at timestamp not null default now(),
    updated_at timestamp not null default now(),
    unique(role, permission)
);

create table if not exists nms_user_modes (
    id bigserial primary key,
    user_id bigint references users(id) on delete cascade,
    mode varchar(32) not null default 'COMMAND',
    updated_at timestamp not null default now(),
    unique(user_id)
);
```

- [ ] **Step 2: Run Flyway-backed tests**

Run:

```bash
cd backend
mvn -q test
```

Expected: build succeeds.

---

### Task 2: Audit and Service Health

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/nms/NmsOperationAuditService.java`
- Create: `backend/src/main/java/com/smartpatch/panel/nms/NmsServiceHealthService.java`
- Create: `backend/src/main/java/com/smartpatch/panel/controller/NmsHealthController.java`
- Create: `backend/src/main/java/com/smartpatch/panel/controller/NmsAuditController.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/service/NmsCorrelationService.java`

- [ ] **Step 1: Write tests for health updates**

Create `backend/src/test/java/com/smartpatch/panel/nms/NmsServiceHealthServiceTest.java`.

Test success and failure updates write the correct component, status, count, and error fields.

- [ ] **Step 2: Implement audit service**

`NmsOperationAuditService` exposes:

```java
public void log(String operator, String action, String targetType, Object targetId, Object payload, String status, String message)
```

It inserts into `nms_operation_logs`.

- [ ] **Step 3: Implement health service**

`NmsServiceHealthService` exposes:

```java
public void markSuccess(String component, String displayName, Object detail)
public void markFailure(String component, String displayName, Throwable error, Object detail)
public Map<String, Object> overview()
public List<Map<String, Object>> components()
```

- [ ] **Step 4: Instrument SNMP and correlation**

Wrap `pollAllEnabled`, `pollSwitch`, and `evaluateAll` with health success/failure updates and scheduler run records.

- [ ] **Step 5: Add API**

Expose:

```text
GET /api/nms-health/overview
GET /api/nms-health/components
GET /api/nms-health/scheduler-runs
GET /api/nms-audit/logs
```

- [ ] **Step 6: Verify**

Run:

```bash
cd backend
mvn -q -Dtest=NmsServiceHealthServiceTest test
mvn -q test
```

---

### Task 3: Alert Lifecycle

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/nms/NmsAlertLifecycleService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/phase2/AlertService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/AlertCenterController.java`
- Modify: `frontend/src/pages/AlertCenterPage.vue`

- [ ] **Step 1: Write alert lifecycle tests**

Create `backend/src/test/java/com/smartpatch/panel/nms/NmsAlertLifecycleServiceTest.java`.

Cover:

- Same merge key updates existing active alert.
- `ack` transitions to `ACKED`.
- `process` transitions to `PROCESSING`.
- `recover` transitions to `RECOVERED`.
- `ignore` transitions to `IGNORED`.
- `close` transitions to `CLOSED`.

- [ ] **Step 2: Implement lifecycle service**

Expose:

```java
public Map<String, Object> raise(String type, String severity, String sourceType, Long sourceId, String title, String content, String mergeKey, Object payload)
public Map<String, Object> transition(Long id, String action, String operator, String message)
public Map<String, Object> detail(Long id)
public List<Map<String, Object>> actions(Long id)
```

- [ ] **Step 3: Bridge existing AlertService**

Make `AlertService.createAlert` delegate to lifecycle `raise`, preserving existing callers.

- [ ] **Step 4: Extend controller**

Expose:

```text
POST /api/alerts/{id}/ack
POST /api/alerts/{id}/process
POST /api/alerts/{id}/recover
POST /api/alerts/{id}/ignore
POST /api/alerts/{id}/close
GET  /api/alerts/{id}/detail
GET  /api/alerts/{id}/actions
```

- [ ] **Step 5: Update frontend**

`AlertCenterPage.vue` adds filters, large alert dialog, detail drawer, action timeline, and buttons for confirm/process/recover/ignore/close.

- [ ] **Step 6: Verify**

Run:

```bash
cd backend
mvn -q -Dtest=NmsAlertLifecycleServiceTest test
cd ../frontend
npm run build
```

---

### Task 4: MAC Monitoring

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/nms/NmsMacMonitoringService.java`
- Create: `backend/src/main/java/com/smartpatch/panel/controller/NmsMacController.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java`
- Create: `frontend/src/pages/NmsMacMonitorPage.vue`
- Modify: `frontend/src/router/index.ts`
- Modify: `frontend/src/layout/AdminLayout.vue`

- [ ] **Step 1: Write MAC analysis tests**

Create `backend/src/test/java/com/smartpatch/panel/nms/NmsMacMonitoringServiceTest.java`.

Cover:

- New MAC on strict terminal creates `MAC_NEW`.
- Baseline mismatch creates `MAC_CHANGED`.
- Same MAC on a different switch port creates `MAC_MOVED`.
- AP bridge over limit creates `MAC_OVER_LIMIT`.
- Repeated moves in a window create `MAC_FLAPPING`.

- [ ] **Step 2: Implement MAC service**

Expose:

```java
public Map<String, Object> analyzeRecent()
public Map<String, Object> dashboard()
public List<Map<String, Object>> timeline(Map<String, Object> filters)
public Map<String, Object> upsertPolicy(Map<String, Object> request, String operator)
```

- [ ] **Step 3: Integrate SNMP worker**

After MAC snapshots are inserted, call `analyzeRecent` or schedule it. The first implementation can call after `pollAllEnabled` and record health.

- [ ] **Step 4: Add API**

Expose:

```text
POST /api/nms-mac/analyze
GET  /api/nms-mac/dashboard
GET  /api/nms-mac/timeline
POST /api/nms-mac/policies
GET  /api/nms-mac/policies
```

- [ ] **Step 5: Build frontend page**

`NmsMacMonitorPage.vue` shows cards, policy editor, event timeline, port filters, and analyze button.

- [ ] **Step 6: Verify**

Run backend MAC tests and frontend build.

---

### Task 5: VCT Detection

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/nms/NmsVctService.java`
- Create: `backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java`
- Create: `frontend/src/pages/NmsVctPage.vue`
- Modify: `frontend/src/router/index.ts`
- Modify: `frontend/src/layout/AdminLayout.vue`

- [ ] **Step 1: Write VCT tests**

Create `backend/src/test/java/com/smartpatch/panel/nms/NmsVctServiceTest.java`.

Cover:

- Unsupported switch creates `NOT_SUPPORTED` job and test record.
- Manual trigger creates job and result record.
- Trigger from alert links `trigger_alert_id`.

- [ ] **Step 2: Implement VCT service**

Expose:

```java
public Map<String, Object> triggerManual(Long switchPortId, String operator)
public Map<String, Object> triggerFromAlert(Long alertId, String operator)
public List<Map<String, Object>> history(Long switchPortId)
public Map<String, Object> detail(Long jobId)
```

Initial implementation may use capability JSON and deterministic simulated result when real vendor VCT OIDs are absent. It must mark unsupported clearly.

- [ ] **Step 3: Add API**

Expose:

```text
POST /api/nms-vct/manual
POST /api/nms-vct/from-alert/{alertId}
GET  /api/nms-vct/history
GET  /api/nms-vct/jobs/{id}
```

- [ ] **Step 4: Build frontend page**

Page supports selecting switch/port, manual detection, result table, pair status view, and history.

- [ ] **Step 5: Verify**

Run backend VCT tests and frontend build.

---

### Task 6: RBAC and Audit Enforcement

**Files:**
- Modify: `backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/security/UserPrincipal.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/security/JwtAuthenticationFilter.java`
- Modify: `frontend/src/stores/auth.ts`
- Create or modify frontend system pages for users/audit/config.

- [ ] **Step 1: Write security tests**

Add tests proving VIEWER cannot call mutating NMS operations and OPERATOR can handle alerts but cannot manage users.

- [ ] **Step 2: Add method-level or route-level authorization**

Map:

- ADMIN: all.
- OPERATOR: alert action, SNMP poll, correlation, MAC analyze, VCT trigger, command publish.
- VIEWER: GET only.

- [ ] **Step 3: Add audit calls**

Add audit calls to alert actions, SNMP poll, correlation, MAC policy update, VCT trigger, DTU command publish, user updates.

- [ ] **Step 4: Verify**

Run backend security tests and full backend tests.

---

### Task 7: NMS Reports

**Files:**
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/ReportController.java`
- Modify: `frontend/src/pages/ReportCenterPage.vue`

- [ ] **Step 1: Add report rows**

Add report types:

- `nms-links`
- `nms-ports`
- `nms-mac-events`
- `nms-alert-lifecycle`
- `nms-vct`
- `nms-dtus`
- `nms-switches`

- [ ] **Step 2: Add drilldown**

Each report should drill into the underlying NMS table or view.

- [ ] **Step 3: Update frontend options**

Make report labels operator-facing and default to NMS reports.

- [ ] **Step 4: Verify export**

Run a backend test for one report export and `npm run build`.

---

### Task 8: README and Delivery Documentation

**Files:**
- Modify: `README.md`

- [ ] **Step 1: Update feature list**

Describe current product features without phase labels.

- [ ] **Step 2: Update deployment**

Include:

- frontend image build
- backend image build
- `.env` usage
- Docker Compose startup
- persistent volumes
- MQTT/SNMP configuration
- health checks
- logs and troubleshooting

- [ ] **Step 3: Verify commands**

Run:

```bash
cd backend && mvn -q test
cd ../frontend && npm run build
git diff --check
```

---

## Execution Order

1. Task 1 database model.
2. Task 2 health and audit.
3. Task 3 alert lifecycle.
4. Task 4 MAC monitoring.
5. Task 5 VCT detection.
6. Task 6 RBAC enforcement.
7. Task 7 reports.
8. Task 8 README.

Each task must leave the app buildable before moving to the next task.
