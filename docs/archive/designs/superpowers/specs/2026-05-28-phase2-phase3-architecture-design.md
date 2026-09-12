# Smart Patch Panel Phase 2 + Phase 3 Architecture Design

## Goal

Define the shared architecture for the Phase 2 and Phase 3 roadmap before implementation. Phase 2 becomes the operational data foundation: imports, static links, dynamic patch events, DTU, commands, alerts, reports, device templates, quick search, and mock SNMP/IP-MAC scanning. Phase 3 builds on that data: operations screen, 3D rooms, GIS campus, optical fiber assets, work orders, inspections, intelligent analysis, and system integration.

## Current Phase 1 Review

Phase 1 is a usable baseline and should stay intact. It provides authentication, asset CRUD, maps, rack 2D, simple link tracing, Flyway, Redis readiness, and Docker deployment.

Before Phase 2 implementation, improve these extension points without breaking Phase 1:

- Keep the existing `links` table for simple graph tracing, but add Phase 2 static-link tables for product-grade full-chain links.
- Keep `info_points`, but add a profile/extension table for query attributes such as person name, phone, department, IP, and MAC.
- Keep the generic CRUD controller and frontend `CrudPage`, and extend the configuration model only when needed for query/export actions.
- Reorganize frontend navigation into groups: overview, base assets, link operations, smart patching, alerts/work orders, reports/analysis, visualization, and system integration.
- Keep `/api/dashboard/summary`, and add richer aggregation APIs instead of overloading the Phase 1 endpoint.

## Design Principles

- Do not edit the Phase 1 Flyway migration. Add `V2__phase2_schema.sql` and `V3__phase3_schema.sql`.
- Prefer additive schema changes: new tables first, nullable safe fields only when a table truly owns the data.
- Separate configured intent from observed reality:
  - Static links describe the planned/approved topology.
  - Dynamic events describe hardware or mock event observations.
  - Alerts describe exceptions generated from comparisons and rules.
- Use shared job tables for imports and exports so every module has templates, status, and failure details.
- Use shared alert and event models so dashboard, work orders, WebSocket, reports, and analysis use the same source.
- Hardware integrations should start with mock endpoints, but data contracts should match future real devices.

## Phase 2 Scope

Phase 2 adds operational maintenance capabilities while staying inside the management console.

### Phase 2 Data Ownership

#### Import, Export, And QR Jobs

Tables:

- `import_jobs`: one row per import attempt, with module, file name, status, totals, success count, failure count, operator, and timestamps.
- `import_failures`: row-level failure details, including row number, source payload, and error message.
- `export_jobs`: report/export task metadata, generated file URL, status, parameters, and operator.
- `qr_batch_jobs`: QR batch package metadata and download URL.

Representative APIs:

- `GET /api/imports/templates/{module}`
- `POST /api/imports/{module}`
- `GET /api/imports/jobs`
- `GET /api/imports/jobs/{id}/failures`
- `POST /api/exports/{module}`
- `GET /api/exports/jobs`
- `POST /api/qrcodes/batches`
- `GET /api/qrcodes/batches/{id}/download`

Modules using imports: information points, static links, devices, and future optical fiber data.

#### Information Point Search Profile

Tables:

- `info_point_profiles`: one-to-one extension for `info_points`, with `person_name`, `phone`, `department`, `ip_address`, `mac_address`, `employee_no`, and searchable text.

Representative APIs:

- `GET /api/search/global?keyword=...`
- `GET /api/info-points/{id}/profile`
- `PUT /api/info-points/{id}/profile`

Frontend behavior:

- Global search in the top bar.
- Search result opens the floor map and flashes the target point.

#### Static Link Management

Tables:

- `static_links`: planned link header, code, business status, start/end labels, owner department, and remark.
- `static_link_nodes`: ordered nodes in a complete route. Phase 2 node types include `INFO_POINT`, `IDF_PATCH_PORT`, `SWITCH_PATCH_PORT`, and `SWITCH_PORT`; Phase 3 adds `FIBER_CORE`.
- `static_link_segments`: physical segments between adjacent nodes, with cable code, medium, and status.

Representative APIs:

- `GET/POST/PUT/DELETE /api/static-links`
- `POST /api/static-links/import`
- `GET /api/static-links/{id}/trace`
- `GET /api/static-links/trace?infoPointId=...`

Trace output must support:

`信息点 -> 信息配线架端口 -> 交换机配线架端口 -> 交换机端口`

Phase 1 `links` can be optionally mirrored from static links for simple graph tracing, but static links become the authoritative Phase 2 planned topology.

#### Dynamic Links And Smart Patching

Tables:

- `dynamic_link_events`: raw event stream, event type, source/target ports, DTU, rack, payload, event time, and processing status.
- `dynamic_links`: current observed patching state derived from events.
- `link_comparisons`: comparison between static planned links and observed dynamic links, including result type `MATCHED`, `ILLEGAL_CONNECT`, `ILLEGAL_DISCONNECT`, `MISSING_CONNECT`, `UNKNOWN`.

Representative APIs:

- `GET /api/dynamic-events`
- `POST /api/dynamic-events/mock`
- `GET /api/dynamic-links`
- `GET /api/link-comparisons`
- `POST /api/link-comparisons/rebuild`

Mock event behavior:

- `CONNECT` creates or updates observed dynamic link state.
- `DISCONNECT` marks observed link as disconnected.
- If no matching static link exists, create an illegal connection alert.
- If a static link is expected but dynamic state is missing, create an illegal disconnect or missing connection alert.

#### DTU Management

Tables:

- `dtu_controllers`: DTU identity, IP, serial number, firmware version, online status, heartbeat time, and alarm status.
- `dtu_bindings`: binding between DTU, rack, device, and smart patch panel.
- `dtu_heartbeats`: heartbeat history.

Representative APIs:

- `GET/POST/PUT/DELETE /api/dtus`
- `GET/POST/DELETE /api/dtu-bindings`
- `POST /api/dtus/{id}/heartbeat`
- `GET /api/dtus/{id}/alarms`

#### Command Management

Tables:

- `commands`: command type, target type/id, payload, status `pending/running/success/failed`, result message, issued by, and timestamps.
- `command_logs`: state changes and device responses.

Representative APIs:

- `GET/POST /api/commands`
- `POST /api/commands/{id}/run`
- `POST /api/commands/{id}/cancel`
- `GET /api/commands/export`

Command types:

- `CONNECT`
- `DISCONNECT`
- `SYNC_STATUS`
- `SCAN_PORTS`

#### Alert Center

Tables:

- `alerts`: common alert header with type, severity, source, status, title, content, first/last seen time, and handler.
- `alert_events`: alert lifecycle log.

Alert types:

- Patch connect/disconnect.
- Illegal patching.
- DTU alarm.
- Patch panel offline.
- Port fault.
- Device offline.

Representative APIs:

- `GET /api/alerts`
- `POST /api/alerts/{id}/ack`
- `POST /api/alerts/{id}/ignore`
- `POST /api/alerts/{id}/resolve`
- `GET /api/alerts/export`
- `GET /api/alerts/summary`
- WebSocket topic: `/topic/alerts`

Frontend behavior:

- Top-bar alert icon shows unhandled count.
- Alert list supports acknowledge, ignore, resolve, export, and detail view.
- WebSocket pushes new alerts to the icon and list.

#### Report Center

Tables:

- `report_snapshots`: optional persisted report result metadata for scheduled or exported reports.

Representative APIs:

- `GET /api/reports/info-point-usage`
- `GET /api/reports/patch-port-usage`
- `GET /api/reports/department-info-points`
- `GET /api/reports/commands`
- `GET /api/reports/port-alerts`
- `GET /api/reports/links`
- `GET /api/reports/assets`
- `GET /api/reports/devices`
- `GET /api/reports/{type}/export`

Frontend behavior:

- Every report has a table view, chart view, and Excel export.
- Use ECharts for chart view once the dependency is introduced.

#### Device Template Management

Tables:

- `device_brands`: brand master data.
- `device_models`: model master data, brand relation, device category, dimensions, and panel image.
- `device_model_ports`: generated template ports with port name, type, order, and coordinate.

Safe Phase 2 extension:

- Add nullable `model_id` to `devices` in `V2__phase2_schema.sql`, or use a separate `device_template_bindings` table if avoiding changes to existing tables entirely.

Representative APIs:

- `GET/POST/PUT/DELETE /api/device-brands`
- `GET/POST/PUT/DELETE /api/device-models`
- `GET/POST/PUT/DELETE /api/device-model-ports`
- `POST /api/device-models/{id}/generate-ports`
- `POST /api/devices/{id}/apply-template`

#### SNMP / IP-MAC Scan

Tables:

- `snmp_profiles`: SNMP version, community or auth fields, target range, and status.
- `scan_jobs`: scan type, target range, status, totals, and timestamps.
- `scan_results`: discovered IP, MAC, port, device, hostname, VLAN, and source job.

Representative APIs:

- `GET/POST/PUT/DELETE /api/snmp-profiles`
- `POST /api/scan-jobs/ping`
- `POST /api/scan-jobs/arp`
- `POST /api/scan-jobs/mac-table`
- `POST /api/scan-jobs/mock`
- `GET /api/scan-jobs`
- `GET /api/scan-jobs/{id}/results`

Phase 2 scan implementation can be mock-first. Results still persist to `scan_results` so quick search and reports work.

### Phase 2 Frontend Pages

New menu groups:

- 批量运维: import/export jobs, QR batches.
- 链路运维: static links, static trace, dynamic events, dynamic links, link comparison.
- 智能配线: DTU management, command management.
- 告警中心: alerts and alert detail.
- 报表中心: report list with table/chart/export.
- 模板与扫描: device brands, device models, model port coordinates, SNMP profiles, scan jobs.

## Phase 3 Scope

Phase 3 adds operational visualization, field workflow, analytics, and integrations. It should use Phase 2 data instead of inventing parallel structures.

### Phase 3 Data Ownership

#### Operations Screen

Tables:

- `screen_configs`: screen layout and widget preferences.

Representative APIs:

- `GET /api/screen/overview`
- `GET/PUT /api/screen/config`

Data source:

- Phase 1 assets.
- Phase 2 alerts, DTU, static links, dynamic links, reports, commands, and scan results.

Frontend behavior:

- Login can route to either management console or operations screen.
- Center cube entry opens backend management.
- ECharts widgets show buildings, information points, ports, devices, links, alerts, DTU, and assets.
- Fullscreen mode.

#### 3D Room Visualization

Tables:

- `room_layouts`: room canvas/3D metadata.
- `rack_layouts`: rack position, rotation, dimensions, and visual status override.

Representative APIs:

- `GET/POST/PUT/DELETE /api/room-layouts`
- `GET /api/rooms/{id}/three-scene`

Frontend behavior:

- Use Three.js.
- Show racks as models or cuboids.
- Rack color is derived from rack status and alert state.
- Alert racks blink.
- Click rack for details.
- Double-click rack to open Phase 1 2D rack page.

#### GIS Campus

Tables:

- `campuses`: campus metadata and map provider settings.
- `building_geo`: building coordinates and geometry.
- `ducts`: manhole/duct markers and attributes.
- `cable_paths`: path geometry for optical cables or cross-building routes.

Representative APIs:

- `GET/POST/PUT/DELETE /api/campuses`
- `GET/POST/PUT/DELETE /api/building-geo`
- `GET/POST/PUT/DELETE /api/ducts`
- `GET/POST/PUT/DELETE /api/cable-paths`
- `GET /api/gis/overview`

Frontend behavior:

- Use Leaflet or MapLibre GL.
- Show campus map, buildings, ducts, optical cable paths, and cross-building links.
- Click building to enter the floor map.

#### Optical Cable And Fiber Cores

Tables:

- `optical_cables`: cable asset, start/end building, path, capacity, and status.
- `fiber_cores`: fiber core number, status, optical cable, and remark.
- `fiber_core_bindings`: relation between static/cross-building links and fiber cores.

Representative APIs:

- `GET/POST/PUT/DELETE /api/optical-cables`
- `GET/POST/PUT/DELETE /api/fiber-cores`
- `POST /api/fiber-core-bindings`
- `DELETE /api/fiber-core-bindings/{id}`

Integration:

- Static link nodes may include `FIBER_CORE`.
- Cross-building links should bind to `fiber_core_bindings`.

#### Work Orders

Tables:

- `work_orders`: ticket header, source alert, priority, assignee, status, SLA fields, and close result.
- `work_order_logs`: operation history, comments, attachments, and status changes.

Representative APIs:

- `GET/POST/PUT /api/work-orders`
- `POST /api/alerts/{id}/to-work-order`
- `POST /api/work-orders/{id}/assign`
- `POST /api/work-orders/{id}/process`
- `POST /api/work-orders/{id}/close`
- `GET /api/work-orders/{id}/logs`

#### Inspection

Tables:

- `inspection_tasks`: inspection plan and assigned person.
- `inspection_records`: check-in record, QR target, result, and notes.
- `inspection_exceptions`: abnormal item details and work order relation.

Representative APIs:

- `GET/POST/PUT/DELETE /api/inspection-tasks`
- `POST /api/inspection-records`
- `POST /api/inspection-exceptions/{id}/to-work-order`
- `GET /api/inspection-records`

Frontend behavior:

- QR scan result opens the matching asset or inspection target.
- Inspection abnormal result can create a work order.

#### Intelligent Analysis

Tables:

- `analysis_snapshots`: daily or hourly metric snapshots.
- `capacity_suggestions`: generated expansion suggestions and status.

Representative APIs:

- `GET /api/analysis/info-point-trend`
- `GET /api/analysis/port-usage-trend`
- `GET /api/analysis/rack-u-usage-trend`
- `GET /api/analysis/dtu-offline`
- `GET /api/analysis/alert-top`
- `GET /api/analysis/department-resources`
- `GET /api/analysis/capacity-suggestions`
- `POST /api/analysis/rebuild-snapshots`

Suggestion rules:

- Port utilization above threshold creates expansion suggestion.
- Rack U utilization above threshold creates capacity suggestion.
- Repeated DTU offline creates maintenance suggestion.
- Department resource growth trend creates allocation suggestion.

#### System Integration

Tables:

- `webhook_configs`: endpoint, secret, enabled flag, event types, and retry policy.
- `webhook_deliveries`: delivery history, response code, response body, retry count, and status.
- `integration_configs`: reserved CMDB, ITSM, and LDAP configuration records.

Representative APIs:

- `GET/POST/PUT/DELETE /api/webhooks`
- `POST /api/webhooks/{id}/test`
- `GET /api/webhook-deliveries`
- `GET/POST/PUT/DELETE /api/integration-configs`

Integration events:

- New alert.
- Alert resolved.
- Work order created.
- Work order closed.
- DTU offline.
- Illegal patch event.

## Shared Aggregation APIs

These APIs should serve multiple pages and avoid duplicated frontend computation.

- `GET /api/dashboard/summary`: keep Phase 1 basic summary.
- `GET /api/dashboard/phase2-summary`: unhandled alerts, DTU online rate, abnormal ports, patch exceptions, import failures, pending commands.
- `GET /api/search/global`: global quick search across information points, profiles, ports, devices, links, and scan results.
- `GET /api/topology/static-links/{id}`: full static route and segments.
- `GET /api/topology/compare`: planned vs observed link comparison.
- `GET /api/screen/overview`: Phase 3 operations screen.
- `GET /api/gis/overview`: campus map aggregate.
- `GET /api/rooms/{id}/three-scene`: 3D room aggregate.
- `GET /api/analysis/overview`: common analysis summary for cards and charts.

## Dashboard Evolution

Phase 1 dashboard remains asset totals.

Phase 2 dashboard adds:

- Unhandled alerts.
- DTU online rate.
- Abnormal ports.
- Patch exceptions.
- Pending/running commands.
- Recent illegal patch events.

Phase 3 operations screen adds:

- Large-screen visual widgets.
- Asset, alert, DTU, link, and fiber summary.
- Trend charts and top lists.
- Fullscreen display.
- Entry point into backend management.

## Frontend Dependency Plan

Phase 2:

- Add ECharts for reports and dashboard charts.
- Add XLSX generation/parsing library for Excel templates, import previews, and exports.
- Add QR generation/ZIP library for QR batch download.
- Add STOMP or native WebSocket client for alert push.

Phase 3:

- Add Three.js for 3D room.
- Add Leaflet or MapLibre GL for GIS campus.

Selection:

- Use ECharts for all charts across reports, analysis, and operations screen.
- Use Three.js for rack/room 3D.
- Use Leaflet if offline/simple GIS is enough; use MapLibre GL if vector tiles and richer styling are required.

## Implementation Order

### Preparation

1. Add grouped frontend navigation.
2. Add shared backend response helpers for import/export and dashboard aggregation.
3. Add frontend pages that can consume `CrudConfig` plus custom actions.

### Phase 2 Sequence

1. Add `V2__phase2_schema.sql`.
2. Add import/export/QR job model and APIs.
3. Add information point profile and global search.
4. Add static links and full-chain tracing.
5. Add dynamic events, dynamic links, comparison, and mock-event API.
6. Add DTU management and heartbeat API.
7. Add command management.
8. Add alert center and WebSocket push.
9. Add report center.
10. Add device template management.
11. Add SNMP/IP-MAC mock scan persistence.
12. Update Phase 2 dashboard cards and README.

### Phase 3 Sequence

1. Add `V3__phase3_schema.sql`.
2. Add operations screen aggregation API and page.
3. Add 3D room scene API and Three.js page.
4. Add GIS schema, API, and campus page.
5. Add optical cable/fiber core management and link binding.
6. Add work orders and alert-to-work-order flow.
7. Add inspection tasks, scan records, and exception-to-work-order flow.
8. Add intelligent analysis snapshots and suggestion APIs.
9. Add webhook and integration configuration.
10. Update README with Phase 3 startup, mock data, and verification flows.

## Migration Boundaries

`V2__phase2_schema.sql` owns:

- Import/export/QR jobs.
- Info point profiles.
- Static links, nodes, and segments.
- Dynamic events, dynamic links, and comparisons.
- DTU controllers, bindings, and heartbeats.
- Commands and command logs.
- Alerts and alert events.
- Report snapshots.
- Device brands, models, and model ports.
- SNMP profiles, scan jobs, and scan results.

`V3__phase3_schema.sql` owns:

- Screen configs.
- Room and rack layouts.
- Campus/GIS, building geo, ducts, and cable paths.
- Optical cables, fiber cores, and fiber core bindings.
- Work orders and work order logs.
- Inspection tasks, records, and exceptions.
- Analysis snapshots and capacity suggestions.
- Webhook configs, webhook deliveries, and integration configs.

Safe extension fields:

- Phase 2 may add nullable `model_id` to `devices`.
- Phase 3 may add nullable geo/display metadata only if a separate table creates avoidable duplication. Prefer separate layout/geo tables first.

## Risks And Mitigations

- Risk: too many CRUD pages make the product hard to navigate.
  - Mitigation: grouped menus, module landing pages, and shared table/action patterns.
- Risk: static link and dynamic event logic diverge.
  - Mitigation: central topology service owns trace and comparison logic.
- Risk: mock hardware events do not match real hardware contracts when devices are connected.
  - Mitigation: store raw payload JSON and use stable normalized fields.
- Risk: report and analysis endpoints duplicate SQL.
  - Mitigation: reports use shared aggregation services and analysis snapshots.
- Risk: 3D/GIS pages become decorative instead of operational.
  - Mitigation: every visual object links back to an asset, alert, work order, or map page.

## Acceptance Criteria

Phase 2 acceptance:

- All required Phase 2 pages and menus exist.
- All Phase 2 modules have RESTful APIs.
- Import modules provide templates and failure details.
- Static link tracing shows full planned route.
- Mock dynamic events can produce comparisons and alerts.
- Alert center supports acknowledge, ignore, resolve, export, and WebSocket push.
- Dashboard includes unhandled alerts, DTU online rate, abnormal ports, and patch exceptions.
- README explains Phase 2 startup and mock/test flows.

Phase 3 acceptance:

- Operations screen is available after login and supports fullscreen display.
- 3D room page renders racks, status colors, blinking alerts, click details, and double-click 2D rack navigation.
- GIS page renders campus markers, ducts, cable paths, and building-to-floor navigation.
- Optical fiber assets bind to cross-building links.
- Alerts and inspection exceptions can create work orders.
- Inspection records support QR-based asset lookup.
- Intelligent analysis uses Phase 2 data to show trends and suggestions.
- Webhook configuration and delivery history exist.
- README explains Phase 3 startup, mock data, and verification flows.
