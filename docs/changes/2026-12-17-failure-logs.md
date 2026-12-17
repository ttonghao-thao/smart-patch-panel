# LOG-01 · SPP 失败日志

按顺序实施和验证 HTTP 与异步失败记录、Trap 接收和复查、VCT 执行和结果分析。检查脱敏、原响应和任务状态，再执行独立库回归与交付 SHA 的 CI。

## 影响范围与兼容性

以往部分异常只递增计数或写任务状态。此次保留 REST 响应、权限、VCT 状态判定、Trap 准入、设备协议和 V23 Schema。新增失败日志采用有限的异常链、抛出点和应用调用位置，数据库错误保留 SQLState 和厂商代码。应用层不把原始驱动消息、团体字、原始 CLI 回显或私有 Trap 变量拼入新增日志。既有 MQTT DEBUG 报文日志仍按原配置工作。

| 检索词 | 取证方式 |
|---|---|
| HTTP operation failed | 看方法、匹配路由、控制器、状态、原因与异常位置。安全过滤器提前拒绝时可能没有路由与控制器。未处理异常离开过滤器时响应可能尚未定码，记为 unhandled。 |
| Trap received | 看 source、switchId、oid、event、ifIndex、标准接口状态。v2c 记录 requestId、errorStatus、errorIndex、错误文本和有效索引对应的 OID，v1 记录通用和特定编号。未知私有语义只查限权明细。 |
| Trap rejected / dropped / decode failed / transaction failed | 区分未匹配唯一启用目标、版本或团体字不符、限流、队列满、解析或事务异常。丢弃每秒最多打印一次，计数逐包累加。SNMP4J 未交付到回调的 UDP 包需从网络侧取证。 |
| Trap port check / SNMP collection | 按交换机、接口或扫描任务核对复查失败、状态未知和部分采集。 |
| VCT execution failed / VCT result / VCT interrupted | 先按 jobId 定位。目标复核成功后可查端口、协议、厂商适配器、超时参数。FAULT 表示检测发现线缆故障，FAILED 表示执行或解析失败。服务重启留下的 UNKNOWN 禁止自动重放。 |
| MQTT / DTU / SMTP / CAD / Access poll / SPP operation failed | 按命令、收件箱、通知、任务、设备或审计目标编号关联。设备错误码和响应超时分开记录。第三方返回的原文按原权限查业务明细。 |

## 验收与回滚

- 自动化覆盖 HTTP 拒绝与响应保留、异常链和敏感值隔离、Trap 团体字拒绝、设备错误及异步入库失败、VCT 拒连、命令拒绝与线缆故障。使用独立迁移、SPP、RFID、CAD 库。
- 交付后按[部署手册](../DEPLOYMENT.md)在隔离环境核对交换机链路变化、错误上报、CLI 拒绝与任务详情。检查日志轮转和容量，避免在生产端口触发 VCT。必要时回退上一后端镜像。
- 本地验证通过。23 个迁移创建 126 张业务表，Maven 与 Surefire 核对 123 个测试类共 579 项，失败、错误、跳过均为 0。
