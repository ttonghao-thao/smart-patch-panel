# MQTT 配置新增修复与趋势导航去文字

- 日期：2026-08-09
- Issue：无
- Pull Request：无（已直接同步至 `main`）
- 状态：已合并至 `main`，待新环境部署验收

## 背景与目标

两个独立优化：

1. DTU 监控大屏指标趋势的前进/后退按钮显示「后退」「前进」文字，与精简风格不符。
2. 系统配置 → 新增 MQTT 客户端配置返回 409，无法新增第二条配置。

## 本地计划记录收敛

本次已将本机未跟踪计划文件
`.zcode/plans/plan-sess_5c3473e4-be9b-499e-a0db-b09a4b477306.md`
中的编码调查和验证意图收敛到本正式变更记录及任务板。该计划记录的是最初修复方案，曾拟定“新增时允许填写独立 `client_id`，且不新增 Flyway migration”。

该方案在后续编码和约束复核后已被替代：当前有效实现以本文“第三个根因修复”为准，即 `client_id` 始终取 `APP_MQTT_CLIENT_ID`、页面不可编辑，新增不同 Broker 通过 V44 的 `(lower(client_id), broker_uri)` 联合唯一约束实现。不得依据本地计划文件恢复已废弃的中间行为。

## 阶段性收尾约束（已实施）

部署目标为全新的零数据环境，不需要设计或执行旧数据库的数据迁移。数据库基线已改为 `db/final-schema/V1__final_schema.sql` 的一次性最终 Schema 创建，运行时不再执行 V1～V44 的历史演进链；业务资产和 MQTT 配置继续按当前规则由用户、真实 MQTT REGISTER 和启动环境同步生成，不恢复任何示例资产或历史种子数据。实现、验证和后续追加规则见 [最终数据库基线](2026-08-09-final-database-schema-baseline.md)。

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

### 第三个根因修复：同一 client_id 配多个 Broker（模型对齐）

- 前两步的修复方向（让用户为每条配置录入独立 client_id）与业务模型不符。本项目核心是 **client_id 全局唯一（本系统只有一个，来自 `APP_MQTT_CLIENT_ID`），同一 client_id 可配置多个 Broker URI**，每个 Broker 一组用户/密码/根Topic/租户ID；client_id、broker_uri、root_topic 必填，其余可空。
- 数据库 V44 migration：
  - 删除 `uk_mqtt_client_configs_client_id_ci`（client_id 全局唯一）与 `uk_mqtt_client_configs_customer_id`（customer_id 全局唯一）。
  - 新建 `uk_mqtt_client_configs_client_id_broker on (lower(client_id), broker_uri)` —— 同一客户端身份下 Broker 不重复。
  - `single_active`(V37)、`single_default`(V25)、`chk_customer_type`、`chk_connection_status` 全部保留。
- 后端 `SystemMqttConfigController.create()`：client_id 恒取自环境变量，**忽略请求体中的 client_id**；删除 `assertUniqueClientId`/`assertUniqueCustomerId`，新增 `assertUniqueBroker(clientId, brokerUri, excludedId)` 按 `(lower(client_id), broker_uri)` 校验；`update()` 同样改用 `assertUniqueBroker`；`integrityConflict()` 把 `client_id_broker` 冲突映射为 409「该 Broker URI 已存在相同客户端 ID 的配置」。
- 后端 `MqttClientConfigService.synchronizeEnvironmentConfig()`：匹配现有行的条件从 `config_name='默认 MQTT 客户端' or lower(client_id)=? or customer_id=?` 收窄为 `config_name='默认 MQTT 客户端' or (lower(client_id)=? and broker_uri=?)`，避免同一 client_id 配多个 broker 后误把别的 broker 行当作默认配置覆盖。
- 前端 `phase2.ts` mqttConfigs：client_id 字段由 `readonlyOnEdit` 改回 `readonly: true`（新增与编辑均只读，恒显 env 值）；表格保留 client_id 列。broker_uri 必填、新增/编辑可改。

## 影响范围

- 数据库：新增 `V44__mqtt_config_broker_uniqueness.sql`。
- 前端：`OpsMonitorPage.vue`、`components/CrudPage.vue`、`types/resource.ts`、`pages/resourceConfigs/phase2.ts`、`utils/deviceCatalog.test.ts`。
- 后端：`controller/SystemMqttConfigController.java`、`mqtt/MqttClientConfigService.java` 及其测试。
- 文档：`features/system-management.md`、`regression/system-device-and-ota.md`、`TASK_BOARD.md`、`DECISIONS.md`。

## 验证

- 后端 `mvn test`：279 项通过，其中 `SystemMqttConfigControllerTest` 10 项（client_id 恒 env 且忽略请求值、同 client_id+同 broker 撞 409、同 client_id+不同 broker 成功、`single_default` 与 `client_id_broker` 约束映射为清晰 409）；`MqttClientConfigServiceTest` 6 项（启动匹配条件按 client_id+broker_uri）。
- 前端 `npm test`：95 项通过；`npx vue-tsc --noEmit`、`npm run build` 通过（仅保留现有大包体积告警）。
- `git diff --check` 通过；Flyway V1-V44 版本唯一。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
