# MQTT 系统配置环境同步与联通测试

- 日期：2026-07-29
- Issue：无
- Pull Request：无
- 状态：实施完成，待部署验收

## 背景与问题

Compose 已把 `APP_MQTT_*` 注入后端，但门户列表读取数据库中的历史 `mqtt_client_configs`，因此修改 `.env` 后仍显示迁移脚本写入的 `tcp://mosquitto:1883`。运行连接同样优先读取该历史记录，导致环境变量看似已配置但未实际生效。

页面缺少 MQTT 用户、密码配置状态和真实联通性测试；已有 `status` 字段承担启停语义，不能准确表示 Broker 当前是否可连接。

## 最终行为

- 后端启动时先将 `APP_MQTT_BROKER_URI`、Client ID、用户、密码、根 Topic、默认租户、QoS 和启用状态同步到默认数据库记录，再启动 MQTT Gateway。
- `mqtt://` 与 `mqtts://` 分别规范化为 Paho 支持的 `tcp://` 与 `ssl://`；`ws://`、`wss://` 保持不变。
- `MQTT_PORT` 只控制 Compose 内置 Mosquitto 的宿主机端口映射，与外部 Broker URI 中的端口互不覆盖。
- 页面列固定为 Broker URI、客户端 ID、用户、密码、根 Topic、租户 ID、是否启用、MQTT状态、操作。
- 密码列仅显示“已配置/未配置”，接口不返回密码明文；编辑密码留空时保留原值。
- “测试”使用当前数据库记录执行真实 MQTT 登录，并把结果持久化为正常或异常。
- 创建、编辑和删除配置后发布变更事件，MQTT Gateway 在事务提交后重载。连接失败会记录异常并保留门户可用。
- 租户类型从列表、编辑表单、默认值接口和请求模型移除；数据库内部字段保留并自动维护，兼容既有多租户读取顺序和历史数据。

## 反复修改点与原因

环境变量原先只作为“新增默认值”和数据库读取失败时的回退，无法覆盖 Flyway 已插入的活跃默认记录。最终改为启动同步，明确 `.env` 是每次容器启动时默认运行配置的部署来源，数据库是启动后的运行与门户编辑来源。

## 影响范围

- Docker/环境配置说明：`.env.example`、`README.md`
- 数据库：`V33__mqtt_connection_status.sql`
- 后端：`SystemMqttConfigController`、`MqttClientConfigService`、`PahoMqttGateway`、环境同步及联通测试组件
- 前端：`SystemConfigPage.vue`、MQTT CRUD 配置、通用操作插槽
- 测试与文档：系统配置单测、URI 规范化测试、前端契约、系统管理功能说明和回归清单

## 数据库与兼容性

新增 `connection_status`、`last_tested_at`、`last_test_message`，不删除既有列。`customer_type` 继续留在数据库供内部排序和兼容使用，但不再暴露给门户请求。

## 权限和操作结果

创建、编辑、删除和联通测试均要求 `SUPER_ADMIN` 或 `ADMIN`。测试异常以正常 HTTP 响应返回 `ABNORMAL`，便于页面刷新状态；接口和日志不返回 MQTT 密码。

## 自动测试与人工验收

- `mvn test`：206 项通过，覆盖环境默认值、URI 规范化、启动同步、联通状态持久化、接口权限及既有 MQTT 协议链路。
- `npm test`：11 个测试文件、66 项通过，覆盖用户/密码/MQTT状态列、测试操作及租户类型移除。
- `npm run build`：通过；仅保留既有 Rollup PURE 注释和大包体积警告。
- `git diff --check` 通过；Flyway V1-V33 版本无重复。
- `xt.webhq.top:8581` TCP 端口在开发机验证可达；未在命令行使用附件密码，MQTT 认证待部署后通过页面“测试”验收。
- 部署后使用真实 `.env` 重建后端，检查列表同步结果，再点击“测试”验证认证及 MQTT状态。

## 风险、回滚和后续事项

环境变量会在每次后端启动时覆盖默认数据库记录；若希望长期保留门户编辑值，应同步修改部署 `.env`。回滚代码前不能回滚已执行的 V33，旧版本可忽略新增列。
