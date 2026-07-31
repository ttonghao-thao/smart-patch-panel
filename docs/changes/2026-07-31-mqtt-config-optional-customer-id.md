# MQTT 配置租户 ID 改为选填

- 日期：2026-07-31
- Issue：无
- Pull Request：https://github.com/ttonghao-thao/thao/pull/6
- 状态：实施完成，待部署验收

## 背景与目标

【系统 > 系统配置】中的 MQTT 客户端配置原先要求必须填写 `customer_id`，后端请求校验和 PostgreSQL `NOT NULL` 约束也拒绝空值。本次将该配置字段改为选填，同时保持 DTU 业务数据继续使用 `customer_id + dtu_id` 作为身份和隔离边界。

## 最终行为

- 前端 MQTT 配置表单不再要求填写租户 ID，留空表示该 MQTT 连接不绑定单一租户。
- 后端把空白 `customer_id` 规范化为数据库 `NULL`，不再回退成环境变量中的默认租户；非空租户仍执行唯一性校验。
- V35 移除 `mqtt_client_configs.customer_id` 的 `NOT NULL` 约束，并把历史空字符串规范化为 `NULL`。
- 未绑定租户的已启用 MQTT 配置调用 7.14 DTU 发现时发送 `customer_id: ""`，按协议表示所有租户；绑定租户的配置继续限制在已配置租户范围。
- 定向控制仍必须解析出非空 `customer_id`，禁止生成缺少租户命名空间的 MQTT Topic。
- 后端启动仍按既有规则同步 `APP_MQTT_*`；如需环境配置保持未绑定状态，应显式设置 `APP_MQTT_DEFAULT_CUSTOMER_ID=`。

## 影响范围

- 前端系统配置与 DTU 监控大屏发现入口
- `SystemMqttConfigController`
- `MqttClientConfigService`、`MqttBroadcastService`、`CommandMqttService`
- Flyway V35
- 对应后端和前端回归测试

## 验证

- MQTT 配置保存空租户时 SQL 参数为 `NULL`，接口不再返回“租户 ID 不能为空”。
- 运行配置保持空租户，并允许已有 DTU 的具体租户通过同一未绑定连接执行受控操作。
- 7.14 发现广播在未绑定租户时携带空字符串。
- 定向命令缺少租户时明确失败，不发布无效 Topic。
- Backend `mvn test`：218 项通过。
- Frontend `npm test`：11 个测试文件、68 项通过；`npx vue-tsc --noEmit` 与 `npm run build` 通过。
- 待部署后验证 Flyway V35、页面保存空租户、重启同步及真实发现广播。
