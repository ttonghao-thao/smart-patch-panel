# 历史纠偏

按问题查阅。有效规则在 [DECISIONS](DECISIONS.md) 与相应契约中维护。

| 过去的问题 | 原因及今后应核查的证据 |
|---|---|
| 将上传 ZIP 过大当作本地磁盘问题 | 整目录压缩会带上忽略文件及依赖。先确认交付产物，源码包从已提交的 Git 生成，资源图片、协议发布副本和本地依赖各有用途。[部署包记录](changes/2026-07-26-deployment-source-package.md) |
| 部署脚本在探测失败后仍返回成功 | Compose 负责解析环境文件和依赖就绪。部署结果以应用完成初始化、Nginx 回送预期版本和脚本退出状态为据。[本轮变更](changes/2026-11-29-cloud-deployment-and-governance.md) |
| 五页原型先在本机浏览器试验，用户随后指定云端验证 | 交付对象是运行在云端的容器。验证以部署后的访问入口、连接、权限和设备结果为准，单独记录前期试验、CI 及现场结果。[部署验收](DEPLOYMENT.md#云端验收) |
| 把 MQTT 规范外字段当作必验字段 | DTU 可追加未定义字段。先查协议及版本，规范字段须支持；未定义字段不参与投影，原始报文仍可追溯。[兼容改动](changes/2026-11-24-mqtt-unknown-fields.md) |
| 将指令已发布或状态摘要当作设备响应 | 发布、等待、响应是独立阶段。展示实际 Topic 和完整关联 JSON，检查身份、命令及消息 ID；JDBC 绑定曾有占位符与参数数目不符，需用数据库回归检查。[回包修复](changes/2026-11-28-mqtt-control-test-responses.md) |
| 从 MQTT 回调接收日志推断设备已恢复在线 | 按报文 ID 查收件箱处理结果，再核对 DTU 状态、离线原因和最后状态时间。无时间戳的遗嘱使用接收顺序，真实心跳按设备时间排序。[心跳恢复](changes/2026-12-01-cad-resource-dtu-recovery.md) |
| 从观测信号推断精确跳线或端口身份 | 交换机 SNMP 不识别 RFID UID，观测 ifIndex 也不是配置端口的标识。通过显式绑定与双路证据核验规划条件。[链路核验](decisions/ADR-016-rfid-snmp-planned-link-verification.md) · [端口边界](decisions/ADR-027-switch-configured-observed-port-boundary.md) |
| 混用历史 migration 与运行 Schema | 历史迁移及旧库结构只供追溯。空库用 `final-schema` 的单一 V1，发布后的变更追加版本。[Schema 基线](decisions/ADR-033-reset-to-single-final-schema.md) |
