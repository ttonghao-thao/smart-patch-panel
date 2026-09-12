# Smart Patch Panel UI/UX Operations Workbench Design

## Goal

Turn the completed Smart Patch Panel feature set into a coherent operations console. The UI should support daily work: see risk quickly, search and locate resources, manage assets, trace links, handle alerts and work orders, and enter visualization views without thinking in Phase 1, Phase 2, and Phase 3 boundaries.

## Selected Direction

Use the operations workbench approach:

- Navigation is grouped by user workflow instead of project phase.
- The dashboard becomes a daily operations workbench, not only count cards.
- CRUD pages become denser and easier to scan.
- Alert, map, rack, link, and search pages receive clearer context and action affordances.
- The operations screen remains a presentation entry, while `/dashboard` becomes the management home.

## Navigation Model

The admin sidebar should use product domains:

- Workbench: 首页工作台, 快速查询, 告警中心, 运营大屏
- Resource Ledger: 楼栋, 楼层, 房间, 机柜, 设备, 端口, 信息点, 地图标注
- Link Operations: 链路, 静态链接, 智能跳线, 光缆纤芯, 链路追踪相关 pages
- Automation: 批量运维, DTU, 指令, SNMP 扫描, 设备模板
- Service Loop: 工单, 巡检
- Intelligence And Integration: 报表, 智能分析, 3D 机房, GIS 园区, 系统集成
- System: 用户管理

Existing route paths stay unchanged so old links keep working.

## Dashboard Workbench

The dashboard should provide:

- A risk strip with unhandled alerts, patch exceptions, abnormal ports, and pending commands.
- A capacity strip with buildings, racks, devices, ports, info points, and links.
- Quick actions for search, map, rack, alerts, work orders, reports, and screen.
- A two-column work area: operational health on the left, asset/link capacity on the right.

The dashboard should avoid marketing-style hero blocks. It should be dense, quiet, and work-focused.

## Generic CRUD Experience

All CRUD surfaces should keep Element Plus tables and dialogs, but improve:

- Sticky operation column.
- Compact toolbar with keyword search and clear actions.
- Empty state when no data exists.
- Tag rendering for status, severity, booleans, and common operational values.
- Dialogs that use wider responsive layouts and avoid cramped forms.
- Mobile fallback that lets toolbar controls wrap cleanly.

## High-Frequency Pages

Map page:

- Show selected floor, selected map, selected point, and point count.
- Make the point list scrollable and searchable-looking.
- Preserve flashing locator behavior from global search.

Rack page:

- Add occupancy indicators: total U, used U, free U, device count.
- Keep the 42U visualization readable.

Alert page:

- Add summary counts by status/severity at the top.
- Make action buttons easier to scan.

Global search:

- Show a clearer result card/table with location-oriented action text.

Operations screen:

- Keep existing dark large-screen style but improve chart colors, panel density, and resize behavior.

## Visual Language

Use a neutral operations palette:

- Background: cool light gray.
- Primary: clear blue for actions and selected navigation.
- Success: green.
- Warning: amber.
- Critical: red.
- Text: dark slate.

Avoid single-hue dominance and large decorative gradients. Cards remain at 8px radius or less.

## Verification

Run available checks:

- `git diff --check`
- `npm run build` when dependencies are installed
- Browser or screenshot verification when the frontend can run

If local dependencies are still missing, report the exact blocker and leave changes type-safe by inspection.
