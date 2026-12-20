# ADR-005：MQTT Gateway 永久装配且运行时只启用一条 Broker 配置

- 状态：已接受
- 日期：2026-08-01

## 背景

Backend 只有一个 Paho MQTT 客户端，无法同时维持多 Broker 连接。原实现既能通过全局环境变量取消 Gateway，又会在数据库多条配置之间排序选择并汇总租户，运行边界不明确。

## 决策

1. MQTT Gateway 是 Backend 必需组件，始终装配；取消 `APP_MQTT_ENABLED` 和禁用 Gateway。
2. `mqtt_client_configs.enabled` 表示当前运行配置，同一时间最多一条为 `true`；切换配置必须事务性停用旧配置，并由数据库唯一索引兜底。
3. 没有启用配置时 Gateway 保持未连接；Broker 不可达不阻止 Backend 其他功能启动。
4. 租户范围只来自当前运行配置：非空 `customer_id` 表示单租户绑定，`NULL` 表示允许当前 Broker 下所有租户。
5. 2026-12-20 DEP-05 替代旧 profile 决定。Mosquitto 由独立 Compose 管理，SPP 和 DTU 都是客户端。Gateway 后台首次连接，失败或断线后每 30 秒最多重试 10 次。管理员可测试活动配置恢复连接。

## 影响

- 系统运行时明确为一个 Gateway、一条 Broker 连接。
- 数据库仍可保留停用配置，但不能同时建立多 Broker 连接。
- 停用配置不再影响当前连接的入站租户白名单。
- 环境默认配置在 Backend 启动同步后成为当前唯一运行配置。
