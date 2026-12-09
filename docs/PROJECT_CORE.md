# PROJECT_CORE

## 系统是什么

smart-patch-panel 管理楼宇空间、资产、端口及规划链路。它接收 DTU 的 RFID 与环境数据，按配线架实测 UID 核验端口期望，独立采集交换机 SNMP，并提供告警、工单、受控 LED、OTA 和 SSH VCT。

资产管理范围为设备和布线资源。

## 主要业务对象

- 空间：Building、Floor、Room、Cabinet及U位。
- 资产：DeviceModel、Device、Port；设备包括DTU、PatchPanel、Switch、理线架。
- 布线：InformationPoint、手工/静态规划Link及核验证据。
- 运维：设备观测、命令、告警、工单、扫描/VCT任务；CAD 候选经复核后发布为业务资源和规划图层。

字段、身份和关系只在[DOMAIN_MODEL](DOMAIN_MODEL.md)维护。

## 系统边界

仓库维护 Frontend、Backend、cad-converter、数据库迁移和部署配置。DTU 与配线架固件、RS485 硬件和交换机系统由外部提供。

台账核验配线架端的 RFID，交换机侧展示规划与独立的端口诊断。独立巡检、园区 GIS/光缆、通用 DWG/GeoJSON 与桌面客户端属于范围外能力。暂缓事项与验收缺口见 [TASK_BOARD](TASK_BOARD.md)。

设备侧原始协议文件为 `docs/线架系统功能需求与MQTT协议设计.md`。平台当前契约与已知分歧见 [INTERFACES](INTERFACES.md)，固件与设备结果按现场证据确认。

## 技术栈

| 层 | 当前技术 |
|---|---|
| 浏览器 | Vue3、TypeScript、Vite、Element Plus、Pinia、Vue Router、Axios；ECharts、OpenLayers、Three.js |
| Backend | Java17编译目标、Spring Boot3.3.5、MyBatis-Plus/JdbcTemplate、Spring Security/JWT、Paho、SNMP4J、SSHJ |
| CAD | Python 3.12、FastAPI、ezdxf、LibreDWG、Shapely、NumPy、SciPy、OpenCV Headless、NetworkX |
| 数据/文件 | PostgreSQL16、Redis7、本地文件目录 |
| 交付 | 云端 Linux Compose，Nginx 为浏览器入口，Broker 可用 Mosquitto 2 或外部实例 |

CAD 提供者和实施人员按 [B 级交付说明](<CAD-DXF文件交付与系统处理说明（B级）.docx>) 核对图框、主图、点位和房间映射。说明中的早期处理设想与现行契约差异由 [CAD 任务](TASK_BOARD.md#cad) 维护。历史工作簿和旧导入样本按 [归档索引](archive/README.md) 与 [样本说明](LEGACY_IMPORT_SAMPLES.md) 查阅。

运行拓扑见 [ARCHITECTURE](ARCHITECTURE.md)，操作见[云端容器部署](DEPLOYMENT.md)，有效决定见 [DECISIONS](DECISIONS.md)。
