# MQTT Gateway 永久装配与单一运行配置

- 日期：2026-08-01
- 范围：MQTT Gateway、客户端配置、租户隔离、环境变量和系统配置页面

## 为什么改

系统实际只有一个 Paho MQTT 客户端，却同时保留了全局客户端开关、多条启用配置排序和跨配置租户汇总，容易让运行 Broker 与租户范围不确定。MQTT 是系统必需通信能力，不存在按环境变量移除整个 Gateway 的业务场景。

## 最终行为

- 删除 `APP_MQTT_ENABLED`、条件装配和 `DisabledMqttGateway`，Paho Gateway 始终随 Backend 加载。
- Gateway 没有启用配置时保持未连接；Broker 不可达时记录异常，不阻止其他后端功能。
- V37 清理历史多启用数据并建立部分唯一索引，保证最多一条 `mqtt_client_configs.enabled = true`。
- 创建或更新为启用状态时，在同一事务内先停用其他配置；环境默认配置启动同步后成为唯一启用配置。
- 运行配置只从 `enabled = true and status = 'ACTIVE'` 读取，不再从停用记录兜底。
- 租户校验只依据当前运行配置；绑定租户时精确匹配，空租户时允许当前 Broker 下所有租户。
- 内置 Mosquitto 继续使用原有 `COMPOSE_PROFILES=mqtt-broker`，未改变容器开关格式。

## 验证

- 后端 `mvn test`：232 项通过。
- 前端 `npm test -- --run`：11 个测试文件、68 项通过。
- `npx vue-tsc --noEmit`、`npm run build` 通过；仅保留现有 Rollup PURE 注释和大包体积警告。
- 仓库治理与差异检查通过；当前 Windows 环境未安装 Docker，V37 在真实 PostgreSQL 的迁移及部署机 Compose 渲染仍需部署验收。
