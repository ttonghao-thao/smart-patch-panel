# Backend MQTT 双向 DEBUG 日志

- 日期：2026-07-31
- Issue：无
- Pull Request：无
- 状态：实施完成，待真实 DTU 验收

## 背景与问题

Backend 原实现只记录 MQTT 连接、订阅、断线和处理异常；正常主动发布仅有默认不可见的 Paho 投递回调，正常被动接收没有逐条日志，无法在当前调试阶段按 Topic 和完整报文排查协议交互。

## 最终行为

- `com.smartpatch.panel` 默认日志级别为 DEBUG，第三方框架根日志保持 INFO。
- 主动发布在调用 Paho 前记录 Topic、QoS、retained、UTF-8 字节数和完整 JSON，Paho 接受后记录确认元数据。
- 被动接收在进入消息处理器前记录 Topic、QoS、retained、duplicate、UTF-8 字节数和完整 JSON；处理完成后记录协议 `msgId`、消息类型和重复状态。
- MQTT 未连接、发布失败和接收处理失败继续使用 ERROR，并保留异常堆栈。
- Docker Compose 通过 `BACKEND_LOG_LEVEL` 覆盖业务包级别，默认值为 DEBUG。

## 影响范围

- MQTT Gateway：`PahoMqttGateway`
- 配置：`application.yml`、`docker-compose.yml`、`.env.example`
- 测试：`PahoMqttGatewayTest`、`LoggingConfigurationTest`
- 文档：核心约束、决策摘要、功能说明、回归清单和 README

## 安全与生产约束

完整 Payload 可能包含批量配置中的网络参数或密码，仅允许在当前调试阶段使用。生产部署必须设置 `BACKEND_LOG_LEVEL=INFO`，避免完整报文继续写入控制台和 `spring.log`；日志文件仍按现有宿主机目录策略管理。

## 自动测试与人工验收

- 单元测试验证主动发布 DEBUG 日志包含完整下行 JSON。
- 单元测试验证被动接收 DEBUG 日志包含完整上行 JSON及处理结果。
- 配置测试验证业务包默认 DEBUG、根日志默认 INFO。
- 待连接真实 Broker/DTU 后核对 Docker 控制台和 `logs/backend/spring.log` 的双向日志。
