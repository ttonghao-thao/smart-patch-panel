# MQTT 上行新增字段兼容

## 需求与根因

2026-11-24 用户确认：平台必须支持 MQTT 规范定义的字段；消息中新增的非规范字段应忽略，不校验、不写入业务字段、不参与业务处理。原始报文收件箱及消息审计继续完整保留。

REGISTER 的 `panels[]` 只定义 `panel_id/address/position`。实现却额外校验 `panel_uid` 为24位大写十六进制，导致现场携带小写、22位 `panel_uid` 的注册报文失败；面板状态和跳线汇总处理器也读取了这一非规范字段。

## 实施计划与完成情况

1. 已补充现场注册报文、各层新增字段、规范必填字段缺失及panel_count不匹配的回归测试；修复前22个正向兼容案例全部失败，复现额外校验及业务写入问题。
2. 已移除 REGISTER、面板状态和跳线汇总中的 `panel_uid` 校验及业务写入，保留已定义字段校验、原始审计和历史数据；未修改 Schema、Topic、身份或完成主题。
3. 已同步 INTERFACES、协议源及帮助页副本，并在 DECISIONS 记录用户确认的新增字段兼容决定。
4. 已完成 Backend 全量测试、协议副本一致性、相关文档链接和 diff 检查。

## 主要影响

- `MqttProtocolValidator`：删除非规范 `panel_uid` 格式校验；其余已定义字段的校验分支保留。
- `MqttMessageProcessor`：三类上报均不再读取 `panel_uid`；两类投影表的SQL不再插入或更新该列，已有值保留，无需迁移或数据清理。
- `MqttMessageProcessorTest`：新增31个案例，覆盖现场报文，三条路径中的新增字段（含字符串、null、数字、对象、数组），必填字段缺失和数量不一致；原有发现、OTA和身份测试继续执行。
- 原始收件箱、消息及原始观测证据仍按既有审计方式保存，不将新增字段映射为业务属性。

## 验证结果与边界

- 定向回归：`MqttMessageProcessorTest` 60项、`MqttProtocolUptimeTest` 1项全部通过。
- Backend：在 `backend` 执行 `JAVA_HOME=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home mvn -q test`，108个测试类、486项测试，0失败、0错误、0跳过。本机为Homebrew OpenJDK 26.0.1，编译目标仍为Java 17；未在本次运行远端Java 17 CI。
- 协议源与 `frontend/public/docs/mqtt-protocol.md` 逐字节一致；相关核心文档和变更记录的本地链接目标存在；`git diff --check` 通过。Frontend仅更新静态协议文档，未执行Frontend测试或构建。
- 未连接真实PostgreSQL/Broker/DTU，未执行服务部署及设备重新注册验收；上述结果为本地自动化测试，不代表现场注册已恢复。
