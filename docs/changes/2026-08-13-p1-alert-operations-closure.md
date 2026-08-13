# P1 告警与运维闭环

## 原因

P0 已保证 MQTT 端口事实、映射版本和 response 严格匹配，但告警缺少平台规则证据、正式操作入口及 7.15 广播逐机结果，无法形成日常运维闭环。

## 变更

- 新增 EVENT 事实、规则命中、广播任务和逐 DTU 回执的最终 schema V8。
- 告警关联 EVENT，分析疑似跨端口移动；连续 WARNING 升级 CRITICAL 并通知；仅已应用映射匹配的正常 STATUS 自动恢复。
- 告警详情提供端口定位、LED 跳转、事件/规则证据、一键幂等转工单和工单回显。
- 端口详情提供关系级映射同步；控制接口测试继续仅作协议联调。
- 系统配置内提供结构化、风险确认的 7.15 广播页面和任务回执统计。

## 验证

- `mvn -Dtest=NmsAlertLifecycleServiceTest,MqttBroadcastServiceTest,MqttBroadcastControllerTest,MqttMessageProcessorTest,PortOverviewServiceTest,PortOverviewControllerTest test`
- `npm run build`
- 尚未执行 PostgreSQL Flyway、浏览器、真实 MQTT/DTU 与邮件通知现场验收。
