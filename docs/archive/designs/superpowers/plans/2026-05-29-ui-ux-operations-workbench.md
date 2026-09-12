# UI/UX Operations Workbench Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the completed Smart Patch Panel frontend feel like a coherent daily operations console.

**Architecture:** Preserve existing route paths and backend APIs. Improve the admin layout navigation, dashboard workbench, generic CRUD component, and high-frequency operational pages using the existing Vue 3, Element Plus, Pinia, and router structure.

**Tech Stack:** Vue 3, TypeScript, Element Plus, Pinia, Vue Router, ECharts, Three.js, Leaflet, CSS.

---

### Task 1: Workflow Navigation And Shell

**Files:**
- Modify: `frontend/src/layout/AdminLayout.vue`
- Modify: `frontend/src/styles/app.css`

- [ ] **Step 1: Regroup menu items by workflow**

Replace phase group titles with Workbench, Resource Ledger, Link Operations, Automation, Service Loop, Intelligence And Integration, and System.

- [ ] **Step 2: Add a compact topbar search affordance**

Add a global search button or input that navigates to `/phase2/search` with consistent styling.

- [ ] **Step 3: Improve responsive shell behavior**

Keep the sidebar usable on narrow screens and let topbar controls wrap without overlapping.

### Task 2: Dashboard Workbench

**Files:**
- Modify: `frontend/src/pages/DashboardPage.vue`
- Modify: `frontend/src/styles/app.css`

- [ ] **Step 1: Build risk and capacity strips**

Show alert, patch, port, and command risk cards first. Then show asset capacity cards.

- [ ] **Step 2: Add quick actions**

Add action buttons for quick search, maps, racks, alerts, work orders, reports, and operations screen.

- [ ] **Step 3: Replace low-signal progress panels**

Use operational summary panels that explain current risks and capacity at a glance.

### Task 3: Generic CRUD Polish

**Files:**
- Modify: `frontend/src/components/CrudPage.vue`
- Modify: `frontend/src/styles/app.css`

- [ ] **Step 1: Improve toolbar density**

Use a compact toolbar layout with search, refresh, and create actions that wrap cleanly.

- [ ] **Step 2: Add value tags**

Render booleans, status, severity, and result values as Element Plus tags.

- [ ] **Step 3: Add empty state and responsive dialog**

Use `el-empty` inside the table empty slot and make the dialog wider on desktop but safe on mobile.

### Task 4: High-Frequency Pages

**Files:**
- Modify: `frontend/src/pages/MapEditorPage.vue`
- Modify: `frontend/src/pages/RackPage.vue`
- Modify: `frontend/src/pages/AlertCenterPage.vue`
- Modify: `frontend/src/pages/GlobalSearchPage.vue`
- Modify: `frontend/src/styles/app.css`

- [ ] **Step 1: Improve map context**

Show selected floor/map/point and count metadata above the map. Keep locator pulse.

- [ ] **Step 2: Add rack occupancy metrics**

Compute used U, free U, total U, and device count from current rack devices.

- [ ] **Step 3: Add alert summary strip**

Show unhandled, critical, warning, and resolved/handled counts above the alert table.

- [ ] **Step 4: Improve search results**

Make the search page clearer about location actions and empty states.

### Task 5: Visual Consistency

**Files:**
- Modify: `frontend/src/styles/app.css`

- [ ] **Step 1: Normalize page sections**

Use consistent borders, spacing, heading sizes, table density, and action groups.

- [ ] **Step 2: Keep visualization pages polished**

Ensure 3D, GIS, map, rack, dashboard, and screen elements do not overlap on narrow widths.

### Task 6: Verification

**Files:**
- No source changes unless verification reveals a defect.

- [ ] **Step 1: Run whitespace check**

Run: `git diff --check`

- [ ] **Step 2: Run frontend build if dependencies exist**

Run: `cd frontend && npm run build`

- [ ] **Step 3: Report blockers**

If `node_modules` is still missing, report the exact `vue-tsc` blocker.
