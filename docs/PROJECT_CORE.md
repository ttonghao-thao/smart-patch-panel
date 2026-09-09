# PROJECT_CORE

## 系统是什么

smart-patch-panel 是面向楼宇布线运维的浏览器平台：管理空间、设备与端口台账，登记信息点及规划链路，接收DTU的RFID/环境观测，结合交换机SNMP核验规划并提供告警、工单、受控LED、OTA和SSH VCT操作。

它解决“资源在哪里、计划怎样连接、现场有什么证据、操作是否得到结果”的问题。资产管理限于设备和布线资源，不含采购、折旧等财务生命周期。

## 主要业务对象

- 空间：Building、Floor、Room、Cabinet及U位。
- 资产：DeviceModel、Device、Port；设备包括DTU、PatchPanel、Switch、理线架。
- 布线：InformationPoint、手工/静态规划Link及核验证据。
- 运维：设备观测、命令、告警、工单、扫描/VCT任务；CAD候选经复核后发布为业务资源。

字段、身份和关系只在[DOMAIN_MODEL](DOMAIN_MODEL.md)维护。

## 系统边界

仓库实现Frontend、Backend、cad-converter、数据库迁移和部署配置。DTU/配线架固件、RS485硬件及交换机操作系统是外部系统，平台实现不证明它们已经现场验收。

RFID与SNMP联合核验不证明精确实际跳线对。独立巡检、园区GIS/光缆、通用DWG/GeoJSON、桌面客户端不属于当前实现范围。保留的兼容接口与未完成约束见[TASK_BOARD](TASK_BOARD.md)，未来事项见[Planned](PLANNED.md)。

设备侧原始协议文件为 `docs/线架系统功能需求与MQTT协议设计.md`；平台当前契约和已知分歧由[INTERFACES](INTERFACES.md)集中说明，文档中的硬件“已实现”不作为固件证据。

## 技术栈

| 层 | 当前技术 |
|---|---|
| 浏览器 | Vue3、TypeScript、Vite、Element Plus、Pinia、Vue Router、Axios；ECharts、OpenLayers、Three.js |
| Backend | Java17编译目标、Spring Boot3.3.5、MyBatis-Plus/JdbcTemplate、Spring Security/JWT、Paho、SNMP4J、SSHJ |
| CAD | Python标准库解析器；容器Python3.12 |
| 数据/文件 | PostgreSQL16、Redis7、本地文件目录 |
| 交付 | Nginx与Docker Compose；Mosquitto2可选或外部Broker；原生Windows生产交付尚未完成 |

运行组织与数据流见[ARCHITECTURE](ARCHITECTURE.md)，接口/配置见[INTERFACES](INTERFACES.md)，有效决定见[DECISIONS](DECISIONS.md)。
