# ADR-024：服务中心生产指令查询与控制接口测试边界

## 状态

已接受。

## 背景

原“指令记录”只位于【系统 > 控制接口测试】下，既混合通用 CRUD/测试操作，也无法统一追溯系统向 DTU、交换机发起的真实运维动作。服务中心已有告警和工单入口，缺少生产指令查询，导致告警、工单和执行证据无法在同一运维闭环中查阅。

## 决定

- 新建【服务中心 > 指令管理】只读页面，模块导航顺序固定为“指令管理、告警管理、工单管理”。该页面不是把原测试指令页面移动到服务中心。
- 新页面汇总 `commands`、`mqtt_broadcast_operations`、`mqtt_discovery_requests` 和相关 `nms_operation_logs`，覆盖实际 DTU 下行、7.15 广播、7.14 发现、交换机 SNMP 发现/采集及 VCT 记录；查询只读，不新增任何控制旁路。
- DTU 和交换机位置按当前资产到机柜的关系查询；租户级广播和全量发现没有单台物理位置，必须明确不适用，不能推断。
- 交换机手动发现和采集补写 `SWITCH_SNMP_DISCOVER`、`SWITCH_SNMP_POLL` 审计，以形成可查询的真实操作证据；VCT 沿用既有审计。
- 【系统 > 控制接口测试】和其“测试指令记录”保留，专用于 7.10 协议联调；生产日常映射同步仍在机柜规划链路执行，不能把测试页当作生产入口。

## 影响

服务中心可从同一位置追溯 DTU/交换机指令、告警和工单闭环，而控制接口测试的测试能力与既有 API 兼容性保持不变。新增的是读模型和审计，不修改 MQTT 协议、指令下发语义或历史位置快照模型。

## 相关实现

- 前端：`frontend/src/pages/ServiceCommandPage.vue`、`frontend/src/layout/AdminLayout.vue`
- 后端：`ServiceCommandQueryController`、`ServiceCommandQueryService`、`NmsSwitchPortalController`
- 回归：[服务中心指令查询回归](../regression/service-center-command-query.md)
