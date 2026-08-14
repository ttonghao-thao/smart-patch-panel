# 告警事实、关联证据与时间线

## 变更

- 最终 Schema 新增 V11：`nms_patch_panel_event_facts`、规则命中、规则证据关联、统一时间线以及告警工单唯一约束。
- MQTT 配线架 EVENT、ALARM、STATUS 在既有原始收件箱之外写入不可变事实；端口状态模型和 MQTT 协议不变。
- 同端口 120 秒内真实 EVENT/ALARM 形成可追溯的 `EVENT_ALARM_CORRELATION` 规则命中。
- 同一 UID 在相邻端口的真实移动证据形成 `SUSPECTED_MOVE` 平台告警；缺少配对证据时不生成结论。
- 告警创建、合并、升级和处置写入平台时间线；告警中心展示该时间线并可幂等转工单。

## 验证边界

后端单元测试、前端测试、类型检查和生产构建可验证源码契约；真实 PostgreSQL/Flyway、MQTT Broker、DTU、邮件和浏览器权限仍须在部署环境验收。
