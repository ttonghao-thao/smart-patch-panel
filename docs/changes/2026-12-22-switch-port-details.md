# PORT-02 交换机端口详情

## 实施与验收

1. 核对两页数据来源。端口管理沿用通用模板，交换机也显示了仅适用配线架的字段。交换机运维将 SNMP 原值、重复台账和多次观测放在同一层级。按[显示约定](../FRONTEND_UI.md#交换机端口详情)拆分。
2. 两页复用链路摘要和规划证据。运维页按 collection_status 识别历史，端口管理按 telemetryKnown 处理失效的 UP/DOWN。MIB 观测保留独立时间。沿用现有 API、用途权限、综合状态和采集协议。
3. 前端 npm test 185 项通过，npm run build 通过。Chrome 运行 [详情回归](../../frontend/e2e/switch-port-details.pw.ts) 和 [实时刷新](../../frontend/e2e/port-realtime-refresh.pw.ts)，1920×1080、1440×900、1366×768 共 9 项通过。受控接口覆盖只读权限、管理员用途入口、详情跳转、MAC 筛选、RFID 证据、直连、历史观测及配线架 MQTT 和 LED 入口。

## 待现场核对

核对真实 SNMP 与配线架时间、规划与实际接线、不同账号的操作权限。浏览器回归未发送采集、LED 或 VCT 指令。采集器当前识别 UP、DOWN、TESTING，其余值可能归为 UNKNOWN，前端不补猜原始值。
