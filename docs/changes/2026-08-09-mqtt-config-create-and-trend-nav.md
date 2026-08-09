# MQTT 配置新增修复与趋势导航去文字

- 日期：2026-08-09
- Issue：无
- Pull Request：待补充
- 状态：实施完成，待部署验收

## 背景与目标

两个独立优化：

1. DTU 监控大屏指标趋势的前进/后退按钮显示「后退」「前进」文字，与精简风格不符。
2. 系统配置 → 新增 MQTT 客户端配置返回 409，无法新增第二条配置。

## 409 根因

`SystemMqttConfigController.create()` 恒将客户端 ID 取自环境变量 `APP_MQTT_CLIENT_ID`，叠加：

- 应用层 `assertUniqueClientId(clientId, null)` 全表唯一校验；
- 数据库唯一索引 `uk_mqtt_client_configs_client_id_ci on mqtt_client_configs (lower(client_id))`（V30）。

而后端启动时 `MqttClientConfigService.synchronizeEnvironmentConfig()` 必然写入/更新一行使用该环境客户端 ID 的默认配置，于是任何新增都因客户端 ID 重复命中 409「客户端 ID 已存在」。换言之：只要已有一条配置就无法新增第二条，与 V37「同时只能启用一条运行配置」的模型相矛盾（后者只约束 `enabled = true`，允许多条停用配置共存）。

## 最终行为

### 趋势导航去文字

- `OpsMonitorPage.vue` 的前进/后退按钮去掉「后退」「前进」正文文字，只保留箭头图标，并补充 `title`/`aria-label` 文字提示。
- 时间窗口标签与「回到最新」按钮保留。

### MQTT 新增修复

- 后端 `create()` 采纳请求中的 `client_id`（请求为空时回退环境变量），唯一性按请求值校验；`MqttConfigRequest.clientId` 增加 `@Size(max = 128)`。
- `defaults()` 的 `enabled` 由 `true` 改为 `false`：新增的是备用/待启用配置，默认不启用，不应自动顶掉当前活动配置。
- 「同时只能启用一条运行配置」继续由数据库部分唯一索引 `uk_mqtt_client_configs_single_active`（V37，仅约束 `enabled = true`）与应用层 `deactivateOtherConfigs` 双重保障，行为不变。
- 前端通用 CRUD 组件新增字段级 `readonlyOnEdit`（新增可编辑、编辑只读）能力；MQTT 客户端 ID 字段由 `readonly: true` 改为 `readonlyOnEdit: true`，新增表单默认「是否启用」关闭。

## 影响范围

- 前端：`OpsMonitorPage.vue`、`components/CrudPage.vue`、`types/resource.ts`、`pages/resourceConfigs/phase2.ts`、`utils/deviceCatalog.test.ts`。
- 后端：`controller/SystemMqttConfigController.java` 及其测试。
- 文档：`features/system-management.md`、`regression/system-device-and-ota.md`、`TASK_BOARD.md`。

## 验证

- 后端 `mvn test`：277 项通过，其中 `SystemMqttConfigControllerTest` 8 项（新增/重写 3 条覆盖请求 client_id、回退环境变量、默认不启用；原冲突用例改为按请求值校验冲突）。
- 前端 `npm test`：95 项通过；`npx vue-tsc --noEmit`、`npm run build` 通过（仅保留现有大包体积告警）。
- `git diff --check` 通过；未新增 Flyway migration（不涉及 DB 结构变更，客户端 ID 唯一索引本就存在）。
