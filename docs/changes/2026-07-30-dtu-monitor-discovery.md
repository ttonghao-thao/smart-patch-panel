# DTU监控大屏主动发现入口

- 日期：2026-07-30
- Issue：无
- Pull Request：无
- 状态：实施完成，待真实 DTU 验收

## 背景与问题

核心协议 7.14 规定平台在首次部署、DTU 更换或心跳异常排查时主动发布 DTU 发现广播。后端已有 `/api/mqtt/broadcast/discover` 和标准 MQTT 广播实现，但当前可见的【DTU监控大屏】没有主动触发入口。

编码前确认原“刷新”属于协议 7.10 的定向控制链路：它只针对当前选中 DTU，分别下发 `QUERY_DTU_STATUS(target=dtu)` 和 `QUERY_ENV_SENSOR(target=all)`，不承担发现未知 DTU 的职责。

## 最终行为

- 【工作台 > DTU监控大屏】顶部“刷新”旁新增“DTU发现”按钮。
- “刷新”保持原行为，向当前选中的 `customer_id + dtu_id` 发布两条 7.10 控制指令并显示真实命令号。
- “DTU发现”读取当前启用 MQTT 配置的 `customer_id`，调用 `/api/mqtt/broadcast/discover` 发布 7.14 广播并显示真实 `msgId`。
- 当前选中 DTU 的租户仍处于启用配置时优先使用该租户；没有任何已登记 DTU 时使用启用配置中的租户，支持首次部署发现。
- 发布后等待协议规定的 `[0, 3000]` 毫秒随机响应窗口，再自动刷新 DTU 列表与当前监控数据。

## 反复修改点与原因

发现广播不能依赖当前选中 DTU 的身份，否则首次部署时列表为空便无法触发。最终将可用租户来源确定为系统 MQTT 配置，并仅在选中 DTU 的租户属于启用集合时优先使用它。

## 影响范围

- 前端：`frontend/src/pages/OpsMonitorPage.vue`
- 测试：`frontend/src/utils/opsMonitor.test.ts`
- 当前功能与验收：`docs/features/dtu-monitoring-and-ota.md`、`docs/regression/system-device-and-ota.md`
- 入口说明：`README.md`、`docs/TASK_BOARD.md`

## 数据库与兼容性

不修改数据库结构，不新增 MQTT Topic 或协议字段。沿用现有 `/api/system/mqtt-configs` 查询和 `/api/mqtt/broadcast/discover` 发布接口。

## 权限和操作结果

- 按钮只对 `SUPER_ADMIN/ADMIN/OPERATOR` 显示；广播接口继续由后端 `@PreAuthorize` 校验 `ADMIN/OPERATOR`，`SUPER_ADMIN` 继承两者权限。
- 缺少启用 MQTT 配置或 `customer_id` 时不发送广播，页面提示先完成系统配置。
- HTTP 成功只表示广播已发布，不表示所有 DTU 已完成注册；最终设备状态由 DTU 的 `REGISTER` 和后续心跳更新。

## 自动测试与人工验收

- `npm test -- --run src/utils/opsMonitor.test.ts`：5 项通过。
- `npx vue-tsc --noEmit`：通过。
- 待部署后使用真实 DTU 验证广播订阅、0~3 秒随机响应、REGISTER 入库和设备列表自动回读。

## 风险、回滚和后续事项

当前发现接口返回发布结果但不统计本次 `request_id` 的响应数量，因此自动刷新只能展示已在等待窗口内完成注册的设备；网络延迟更长的设备会在后续页面刷新时出现。
