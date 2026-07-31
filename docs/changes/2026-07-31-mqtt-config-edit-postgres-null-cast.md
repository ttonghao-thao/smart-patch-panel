# MQTT 配置编辑空密码 SQL 修复

- 日期：2026-07-31
- Issue：无
- Pull Request：[#5](https://github.com/ttonghao-thao/thao/pull/5)
- 状态：实施完成，待部署验收

## 背景与问题

【系统 > 系统配置】编辑 MQTT 配置且密码留空时，后端执行 `password = case when ? is null then password else ? end`。PostgreSQL 无法推断只参与 `IS NULL` 判断的空参数类型，抛出 `could not determine data type of parameter $3`，导致整个 PUT 请求失败。

## 根因与修复

- 密码保留逻辑改为 `password = coalesce(?::varchar, password)`，用显式 PostgreSQL 类型保存“空值保留原密码”的既有语义，同时减少一个重复参数。
- 全库审计发现 DTU REGISTER 的 `discovery_request_id` 时间判断存在同类空参数风险，改为 `?::varchar is null`。
- 不修改 API 请求结构、页面字段、密码不回显规则或 MQTT Gateway 重载行为。

## 影响范围

- `SystemMqttConfigController`
- `MqttMessageProcessor`
- `SystemMqttConfigControllerTest`
- `MqttMessageProcessorTest`

## 验证

- 定向测试覆盖密码留空时生成显式 `varchar` cast、参数数量及原密码保留语义。
- MQTT REGISTER SQL 的期望语句同步覆盖显式 cast。
- 待部署后在真实 PostgreSQL 中编辑内置 MQTT 配置并执行连接测试。
