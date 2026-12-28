# PROJECT_CORE

smart-patch-panel 管理楼宇、弱电空间、机柜、设备、端口及规划链路。Vue 前端、Spring Boot 后端、Python CAD 转换器和 PostgreSQL/Redis 由仓库维护，经 Linux Compose 交付。DTU、RS485 配线架固件和交换机由外部提供。

平台接收 DTU 上报，用配线架实测 RFID 核验规划，独立采集交换机 SNMP 并提供受控 SSH/Telnet VCT。支持交换机端口直连信息点，直连无配线架实测证据。普通铜缆配线架支持手工建档、静态导入及现场接线确认，详见 [LINK-04](changes/2026-12-28-link04.md)。CAD 识别先产生候选，再经复核发布。[园区总图](GIS-01.md)支持楼栋绑定及 12 芯光缆规划。独立巡检、通用 DWG/GeoJSON 和桌面客户端处于当前范围外。生产状态与剩余验收见 [恢复检查点](TASK_BOARD.md#恢复检查点)。

MQTT 协议源为 `docs/线架系统功能需求与MQTT协议设计v3.md`（v3.0，取代旧文档的 MQTT 章节）。配线架功能需求与 DTU↔配线架 MODBUS-RTU 协议见[设备协议](线架系统功能需求与MQTT协议设计.md)。v3 适配的方案取舍、决定和验证证据分别见[适配方案](SPP-mqtt-v3-design.md)、[ADR-036](decisions/ADR-036-mqtt-protocol-v3.md)和[变更记录](changes/2026-12-24-mqtt-v3.md)。CAD 原始交付要求见 [B 级说明](<CAD-DXF文件交付与系统处理说明（B级）.docx>)，差异按 [CAD 任务](TASK_BOARD.md#cad) 核对。

## 架构摘要

同站 Nginx → Spring Boot 单体 → PostgreSQL。Redis 参与缓存，票据及导入预览有进程边界。后台任务随单体运行。CAD 转换器经 HTTP 和共享目录传递图纸，发布由后端事务控制。SPP 与 DTU 分别连接独立 Broker。规划、实测、网络推断和设备应用结果各有来源，数据库提交无法撤回设备动作。详见[事务路径](ARCHITECTURE.md#数据流与事务)。

## 文档分工

| 文档 | 唯一维护职责 |
|---|---|
| [AGENTS](../AGENTS.md) · [README](../README.md) | 协作与加载规则 · 项目导航 |
| PROJECT_CORE · [TASK_BOARD](TASK_BOARD.md) | 产品边界和阅读索引 · 任务与恢复 |
| [MODULE_INDEX](MODULE_INDEX.md) · [TECH_DEBT](TECH_DEBT.md) | 按模块定位实现及测试 · 差异、风险与整改条件 |
| [ARCHITECTURE](ARCHITECTURE.md) · [DOMAIN_MODEL](DOMAIN_MODEL.md) | 模块与事务 · Schema、业务规则、身份及状态 |
| [INTERFACES](INTERFACES.md) · [DEPLOYMENT](DEPLOYMENT.md) | 接口与协议 · 部署、取证与恢复步骤。参数清单见 [CONFIGURATION](CONFIGURATION.md) |
| [FRONTEND_UI](FRONTEND_UI.md) · [DECISIONS](DECISIONS.md) · [LESSONS_LEARNED](LESSONS_LEARNED.md) | UI 规范 · 有效决定及替代关系 · 复发问题经验 |

历史设计、原始需求与证据从 [archive](archive/README.md)、[changes](changes/README.md)、[decisions](decisions/README.md)、[regression](regression/README.md) 按需查阅。专项方案（如 [MQTT v3 适配](SPP-mqtt-v3-design.md)）记录取舍和设计依据，现行规则仍以上表核心文档为准。
