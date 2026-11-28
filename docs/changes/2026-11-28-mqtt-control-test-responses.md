# 控制接口测试显示 MQTT 回包

## 需求与原因

控制接口测试需要在 7.10 下发后查看设备回包的具体内容。后端已保存上行报文，测试状态接口此前只返回命令状态、摘要、错误与时间线。

本地 PostgreSQL 联调发现 `MqttMessageProcessor` 的 7.11 命令更新 SQL 有 9 个占位符，JDBC 调用传入了 10 个参数。多传的 `otaAccepted` 导致响应事务回滚。

## 实现

1. 修正 7.11 回包的参数绑定，使已关联的成功或失败结果能够落库。
2. 控制测试状态接口在同一条查询内读取命令状态和 `mqtt_messages` 中的关联报文。7.11 通过租户、DTU、原始消息 ID、命令名以及响应事务时间关联。四类状态查询通过 `command_status_expectations` 的已匹配等待项读取。
3. 页面在“MQTT 回包”中显示实际 Topic 和完整 JSON。`READ_PANEL_STATUS(all)` 随轮询逐条展示已收到的报文。页面切换命令或 DTU 后清空结果，并丢弃仍在途的旧查询响应。

接口字段定义见[关键 REST 契约](../INTERFACES.md#关键rest写入契约)。现场验证步骤见[7.10 控制接口测试](../regression/system-device-and-ota.md#710-控制接口测试)。

## 验证

- Backend 执行 `mvn -q test`，489 项通过。Frontend 执行 `npm test`，145 项通过，`npm run build` 通过类型检查和生产构建。
- 在本地 PostgreSQL 16.9、MQTT Broker、Backend 和 Chrome 中使用测试 DTU 报文验证 8 种命令。浏览器验证完整 JSON、7.11 失败详情、多面板分批显示和旧轮询隔离。REST 验证迟到或重复响应、跨设备和命令关联、超时后的部分结果、未认证访问及端口总览的摘要查询。
- 真实 DTU 与现场部署环境的验收待执行。
