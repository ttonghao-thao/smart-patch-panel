# 设备管理表格单行展示优化

- 日期：2026-08-18
- Issue：无
- Pull Request：无
- 状态：已实施

## 背景与问题

设备关系表在同一单元格中使用上下两行展示设备归属和型号状态，安装位置又在已包含 U 位的 `locationLabel` 下方重复渲染 `uRange`。操作项较多时也会折成两行，影响整表扫读。

## 最终行为

- DTU 行按“`device_id · customer_id`”单行展示；配线架子行仅显示自身设备ID，所属 DTU 由树形结构表达。
- 型号列只显示当前行设备型号，不再追加“配线架型号 · 型号已统一”第二行；“RS485 / 配线架”改为“配线架”，“资料”改为“配置”。
- 安装位置只渲染已包含 U 位的 `locationLabel`，删除关系表和交换机表中的重复 U 位。
- 设备关系、交换机和机柜位置主表统一使用固定表格布局、单行单元格和超长省略悬浮提示。操作列固定在右侧，并为最多三个操作预留不换行宽度。

## 影响范围

- 前端：`frontend/src/pages/DeviceManagePage.vue`、`frontend/src/utils/deviceManagement.test.ts`。
- 文档：设备管理功能说明、系统设备回归清单和任务板。
- 不影响 Backend API、数据库、MQTT 关系或组级配线架型号策略。

## 权限与结果

读权限和 `SUPER_ADMIN/ADMIN` 写权限不变；编辑、统一配线架型号、查看机柜和删除继续调用原有真实接口或路由。

## 验证

- `npm test -- --run`：16 个测试文件、122 项全部通过。
- `npm run build`：通过，包含 `vue-tsc --noEmit`；仅保留既有 VueUse PURE 注释和大 chunk 告警。
- `git diff --check`：通过。
- 真实浏览器的列宽、悬浮 tooltip 与窄屏滚动待部署环境验收。
