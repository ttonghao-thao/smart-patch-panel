# smart-patch-panel

面向楼宇弱电资源和智能电子配线架运维的平台。它管理空间、机柜、设备、端口和规划链路，通过 MQTT 接入 DTU 和配线架，通过 SNMP/SSH 接入交换机，并提供 CAD 定位、告警、工单和报表。

- 部署和更新见[云端容器部署](docs/DEPLOYMENT.md)。
- 开发和协作从 [AGENTS.md](AGENTS.md) 进入。系统边界见 [PROJECT_CORE](docs/PROJECT_CORE.md)，恢复检查点、任务状态和现场验收见 [TASK_BOARD](docs/TASK_BOARD.md#恢复检查点)。
- 代码分为 Vue 3 前端、Java 17 后端和 Python CAD 转换器。当前 Flyway 运行基线在 [final-schema](backend/src/main/resources/db/final-schema)，旧迁移供历史追溯。
- 设备契约见 [MQTT 协议源](docs/线架系统功能需求与MQTT协议设计.md)，浏览器发布副本随源文件同步。
