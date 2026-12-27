# smart-patch-panel

面向楼宇弱电资源和智能电子配线架运维的平台。它管理空间、机柜、设备、端口和规划链路，通过 MQTT 接入 DTU 和配线架，通过 SNMP 和 SSH/Telnet 接入交换机，并提供 CAD 定位、告警、工单和报表。

- Linux x86-64 和 ARM64 的[容器部署与更新](docs/DEPLOYMENT.md)、[预装基础镜像](docs/DEPLOYMENT.md#local-images)、[完全分步操作](docs/DEPLOYMENT.md#step-by-step)及[完整离线安装](docs/DEPLOYMENT.md#offline)。
- 开发和协作从 [AGENTS.md](AGENTS.md) 进入。系统边界见 [PROJECT_CORE](docs/PROJECT_CORE.md)，恢复检查点、任务状态和现场验收见 [TASK_BOARD](docs/TASK_BOARD.md#恢复检查点)。
- [模块索引](docs/MODULE_INDEX.md) · [技术债与验收风险](docs/TECH_DEBT.md) · [详情优化任务（设计）](docs/详情优化任务.md)。
- 设备契约见 [MQTT 协议源](docs/线架系统功能需求与MQTT协议设计v3.md)，浏览器发布副本随源文件同步；配线架功能需求与 DTU↔配线架 MODBUS-RTU 协议见[设备协议](docs/线架系统功能需求与MQTT协议设计.md)。
- 模块、事务和 [MQTT v3 适配](docs/ARCHITECTURE.md#mqtt-v3)见 [ARCHITECTURE](docs/ARCHITECTURE.md)，方案取舍见[适配方案](docs/SPP-mqtt-v3-design.md)，REST 与协议契约见 [INTERFACES](docs/INTERFACES.md)。
