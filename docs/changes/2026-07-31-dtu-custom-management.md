# DTU监控大屏自定义 DTU 管理

- 日期：2026-07-31
- Issue：无
- Pull Request：无
- 状态：实施完成，待真实环境验收

## 背景与问题

【DTU监控大屏】已有监控、定向刷新和 7.14 主动发现，但没有可见的 DTU 台账维护入口。同时，人工创建的 DTU 与 7.14 发现响应同步的 DTU 共用 `dtu_controllers`，需要明确哪些记录允许编辑。

## 最终行为

- 大屏顶部新增“新增DTU”“编辑DTU”“删除DTU”，与 DTU 选择、刷新和发现处于同一操作区。
- Web/API 主动创建的记录标记为 `CUSTOM`，支持新增、更新名称/IP/租户/备注和删除；DTU 编码创建后不可修改。
- REGISTER 携带 `payload.discovery_request_id` 时，将对应 `customer_id + dtu_id` 单向标记为 `DISCOVERED`，并保存发现请求号和首次发现时间。
- 7.14 同步记录在页面展示来源标签，编辑、删除按钮禁用；直接调用更新或删除接口也返回 `409 Conflict`。
- 迁移前已有记录（包括默认 `DTU-001`）统一按 `CUSTOM` 迁移，因此仍可编辑。

## 影响范围

- 数据库：`V34__dtu_record_source.sql`
- MQTT 入站：`MqttMessageProcessor`、`MqttProtocolValidator`
- 后端 API：`OpsMonitorController`、`NmsDtuPortalController`
- 前端：`frontend/src/pages/OpsMonitorPage.vue`
- 测试：MQTT 注册、DTU CRUD 来源保护、监控列表和前端页面契约

## 数据库与兼容性

新增 `record_source`、`discovery_request_id`、`discovered_at` 三个字段；`record_source` 默认值为 `CUSTOM`，因此历史数据不需要人工回填。来源升级不可逆，普通 REGISTER 不会把 `DISCOVERED` 降级为 `CUSTOM`。

## 权限和操作结果

按钮仅对 `SUPER_ADMIN/ADMIN/OPERATOR` 显示，后端 CRUD 继续由 `@PreAuthorize` 校验。创建和更新会校验 `customer_id` 对应启用的 MQTT 配置；保存成功后回读真实 DTU 记录，删除前要求二次确认。

## 自动测试与人工验收

- 后端定向测试覆盖发现注册来源入库、自定义 DTU 更新、发现 DTU 更新/删除拒绝及监控列表来源字段。
- 前端契约测试覆盖真实 POST/PUT/DELETE 接口、按钮和只读判断。
- 待真实 DTU 验证 7.14 广播响应携带 `discovery_request_id`、页面来源标签和只读行为。

## 风险、回滚和后续事项

同一自定义 DTU 后续响应 7.14 发现广播时会转换为 `DISCOVERED` 并锁定台账编辑，这是为保护设备同步事实而确认的单向规则。回滚应用代码前需同时评估 V34 字段仍被新数据使用的情况，不应直接删除列。
