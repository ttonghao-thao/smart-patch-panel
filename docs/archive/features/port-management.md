# 端口管理

## 范围与入口

入口为【资源台账 > 端口管理】。页面按具体设备实例显示配线架和交换机的前面板端口，不是设备型号模板编辑器。

【系统 > 设备端口管理】继续维护 `device_model_ports` 的端口识别位置、名称、顺序和指示灯坐标；型号保存后由既有同步服务生成或对齐具体设备的 `ports`，两类页面不能互相替代。

## 用户与权限

所有已登录用户可读取实例端口、规划关系、联合核验证据、原始遥测、事件和端口级告警。页面不提供端口或关系写操作，`/api/ports` 的新增、编辑和删除均由后端拒绝。

LED 定位沿用控制接口权限，只有 `SUPER_ADMIN/ADMIN/OPERATOR` 可见并可调用，当前正式账号模型实际只创建 `SUPER_ADMIN/ADMIN`。前端按钮控制与后端 `@PreAuthorize`、真实端口归属和在线校验同时生效。

## 业务对象和字段

- 设备实例：设备ID、设备类型、设备型号、机柜/U位和运行状态。
- 型号位置：`model_port_id`、端口行列和端口顺序，只用于前面板定位。
- 配线架端口：端口号、名称、信息点、规划交换机端口、MQTT 状态、jumper UID、DTU/Panel 归属。
- 交换机端口：端口号、名称、规划配线架端口、SNMP admin/oper、采集时间。
- 关系：`planned_port_links` 保存期望的交换机端口与配线架端口；`planned_link_verifications` 保存 RFID + SNMP 联合核验结果，不展示或推导精确实际对端。

## 当前规则

- 位置筛选为“楼栋 → 楼层 → 配线间 → 机柜”，设备筛选为“设备类型 → 设备型号”；没有模板筛选。
- 关键词匹配设备ID、端口号/名称、信息点及规划对端。
- 页面使用固定高度的主从布局：左侧设备导航支持设备搜索、配线架/交换机分类、层级折叠和独立滚动，右侧只渲染当前设备的完整端口矩阵。配线架按真实活动 `dtu_panels → dtu_controllers` 归属分组；交换机固定按机柜分组，不提供按 DTU 切换。未绑定配线架进入“未归属有效 DTU”，未上架交换机进入“未上架交换机”。“全部”先按设备类型分层，再使用各自分组。即使同一筛选范围内有 20 个配线架和 20 个交换机，页面主体也不会按设备数量持续变长。
- 导航搜索覆盖设备ID、型号、位置、配线架 DTU 归属和交换机规划关联 DTU，并自动展开命中祖先；交换机叶子的“规划关联”只来源于有效规划链路、活动配线架绑定和未归档 DTU，是辅助定位摘要，不表示交换机归属，也不表示已确认实际链路。一台交换机可显示多个规划关联 DTU。
- 当前设备写入 URL 的 `deviceId` 查询参数；筛选后设备仍存在时保留选择，不存在时选择结果中的第一台设备。
- `CORRECT/核验通过` 表示规划配线架端口的 RFID 为新鲜 `CONNECTED+UID`，且规划交换机端口的新鲜 SNMP `operStatus=UP`；`PENDING` 表示新建/移动后正在核验；`IDLE` 表示端口无规划；`ERROR` 表示配线架物理断开或交换机管理关闭；`UNKNOWN` 表示设备离线、证据缺失/过期/未绑定或 `operStatus=DOWN`。告警合规状态独立展示，不作为联合核验的物理证据。
- 端口卡和详情抽屉的深色状态标签保留 Element Plus 对应状态的高对比文字颜色，页面业务文本样式不得覆盖标签内部文字；`IDLE/空闲`、`ERROR/错误` 等状态必须清晰可读。
- 页面“刷新数据”只重新读取数据库，不下发 MQTT 查询或 SNMP 轮询。
- SNMP 与统一设备只按严格业务标识合并；默认 5 分钟未刷新为过期，部署可用 `APP_PORT_OVERVIEW_SNMP_STALE_AFTER` 调整。

## 实时更新

- 页面加载后建立需要登录的 SSE 连接。DTU 注册/状态、7.5 端口事件、7.6 端口告警、7.7 Panel 状态、7.8 跳线状态和规划链路核验在事务提交后发布失效通知。
- SSE 只携带变化类型、设备ID、端口ID、规划链路ID和源时间戳，不把 MQTT 原始载荷或完整业务数据推给浏览器；浏览器收到通知后重新读取 REST 快照，REST/数据库仍是页面唯一事实来源。
- 同一设备的连续通知在 350ms 内合并为一次读取。页面不展示 SSE 连接状态、通知时间、“最近变化”或端口刷新高亮；SSE 断开后仍按退避策略重连，页面重新可见时执行一次完整同步，避免休眠期间漏掉变化。
- 浏览器关闭、刷新或网络中断造成的 SSE 写入失败只清理失效连接，由 Servlet 容器完成异步收尾，不重复触发错误分派；初始 SSE 请求仍要求登录。
- `dtu_port_states.last_payload_timestamp` 阻止较旧的 7.5/7.6/7.8 报文覆盖较新的端口状态。SSE 通知只触发页面静默重读，最终 `CORRECT/ERROR/UNKNOWN` 仍由最新 REST 快照中的 RFID、SNMP、在线状态和核验证据共同决定。

## 操作与结果

点击端口卡打开只读抽屉，展示基本信息、完整位置、规划关系、联合核验状态/原因/证据级别、MQTT/SNMP 原始状态、事件、告警和历史 LED 命令。

配线架端口可选择四种协议 LED 模式并下发。页面先显示真实命令号和发布结果，随后每 2 秒查询命令状态，最长等待 60 秒；最终结果来自 7.11 `response`。DTU/配线架离线、端口归属不符、MQTT 租户未启用、模式非法或无权限时不发布命令并显示后端错误。

## API、数据表和代码入口

- API：`GET /api/port-overview/options`、`GET /api/port-overview/devices`、`GET /api/port-overview/devices/{deviceId}`、`GET /api/port-overview/events`、`GET /api/port-overview/ports/{id}`、`POST /api/port-overview/ports/{id}/led`、`GET /api/port-overview/commands/{id}`；原 `GET /api/port-overview` 保留兼容。
- 数据：`devices`、`ports`、`device_model_ports`、位置资源、`planned_port_links`、`planned_link_verifications`、`dtu_*`、`nms_*`、`mqtt_messages`、`alerts`、`commands` 和 `command_logs`。
- Backend：`PortOverviewController`、`PortOverviewService`、`PortOverviewRealtimeController`、`PortOverviewRealtimeService`、`PortOverviewEventBroadcaster`、`NmsCommandDispatchService`。
- Frontend：`PortOverviewPage.vue`、`portNavigation.ts`、`portOverview.ts`、`portOverviewRealtime.ts`。

## 边界与异常

- 本页不维护型号端口，也不改变规划关系或 SNMP 配置。
- MQTT 的 `CONNECTED` 只能证明配线架端口观察到跳线；SNMP `UP` 只能证明规划交换机端口在使用。二者同时成立仍不能证明跳线身份，交叉跳线可能无法识别。
- 当前告警列表只返回能精确关联统一端口或 NMS 配线架端口的告警，不把整台 DTU 的告警错误复制给每个端口。
- 配线架端口的 `physical_status`、`compliance_status`、`active_alarm_type` 与联合 `verification_status` 是独立事实：EVENT/STATUS 更新物理观察，ALARM 更新合规与活动告警，不会互相清除。端口详情同时展示 MQTT 原始状态、物理状态和合规状态。
- 期望映射的规划值、待下发值和 DTU 已确认值分开保存。修改后为 `PENDING`，MQTT 发布后为 `PUBLISHED`，只有匹配的 7.11 response 才成为 `APPLIED`；失败为 `FAILED` 并保留错误码和原因。
- 7.11 只处理 `SET_PORT_LED`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`OTA_UPGRADE`、`REBOOT`；响应必须同时匹配租户、DTU、命令类型和 `original_msg_id`。
- 无型号、未生成实例端口或未上架设备不会凭空生成页面数据，应先在设备型号和设备管理流程中完成资料。

## 验收与回归

执行 [端口管理回归](../../regression/port-management.md)，并继续执行 [机柜与端口链路回归](../../regression/rack-and-port-link.md) 和 [系统设备与 OTA 回归](../../regression/system-device-and-ota.md) 中的身份、规划、联合核验与 7.10/7.11 项。

## 相关变更和 ADR

- [端口管理设备导航与实时更新](../../changes/2026-08-12-port-overview-navigation-realtime.md)
- [端口管理层级设备导航](../../changes/2026-08-19-port-overview-hierarchical-navigation.md)
- [端口实例前面板总览与 LED 闭环](../../changes/2026-08-12-port-instance-overview-and-led.md)
- [MQTT P0 数据正确性与映射确认闭环](../../changes/2026-08-13-mqtt-p0-data-correctness-and-mapping-delivery.md)
- [ADR-015](../../decisions/ADR-015-port-instance-overview-and-controlled-led.md)
- [ADR-016](../../decisions/ADR-016-rfid-snmp-planned-link-verification.md)
