# MQTT P0 数据正确性与映射确认闭环

- 日期：2026-08-13
- Issue：无
- Pull Request：无
- 状态：已完成

## 最终行为

- 端口物理状态、合规状态和活动告警分别保存、分别按源时间戳更新；相同时间戳不会因 EVENT、ALARM、STATUS 的到达顺序互相覆盖。
- MQTT 非法告警的来源改为统一配线架端口，合并键包含租户、DTU、Panel、端口和告警类型；原始证据包含消息、UID、严重级别和源时间。
- 7.11 response 仅接受 `SET_PORT_LED`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`OTA_UPGRADE`、`REBOOT`。命令更新须同时匹配 `customer_id`、DTU、命令类型和 `original_msg_id`；重复或终态响应仅追加审计日志。
- 期望映射使用版本化的 `PENDING`、`PUBLISHED`、`APPLIED`、`FAILED` 状态。DTU 成功 response 才写入已应用基线；失败记录协议错误码和原因。
- 对端口状态、非法告警、普通 response、CPU 和内存使用率补充协议组合校验。无效报文由可靠收件箱标为失败，不进入业务状态更新。

## 主要影响

- 新增运行迁移 `V45__mqtt_port_state_and_mapping_delivery.sql` 与空库最终 Schema `V7__mqtt_port_state_and_mapping_delivery.sql`。
- `MqttMessageProcessor`、`MqttProtocolValidator`、`NmsCommandDispatchService`、端口详情读模型及端口详情抽屉。

## 权限和操作结果

- 未新增角色、菜单或写入口。现有映射同步和 LED 权限不变。
- 端口详情为只读展示；映射状态只有 DTU 已验证的 7.11 response 才会变为已确认。

## 验证

- `mvn -q -Dtest=MqttMessageProcessorTest,FinalSchemaBaselineTest,NmsCommandDispatchServiceTest test`
- 后续仍需在 PostgreSQL、真实 MQTT Broker 和 DTU 现场验证 Flyway、同时间戳消息顺序及设备 response。
