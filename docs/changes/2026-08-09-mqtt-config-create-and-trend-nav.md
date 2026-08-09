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

### 第二个 400 根因修复（client_id 放行后暴露）

- 上一步把 client_id 唯一校验放行后，新增请求第一次走到 INSERT，立即撞上 V25 的部分唯一索引 `uk_mqtt_client_configs_single_default on (customer_type) where customer_type = 0`（全局只允许一条 `customer_type=0` 的“环境默认配置”）。根因是 `create()` 的 INSERT 硬编码 `customer_type = 0`，而启动时 `synchronizeEnvironmentConfig()` 同步出的默认配置已占用 `customer_type=0`。`integrityConflict()` 当时只识别 `single_active/client_id/customer_id`，不识别 `single_default`，于是落到通用 400「MQTT 客户端配置不满足约束」。
- 修复：`create()` 的 INSERT 把 `customer_type` 由 `0` 改为 `1`（手动新增即用户配置，环境默认才用 0）；`integrityConflict()` 新增 `single_default` 分支，映射为 409「环境默认配置已存在，不能重复创建默认类型配置」。
- `customer_id` 唯一约束保持不变：不同租户 ID 唯一，新增时沿用既有租户 ID 会撞 409「租户 ID 已存在」，留空（不绑定租户）则可新增。

## 影响范围

- 前端：`OpsMonitorPage.vue`、`components/CrudPage.vue`、`types/resource.ts`、`pages/resourceConfigs/phase2.ts`、`utils/deviceCatalog.test.ts`。
- 后端：`controller/SystemMqttConfigController.java` 及其测试。
- 文档：`features/system-management.md`、`regression/system-device-and-ota.md`、`TASK_BOARD.md`。

## 验证

- 后端 `mvn test`：278 项通过，其中 `SystemMqttConfigControllerTest` 9 项（新增/重写覆盖：请求 client_id 冲突 409、回退环境变量、INSERT 写入 `customer_type=1` 且默认不启用、`single_default` 约束映射为清晰 409）。
- 前端 `npm test`：95 项通过；`npx vue-tsc --noEmit`、`npm run build` 通过（仅保留现有大包体积告警）。
- `git diff --check` 通过；未新增 Flyway migration（不涉及 DB 结构变更，`customer_type` 唯一索引与客户端 ID 唯一索引本就存在）。
