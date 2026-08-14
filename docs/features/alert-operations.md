# 告警事实与处置

## 当前行为

- MQTT 的配线架 `EVENT`、`ALARM` 与端口 `STATUS` 在既有可靠收件箱保存后，同时写入不可变 `nms_patch_panel_event_facts`；这不会覆盖物理、合规或告警状态。
- 同一端口在 120 秒窗口内存在真实 EVENT 与 ALARM 时，平台写入 `EVENT_ALARM_CORRELATION` 规则命中及其事实证据。该关联不改变 DTU 告警语义。
- 同一有效 UID 在相邻端口的真实断开/移动与接入/移动 EVENT 中于 120 秒内配对时，平台创建 `SUSPECTED_MOVE` 告警并保存参与端口和 UID；证据不足不会猜测移动。
- 告警生命周期动作、创建/合并与恢复写入 `nms_timeline_entries`；告警详情可读取真实平台时间线。
- 端口详情展示真实 MQTT EVENT、ALARM、STATUS 事实时间线，不再依赖推测的链路状态。
- 告警转工单以 `work_orders.alert_id` 唯一约束保证幂等：重复请求返回既有关联工单。
- WARNING 合并为 CRITICAL 时记录升级动作、规则命中并发送一次升级通知；DTU 状态仅在已应用映射匹配时自动恢复对应端口告警。

## 边界

- 不提供模拟 MQTT、模拟告警或模拟设备成功结果。
- 事件事实是查询与规则证据，不替代 `mqtt_messages` 原始报文。
- MQTT、PostgreSQL、邮件、LED 和浏览器权限仍需在部署现场验收。
