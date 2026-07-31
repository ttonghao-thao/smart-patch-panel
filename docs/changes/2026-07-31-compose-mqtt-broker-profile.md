# Compose 内置 MQTT Broker 容器开关

- 日期：2026-07-31
- 范围：Docker Compose、环境变量示例、部署说明

## 为什么改

部署使用外部 MQTT Broker 时，原 Compose 仍会固定创建内置 Mosquitto 容器，并且 Backend 将其作为强制健康依赖。容器开关与后端 MQTT 客户端开关的职责也不够清晰。

## 最终行为

- Mosquitto 服务加入 `mqtt-broker` Compose profile。
- `.env.example` 默认设置 `COMPOSE_PROFILES=mqtt-broker`，保持完整本地环境默认启动内置 Broker。
- 将 `.env` 中 `COMPOSE_PROFILES` 留空后，普通 `docker compose up` 不再创建内置 Broker 容器。
- Backend 对 Mosquitto 的 Compose 依赖标记为非强制：profile 启用时等待其健康，禁用时仍可启动并连接外部 Broker。
- `COMPOSE_PROFILES` 只控制容器，`APP_MQTT_BROKER_URI` 控制实际连接地址。2026-08-01 起 MQTT Gateway 始终随 Backend 加载，原全局 `APP_MQTT_ENABLED` 已取消。

## 验证

- 使用 SnakeYAML 解析 Compose 文件，并检查启用 profile 时包含 Mosquitto、禁用时排除 Mosquitto，以及 Backend 依赖为非强制。
- 运行仓库治理检查和 `git diff --check`。
- 当前 Windows 环境未安装 Docker；仍需在部署机使用 Docker Compose 2.20+ 分别执行启用/禁用状态的 `docker compose config` 与启动验收。
