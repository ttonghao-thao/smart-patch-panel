# SYSTEM_INVENTORY — 项目基线重建第一阶段

## 1. 范围、快照与判定方法

本文件是系统盘点和证据索引，不是新的架构决策，也不是当前运行环境验收报告。日期：2026-09-08（Asia/Shanghai）。

- 审计 HEAD：`f8779a648d71729bcb0912f283b622b2bf5239f4`（本地提交；本轮未 fetch，不推断远端状态）。
- 开始时工作区已有未跟踪 `.zcode/` 和 `docs/superpowers/specs/2026-09-08-windows-native-deployment-design.md`；它们不是本轮成果。后者仅作未提交设计资料盘点。
- 本轮只新增此文件；不修改业务代码、迁移、旧核心文档，不移动或删除历史资料，不提交或推送。
- 事实顺序：源码/Schema/迁移/API/MQTT/配置 → 测试 → 经核实仍有效设计 → 历史设计 → 无法验证描述。本次用户指定的顺序优先于旧 PROJECT_CORE 的“协议文档最高”排序。
- CURRENT：指定边界内有明确实现证据；PARTIAL：有实现但缺少目标能力的一部分；PLANNED：有明确文档或预留实现，尚无完整代码；LEGACY：有替代/删除/退役证据；UNKNOWN：证据不足。CURRENT 不表示生产部署、硬件或全部调用路径已验收。
- 运行与验收另行记录，不因没有现场设备就把已实现的平台代码一律降为 PARTIAL，也不把文档描述的固件行为认定为已实现。
- 全部项目文档纳入文件级索引；核心与相关功能、协议、迁移、实现按主题核查。历史文件的索引归类不等于逐句一致性检查，二进制资料内容与全部 API 字段对照尚未完成，明确留待第二阶段。

## 2. 四阶段与本阶段工作记录

1. **第一阶段（本文件）**：固定快照 → 目录/配置/迁移盘点 → 业务调用链核查 → 测试/构建 → 能力及资料索引。已完成本轮静态盘点，等待用户确认。
2. **第二阶段（未执行）**：逐项建立代码 ↔ 文档对照，展开本文件冲突线索；逐字段检查 API/MQTT/前后端类型/数据库，先报告证据，不修文档。
3. **第三阶段（未执行）**：用户确认冲突分析后生成 CURRENT_STATE.md，未来能力单列 Planned。
4. **第四阶段（未执行）**：以确认后的 Current State 生成最小核心文档集与短 AGENTS；提出 archive 清单，经确认后处理。

已读取入口：AGENTS.md、PROJECT_CORE、README、DECISIONS 的 Current Decisions Summary、TASK_BOARD、FEATURES；核查核心协议的 Topic/信封/命令/RS485 边界，以及相关 features/regression 和 superpowers 设计索引。旧任务板的 Done/Verified 记录不作为本轮测试结果。

## 3. 能力清单

每行状态仅适用于该行限定的能力。表中源码链接可定位实现；数据库和入口索引见后文。

| ID | 能力 | 状态 | 当前实现与边界 | 主要证据 |
|---|---|---|---|---|
| SYS-01 | 前端应用 | CURRENT | Vue 3 + TypeScript + Vite + Element Plus + Pinia + Router；Axios 经过后端；4 组 19 个主入口，旧 URL 部分重定向。 | [frontend/package.json](../../../../frontend/package.json)；[frontend/src/router/index.ts](../../../../frontend/src/router/index.ts)；[frontend/src/layout/AdminLayout.vue](../../../../frontend/src/layout/AdminLayout.vue) |
| SYS-02 | 前端可视化/实时 | CURRENT | 楼层图、CAD SVG、机柜端口与 Three.js 运营楼栋；WebSocket 机柜/告警、SSE 端口和页面轮询并存。不是实测建筑 BIM。 | [frontend/src/components/OperationsDigitalTwin.vue](../../../../frontend/src/components/OperationsDigitalTwin.vue)；[frontend/src/components/rack/RackWorkbench.vue](../../../../frontend/src/components/rack/RackWorkbench.vue)；[frontend/src/utils/portOverviewRealtime.ts](../../../../frontend/src/utils/portOverviewRealtime.ts) |
| SYS-03 | 后端 | CURRENT | Java 17 / Spring Boot 3.3.5 单体；REST Controller → Service → JdbcTemplate/MyBatis；异步 worker 和定时任务在同一应用。 | [backend/pom.xml](../../../../backend/pom.xml)；[backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java](../../../../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java) |
| SYS-04 | 数据库与迁移 | CURRENT | 配置扫描 final-schema V1–V16；最终结构需要按顺序执行，不能仅看 V1；未连接现存数据库。 | [backend/src/main/resources/application.yml](../../../../backend/src/main/resources/application.yml)；[backend/src/main/resources/db/final-schema/V1__final_schema.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql) |
| SYS-05 | 历史数据库升级链 | LEGACY | db/migration V1–V45 不在运行扫描路径；不能与 final-schema 混跑，不能据此承诺旧库升级兼容。 | [backend/src/main/resources/db/migration/V45__mqtt_port_state_and_mapping_delivery.sql](../../../../backend/src/main/resources/db/migration/V45__mqtt_port_state_and_mapping_delivery.sql) |
| SYS-06 | 资产台账 | CURRENT | 设备资产、型号、端口、位置和信息点；未找到采购、折旧、财务全生命周期模块，不扩称完整企业资产管理。 | [DeviceManagementService](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java)；[DeviceModelManagementService](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceModelManagementService.java) |
| SYS-07 | Building/Floor/Room | CURRENT | buildings → floors → rooms；普通房间/配线间互斥，楼层底图与百分比标记；不能把 Floor 虚构成含 code 的对象。 | [BuildingController](../../../../backend/src/main/java/com/smartpatch/panel/controller/BuildingController.java)；[FloorController](../../../../backend/src/main/java/com/smartpatch/panel/controller/FloorController.java)；[RoomController](../../../../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java)；[MapController](../../../../backend/src/main/java/com/smartpatch/panel/controller/MapController.java) |
| SYS-08 | Cabinet/U position | CURRENT | Cabinet 对应 racks；U 是容量和安装区间，不是独立表；型号决定设备高度，上架检查越界、重叠和候选完整性。 | [RackController](../../../../backend/src/main/java/com/smartpatch/panel/controller/RackController.java)；[DevicePlacementService](../../../../backend/src/main/java/com/smartpatch/panel/rack/DevicePlacementService.java) |
| SYS-09 | 设备实例 | CURRENT | devices 与型号分离；MQTT DTU/配线架同步资产，手工交换机及理线架；设备资料与上架职责分离。设备ID唯一性冲突线索见第7节。 | [DeviceController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DeviceController.java)；[DeviceManagementService](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java)；[DevicePortProvisioningService](../../../../backend/src/main/java/com/smartpatch/panel/rack/DevicePortProvisioningService.java) |
| SYS-10 | 型号与样张 | CURRENT | DRAFT → READY；识别预览和确认保存；标准样张、比例坐标、稳定型号端口/实例端口关联；理线架空端口例外。 | [DeviceModelManagementService](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceModelManagementService.java)；[DevicePanelTemplateService](../../../../backend/src/main/java/com/smartpatch/panel/rack/DevicePanelTemplateService.java)；[Rj45PortDetector](../../../../backend/src/main/java/com/smartpatch/panel/rack/Rj45PortDetector.java) |
| SYS-11 | 配置端口 | CURRENT | ports.id 内部主键；ports.port_id 设备内正整数编号；model_port_id 关联型号布局。SNMP ifIndex 不等于面板编号。 | [PortOverviewService](../../../../backend/src/main/java/com/smartpatch/panel/service/PortOverviewService.java)；[SwitchSnmpBindingService](../../../../backend/src/main/java/com/smartpatch/panel/service/SwitchSnmpBindingService.java)；[backend/src/main/resources/db/final-schema/V13__switch_logical_and_observed_port_boundary.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql) |
| SYS-12 | 端口查询与 LED | CURRENT | 端口概览从配置端口出发，合并规划和观测；LED 受控下发并等待 response；不提供任意端口 CRUD 作为正式入口。 | [PortOverviewController](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewController.java)；[PortOverviewRealtimeController](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewRealtimeController.java)；[ControlInterfaceTestService](../../../../backend/src/main/java/com/smartpatch/panel/service/ControlInterfaceTestService.java) |
| SYS-13 | 手工/静态规划链路 | CURRENT | planned_port_links 只允许交换机↔配线架；MANUAL 可后补信息点及移动端点，STATIC 来自严格导入；端口占用与关联校验。 | [PortTopologyService](../../../../backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java)；[TemplateExcelImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java) |
| SYS-14 | 规划链路联合核验 | CURRENT | RFID 配线架端观测 + 绑定交换机 SNMP 观测，新鲜度和 UNKNOWN/PENDING 等状态；不证明精确实际跳线端口对。 | [PlannedLinkVerificationService](../../../../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationService.java)；[PlannedLinkVerificationWorker](../../../../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationWorker.java) |
| SYS-15 | 精确实际/动态链路旧方案 | LEGACY | 旧 links/dynamic_links/link_comparisons 在 V8 删除；actual_port_links 仍保留结构但未找到当前 Java 读写引用；不能作为当前实际拓扑来源。 | [backend/src/main/resources/db/final-schema/V8__p2_menu_cleanup_and_snmp_mac_scan.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)；[backend/src/main/resources/db/final-schema/V1__final_schema.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql) |
| SYS-16 | 信息点 | CURRENT | info_points + 一对一 profile，房间/地图定位、IP/MAC/联系人、静态期望链路、二维码和移动详情；扫码详情不等于完整巡检流程。 | [InfoPointController](../../../../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java)；[MobileInfoPointController](../../../../backend/src/main/java/com/smartpatch/panel/controller/MobileInfoPointController.java)；[TemplateExcelImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java) |
| SYS-17 | MQTT 连接/配置 | CURRENT | Paho MQTT v3 客户端；单活动数据库配置、启动环境同步、配置重载、首次连接失败定时重试、建立连接后自动重连。 | [PahoMqttGateway](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/PahoMqttGateway.java)；[MqttClientConfigService](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttClientConfigService.java)；[MqttEnvironmentConfigBootstrap](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttEnvironmentConfigBootstrap.java) |
| SYS-18 | MQTT 入站可靠性 | CURRENT | 收件箱先持久化原始报文；Topic/信封验证、精确租户/DTU身份、未知DTU等待REGISTER后重放；错误保留。 | [MqttInboundMessageStore](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttInboundMessageStore.java)；[MqttInboundMessageService](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttInboundMessageService.java)；[MqttProtocolValidator](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)；[MqttMessageProcessor](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java) |
| SYS-19 | MQTT 指令/广播 | CURRENT | control、发现与配置广播、命令响应关联、状态主题查询完成、超时持久化；发布成功不等于硬件完成。 | [CommandMqttService](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/CommandMqttService.java)；[MqttBroadcastService](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java)；[MqttStatusCommandTracker](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttStatusCommandTracker.java)；[MqttCommandTimeoutService](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttCommandTimeoutService.java) |
| SYS-20 | APPLY_DTU_CONFIG 产品入口 | PARTIAL | 校验器和协议包含该命令，但正式测试入口八命令集合不包含它；未发现专用前端入口，通用命令入口可达性留第二阶段。 | [MqttProtocolValidator](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)；[ControlInterfaceTestService](../../../../backend/src/main/java/com/smartpatch/panel/service/ControlInterfaceTestService.java) |
| SYS-21 | DTU 平台台账/监控 | CURRENT | dtu_controllers 身份 customer_id + code；REGISTER/心跳/在线状态、环境与系统指标分表、趋势和主动查询。 | [MqttMessageProcessor](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)；[DtuPresenceService](../../../../backend/src/main/java/com/smartpatch/panel/service/DtuPresenceService.java)；[OpsMonitorController](../../../../backend/src/main/java/com/smartpatch/panel/controller/OpsMonitorController.java) |
| SYS-22 | 智能配线架平台侧 | CURRENT | DTU 下 panel、原始端口RFID事实、物理/合规状态、告警、期望映射与版本响应闭环；组级型号策略。 | [MqttMessageProcessor](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)；[NmsMappingSyncService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMappingSyncService.java)；[DeviceManagementService](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java) |
| SYS-23 | DTU/配线架固件及 RFID 硬件 | UNKNOWN | 仓库未发现固件工程、串口驱动或硬件验收记录；协议描述不能证明节点检测、读卡、LED和重启现场可用。 | [docs/线架系统功能需求与MQTT协议设计.md](../../../线架系统功能需求与MQTT协议设计.md) |
| SYS-24 | RS485 级联平台侧 | CURRENT | 保存上报 address/position/online，投影到 nms_dtu_rs485_nodes，提供拓扑查询；平台不直接运行 Modbus 主站。 | [MqttMessageProcessor](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)；[NmsTopologyService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsTopologyService.java) |
| SYS-25 | RS485/MODBUS-RTU 设备侧 | UNKNOWN | 协议规定单总线、9600/8N1、寄存器和0x40–0x44地址发现分配；本仓库无设备端实现可验证。 | [docs/线架系统功能需求与MQTT协议设计.md](../../../线架系统功能需求与MQTT协议设计.md) |
| SYS-26 | 光纤48芯硬件方案 | UNKNOWN | 文档描述两组逻辑24口；没有足够固件/现场证据证明现有硬件实现，不与已下线光缆GIS模块混同。 | [docs/线架系统功能需求与MQTT协议设计.md](../../../线架系统功能需求与MQTT协议设计.md) |
| SYS-27 | 交换机管理与 SNMP | CURRENT | 手工配置交换机，SNMP4J v1/v2c 读取接口/MAC；配置端口与观测接口分离且唯一物理绑定后才合并。 | [Snmp4jNmsSwitchCollector](../../../../backend/src/main/java/com/smartpatch/panel/service/snmp/Snmp4jNmsSwitchCollector.java)；[NmsSnmpPollingService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)；[SwitchSnmpBindingService](../../../../backend/src/main/java/com/smartpatch/panel/service/SwitchSnmpBindingService.java) |
| SYS-28 | SNMPv3 | UNKNOWN | 当前 Collector 明确只接受 v1/v2c；未找到足够证据确认v3仍是有效规划，不推断支持或排期。 | [Snmp4jNmsSwitchCollector](../../../../backend/src/main/java/com/smartpatch/panel/service/snmp/Snmp4jNmsSwitchCollector.java) |
| SYS-29 | SNMP 扫描 | CURRENT | IPv4范围筛选已配置交换机，异步真实采集与失败计数、结果存储；不是扫描全网自动建资产。 | [SnmpMacScanService](../../../../backend/src/main/java/com/smartpatch/panel/service/SnmpMacScanService.java)；[SnmpMacScanWorker](../../../../backend/src/main/java/com/smartpatch/panel/service/SnmpMacScanWorker.java)；[ScanController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ScanController.java) |
| SYS-30 | MAC 监控 | CURRENT | 规划端口与登记MAC为基线，真实快照驱动变化/移动/漂移/丢失等事件，策略与恢复/关闭；旧关系表不作为新分析基线。 | [NmsMacMonitoringService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMacMonitoringService.java)；[NmsMacMonitorController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsMacMonitorController.java) |
| SYS-31 | SSH/VCT 平台执行 | CURRENT | SSHJ、固定主机指纹、AES-GCM密码、影响确认、每交换机任务互斥、恢复调度、CLI结果和原始证据；Huawei/H3C/Cisco适配。 | [NmsVctService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsVctService.java)；[NmsVctWorker](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/NmsVctWorker.java)；[SshjSwitchCliClient](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/SshjSwitchCliClient.java)；[VctVendorProfile](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/VctVendorProfile.java)；[VctResultParser](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/VctResultParser.java) |
| SYS-32 | VCT 实机兼容性 | UNKNOWN | 本轮没有真实交换机执行；厂商适配器存在不证明所有机型/固件支持，更不等于线缆认证。 | [docs/regression/spp-operations-snmp-scan.md](../../../regression/spp-operations-snmp-scan.md) |
| SYS-33 | OTA 平台侧 | CURRENT | 固件上传/解析、DTU选择、单台/批量升级与状态/响应/版本确认；需可被DTU访问的HTTP(S)文件。 | [NmsDtuPortalController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java)；[frontend/src/pages/FirmwareUpgradePage.vue](../../../../frontend/src/pages/FirmwareUpgradePage.vue)；[MqttMessageProcessor](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java) |
| SYS-34 | OTA 固件下载安装/回退 | UNKNOWN | 平台有下发与结果跟踪；设备实际安装、断电恢复及回退不在本仓库证据内。 | [docs/线架系统功能需求与MQTT协议设计.md](../../../线架系统功能需求与MQTT协议设计.md) |
| SYS-35 | Excel 导入/导出 | CURRENT | 信息点15列、静态链路18列，xlsx/xls校验与预览；行事务提交允许部分成功，不是整文件原子；导出使用当前模板。 | [TemplateExcelImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)；[TemplateImportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/TemplateImportController.java)；[ImportExportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java) |
| SYS-36 | CAD 楼栋导入 | CURRENT | 选已有楼栋 → 异步ASCII DXF候选 → 复核/三点配准/合并/补录 → 版本检查和事务发布；不自动创建楼栋或静默覆盖人工坐标。 | [CadImportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java)；[CadImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)；[CadImportWorker](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)；[frontend/src/pages/CadImportPage.vue](../../../../frontend/src/pages/CadImportPage.vue) |
| SYS-37 | cad-converter | CURRENT | Python标准库DXF解析、块变换、楼层/图框/点候选、SVG；embedded进程或HTTP共享文件路径模式；错误及资源限制明确。 | [cad-converter/app.py](../../../../cad-converter/app.py)；[cad-converter/Dockerfile](../../../../cad-converter/Dockerfile)；[CadImportWorker](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java) |
| SYS-38 | DWG/通用GIS CAD | LEGACY | 原GIS/CAD管线与表已退役，当前只恢复楼栋ASCII DXF；DWG开关不构成DWG解析实现，二进制DXF明确拒绝。 | [backend/src/main/resources/db/final-schema/V8__p2_menu_cleanup_and_snmp_mac_scan.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)；[CadImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)；[cad-converter/app.py](../../../../cad-converter/app.py) |
| SYS-39 | 告警/工单/服务中心 | CURRENT | 告警事实与处置时间线，告警转工单、派单/处理/关闭、指令只读聚合查询；仍需检查兼容写接口权限语义。 | [AlertCenterController](../../../../backend/src/main/java/com/smartpatch/panel/controller/AlertCenterController.java)；[WorkOrderActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java)；[ServiceCommandQueryService](../../../../backend/src/main/java/com/smartpatch/panel/service/ServiceCommandQueryService.java) |
| SYS-40 | 报表与邮件 | CURRENT | 数据库聚合、Excel导出、下钻；SMTP配置和通知成功/失败记录。不能把有限报表接口称作任意分析引擎。 | [ReportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)；[NotificationService](../../../../backend/src/main/java/com/smartpatch/panel/phase2/NotificationService.java) |
| SYS-41 | 独立巡检/智能分析/集成/光缆GIS | LEGACY | V8删表、路由重定向；README仍有旧实现描述，见冲突线索。 | [backend/src/main/resources/db/final-schema/V8__p2_menu_cleanup_and_snmp_mac_scan.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)；[frontend/src/router/index.ts](../../../../frontend/src/router/index.ts) |
| SYS-42 | 认证/角色 | CURRENT | JWT、BCrypt、首次改密、数据库用户短缓存和失效；用户管理本期admin/ADMIN，代码兼容OPERATOR角色。不能推断所有资源具有租户权限隔离。 | [SecurityConfig](../../../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)；[JwtAuthenticationFilter](../../../../backend/src/main/java/com/smartpatch/panel/security/JwtAuthenticationFilter.java)；[CustomUserDetailsService](../../../../backend/src/main/java/com/smartpatch/panel/security/CustomUserDetailsService.java)；[UserController](../../../../backend/src/main/java/com/smartpatch/panel/controller/UserController.java) |
| SYS-43 | 鉴权覆盖完整性 | PARTIAL | /api/mobile/**、/uploads/**、/ws/** 放行；WebSocket按origin与rackId订阅，未见JWT握手校验；通用CRUD读写需第二阶段专项核查。 | [SecurityConfig](../../../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)；[WebSocketConfig](../../../../backend/src/main/java/com/smartpatch/panel/config/WebSocketConfig.java)；[RackEventWebSocketHandler](../../../../backend/src/main/java/com/smartpatch/panel/rack/RackEventWebSocketHandler.java)；[GenericCrudService](../../../../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java) |
| SYS-44 | 本地文件存储 | CURRENT | 实际StorageService实现为本地上传；后端与转换器通过共享目录访问，上传与下载由后端/代理提供。 | [LocalStorageService](../../../../backend/src/main/java/com/smartpatch/panel/service/impl/LocalStorageService.java)；[frontend/nginx.conf](../../../../frontend/nginx.conf)；[docker-compose.yml](../../../../docker-compose.yml) |
| SYS-45 | MinIO 对象存储接入 | PLANNED | Compose有MinIO服务和环境变量，但MinioStorageService非Bean且store抛UnsupportedOperationException。 | [MinioStorageService](../../baseline-2026-09-09/sources/MinioStorageService.previous.java)；[docker-compose.yml](../../../../docker-compose.yml) |
| SYS-46 | Docker部署与打包 | CURRENT | Compose七服务，Broker为可选profile；镜像构建/打包/重部署脚本、持久化卷与Nginx代理；本轮未运行Docker。 | [docker-compose.yml](../../../../docker-compose.yml)；[scripts/package-deployment.sh](../../../../scripts/package-deployment.sh)；[scripts/build-and-redeploy.sh](../../../../scripts/build-and-redeploy.sh) |
| SYS-47 | Windows 原生生产部署 | PLANNED | 存在未提交Caddy/服务化设计；未发现对应完整部署脚本与配置，不能当成现行交付方式。 | [docs/superpowers/specs/2026-09-08-windows-native-deployment-design.md](../../designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md)；[docs/WINDOWS_SETUP.md](../../../WINDOWS_SETUP.md) |
| SYS-48 | 自动化测试/CI | CURRENT | JUnit/Mockito及安全/迁移文本测试、Vitest、vue-tsc+Vite、Python unittest；CI含治理/后端/前端，未包含CAD Python测试任务。 | [.github/workflows/ci.yml](../../../../.github/workflows/ci.yml)；[frontend/package.json](../../../../frontend/package.json)；[cad-converter/test_app.py](../../../../cad-converter/test_app.py) |
| SYS-49 | 真实环境验收 | UNKNOWN | 本轮未启动数据库/后端整栈/浏览器/容器、未访问MQTT或设备；迁移执行与硬件验收不能由单元测试替代。 | [docs/regression/README.md](../../../regression/README.md) |
| SYS-50 | 遗留关系/健康底层服务 | PARTIAL | nms_port_relations、服务健康和关联调度仍有代码引用；部分产品入口已移除，完整保留理由与最终定位尚需第二阶段确认。 | [NmsCorrelationService历史副本](../sources/NmsCorrelationService.previous.java)；[NmsTopologyService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsTopologyService.java)；[NmsServiceHealthService](../../../../backend/src/main/java/com/smartpatch/panel/nms/NmsServiceHealthService.java) |

## 4. 已核查的主要数据流

- **人工资源**：Vue 页面 → Axios `/api` → 专用 Controller/Service → PostgreSQL；通用 CRUD 仍通过 ResourceRegistry 白名单存在，不能仅按侧栏判断暴露接口。
- **设备观测**：Broker → PahoMqttGateway → MqttInboundMessageService/Store → MqttMessageProcessor → DTU/Panel/端口事实与指标 → 查询/实时通知。REGISTER 建立身份后重放等待消息。
- **设备控制**：正式页面或测试入口 → 控制/映射/OTA服务 → commands/审计 → Gateway发布 → response 或规定状态主题 → 完成/失败/超时。四类查询与普通 response 命令不是同一种完成方式。
- **交换机**：devices配置 → SNMP目标/Collector → nms_switch_ports观测 + nms_mac_snapshots → 唯一物理端口绑定 → MAC分析及规划核验。VCT走独立SSH执行器，不走SNMP模拟结果。
- **规划链路**：配置端口 → planned_port_links → RFID + SNMP联合核验 → planned_link_verifications → 机柜/信息点/端口视图。静态导入同时维护 static_links 及节点/段。
- **CAD**：上传文件落本地 → CAD任务/解析令牌 → Python（HTTP传共享路径或子进程）→ 候选表和SVG → 管理员复核版本 → 单事务发布楼层/房间/底图/信息点/来源绑定。上传阶段不发布业务资源。

## 5. 数据与接口边界摘要

### 5.1 对象映射

| 业务对象 | 当前表/字段 | 不能混同的概念 |
|---|---|---|
| Building / Floor / Room | buildings / floors / rooms | floors.floor_no 不是 floors.code；DB外键可空不等于业务界面允许无归属 |
| Cabinet / U | racks.capacity_u；devices.rack_id/start_u/u_height | U不是独立实体表；机柜属于房间，上架高度由型号决定 |
| DeviceModel / Device | device_models / devices | 型号模板不是现场资产；MQTT身份与手工ID唯一性不同 |
| Port | ports / device_model_ports | 实例主键、业务端口编号、型号位置不可互换 |
| Switch observation | nms_switches / nms_switch_ports | 观测ifIndex不能当作设备端口编号 |
| DTU / PatchPanel | dtu_controllers / dtu_panels / nms_patch_panels / devices | 多个投影表不代表多套独立业务身份 |
| RFID / mapping | dtu_port_states / nms_patch_panel_ports / 映射命令目标 | 原始物理状态、合规判断、期望映射和已确认映射分别处理 |
| Link | planned_port_links / planned_link_verifications / static_links及nodes/segments | 规划、静态基线、核验证据不等于精确实际线对 |
| InformationPoint | info_points / info_point_profiles | 登记MAC与SNMP观测MAC分离 |
| RS485 | nms_dtu_rs485_nodes | 上报拓扑不是平台直接执行Modbus |
| CAD | cad_import_* / cad_*_candidates / cad_publish_batches / cad_entity_bindings | V8删旧CAD，V14/V16重建的是另一套楼栋候选发布模型 |

### 5.2 MQTT 与设备边界

根Topic来自运行配置（默认 `线架系统`）。MqttTopicRouter 识别：

- `{root}/{customer_id}/dtu/{dtu_id}/{register|status|control|response}`
- `{root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/{event|alarm|status}`
- `{root}/{customer_id}/jumper/{dtu_id}/status`
- `{root}/{customer_id}/env/{dtu_id}/sensor`
- `{root}/broadcast/dtu/{discover|config}`

信封为 `msg_id/timestamp/dtu_id/type/payload`，Topic租户与DTU身份参与校验；LWT特例、字段必填、端口范围与命令params由 MqttProtocolValidator 分支决定。这里列的是接口族，不宣称已完成协议逐字段一致性核查。

DTU/配线架之间的9600/8N1、Modbus寄存器、RFID/LED、地址分配是协议定义的设备侧责任；仓库实现通过MQTT对接这些结果与控制意图。

### 5.3 配置与部署事实

- Java/Python/前端三个运行模块，Compose还有 PostgreSQL 16、Redis 7、Mosquitto 2、MinIO 与 Nginx；Redis依赖存在不代表用户详情短缓存采用Redis，后者是进程内缓存。
- SNMP周期采集默认 `APP_NMS_SNMP_ENABLED=false`；VCT密码密钥默认空，配置存在不等于能力已启用。
- 一般上传限制20 MiB；CAD单文件256 MiB；Spring请求260 MB、Nginx 260m；转换器HTTP请求是路径参数JSON，限制65536字节，不是DXF文件体限制。
- 本地CAD默认 `embedded` 并调用 `python3`；Compose默认HTTP转换器且共享上传路径。转换过程限制600秒、输出32 MiB，HTTP转换器有并发槽限制。
- 本轮只核查版本化配置和源码默认值，未读取私密凭据、数据目录或线上环境变量；“实际线上生效配置”状态为UNKNOWN。

## 6. 本轮验证

| 检查 | 本轮结果 | 证据边界 |
|---|---|---|
| `cd backend && mvn -q test` | 退出0；99个本轮更新的Surefire报告，401 tests，0 failures/errors/skipped | 单元/MockMvc/静态迁移测试，不是实际PostgreSQL迁移成功 |
| `cd frontend && npm test` | 18文件、136测试通过 | Vitest工具/状态逻辑，不是浏览器整页E2E |
| `cd frontend && npm run build` | vue-tsc与Vite通过 | 单JS包约3.39 MB，产生大于500 kB chunk警告 |
| `python3 -m unittest discover -s cad-converter -p 'test_*.py'` | 12测试通过 | 小型测试输入；未重跑现场DXF样例或HTTP容器链路 |
| Docker / psql | 当前PATH未找到命令 | 未启动整栈或迁移数据库，不替用户安装或修改环境 |
| 设备/MQTT/SMTP/浏览器验收 | 未执行 | 不发送控制命令，不把历史记录称作本次验收 |

测试原始日志保留在本机 `/tmp/spp-baseline-{backend-test,frontend-test,frontend-build,cad-test}.log`，非仓库交付文件。报告检查了退出码并按本轮修改时间排除历史Surefire XML，不把日志中测试故意触发的异常堆栈当作测试失败。未修改源代码，因此不为文档新增业务测试。

## 7. 第一阶段发现的冲突线索（不是第二阶段完整对照表）

| 线索 | 双方证据 | 当前处理 |
|---|---|---|
| 核心文档仍称设备ID全局唯一 | PROJECT_CORE第6.1节；V1中uk_devices_manual_device_id与uk_devices_mqtt_identity采用不同唯一键；rack-management已描述MQTT分域 | 保留冲突，第二阶段检查全部创建/导入/查询路径，不自行统一 |
| README同时声称巡检下线和已实现扫码巡检 | README当前菜单段与“报表、工单、巡检与集成”段；V8删inspection表，router重定向；MobileInfoPointController仅详情 | 不把历史巡检功能计入CURRENT |
| 文档称历史迁移V1–V44 | PROJECT_CORE/README；磁盘db/migration另有V45 | 明确当前目录数量，不修改旧描述 |
| 7.10新增APPLY_DTU_CONFIG与“除OTA外八种”描述不一致 | 协议命令表10种；Validator有APPLY_DTU_CONFIG；ControlInterfaceTestService集合8种 | 标记入口PARTIAL，保留产品范围决策待核查 |
| “业务数据租户隔离”范围不清 | MQTT有租户过滤；buildings等无customer_id；GenericCrudService查询无统一用户租户谓词 | 不扩称整个REST系统为多租户权限系统 |
| 已登录/受控叙述与兼容接口边界 | SecurityConfig放行/ws/**，WebSocketConfig只配origin，RackEventWebSocketHandler按rackId订阅；通用CRUD仍注册DTU等资源 | 第二阶段按具体路径列权限/返回字段证据，不能宣称所有入口已封闭 |
| 历史NMS关系不再作为主链路但仍被执行 | 新MAC分析使用规划基线；NmsCorrelationService仍定时写nms_port_relations，InfoPointController等仍引用 | 不凭类名标为最终设计，也不笼统称已删除 |
| MinIO基础设施不等于存储接入 | Compose/配置存在；MinioStorageService抛未实现异常，README称预留 | 能力PLANNED；是否保留部署依赖待后续确认 |
| 旧GIS/DWG设计与新CAD恢复范围不同 | 2026-05-31设计、V8删除、V14/V16与CadImportService | 历史方案LEGACY；新楼栋DXF能力CURRENT |

优先核查项还包括：通用CRUD是否绕过专用身份/角色规则、敏感字段返回、前后端snake_case/camelCase与Map响应、报表过滤口径、API旧清单中已删除接口、全部资料的过期状态。以上没有在本阶段修复。

## 8. 历史资料处理建议

仅建议，不移动文件。第四阶段以确认后的CURRENT_STATE决定：

- `docs/superpowers/`旧实施过程、2026-06审查/API快照、被替代功能设计适合作为 `docs/archive/` 候选；新Windows设计应保持Planned，不能因目录名被自动归档。
- `docs/changes/` 保留变更证据；ADR逐条判定有效/部分替代/Superseded，不能整目录视为过期。
- 功能说明与回归清单保留作为专题引用；新的核心文件不重复复制其全部内容。
- 核心协议同时含设备硬件要求和平台API，需要保留原文证据并由新INTERFACES明确引用边界。
- 发布到 `frontend/public/docs/` 的帮助文档有实际页面消费者，归档前必须检查发布副本和链接，不能直接移动。
- 新AGENTS默认不读取archive；本轮不提前改写现有AGENTS及TASK_BOARD。

## 9. 文件级证据附录

以下为可复核索引，不把“文件存在”当作“功能实现”。历史材料/二进制文件中未逐条验证的内容保持UNKNOWN；正式逐句一致性分析是第二阶段。

### 9.1 当前迁移链

- CURRENT：[backend/src/main/resources/db/final-schema/V1__final_schema.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V2__dtu_panel_model_policy.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V3__mqtt_status_command_tracking.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V4__manual_planned_link_optional_info_point.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V5__planned_link_combined_verification.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V6__device_model_configuration_lifecycle.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V7__mqtt_port_state_and_mapping_delivery.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V8__p2_menu_cleanup_and_snmp_mac_scan.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V9__mqtt_command_and_broadcast_lifecycle.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V10__vct_cli_ssh_execution.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V11__alert_evidence_rules_and_timeline.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V12__device_panel_samples_and_2u_switch.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V13__switch_logical_and_observed_port_boundary.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V14__building_cad_import.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V15__cable_manager_device_type.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)
- CURRENT：[backend/src/main/resources/db/final-schema/V16__cad_review_evidence.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)

按CREATE/DROP顺序静态归纳的最终表名候选共 **93** 个（不是数据库introspection；约束/列以完整迁移为准）：

`actual_port_links`、`alert_events`、`alerts`、`app_user`、`buildings`、`cad_entity_bindings`、`cad_floor_candidates`、`cad_import_jobs`、`cad_import_layers`、`cad_import_sheets`、`cad_info_point_candidates`、`cad_publish_batches`、`cad_room_candidates`、`cad_symbol_mappings`、`command_logs`、`command_status_expectations`、`commands`、`device_brands`、`device_model_ports`、`device_models`、`devices`、`dtu_bindings`、`dtu_controllers`、`dtu_env_readings`、`dtu_heartbeats`、`dtu_panels`、`dtu_port_states`、`dtu_status_metric_readings`、`export_jobs`、`floor_plan_markers`、`floors`、`help_documents`、`import_failures`、`import_jobs`、`info_point_profiles`、`info_points`、`map_assets`、`mqtt_broadcast_operations`、`mqtt_broadcast_responses`、`mqtt_client_configs`、`mqtt_discovery_requests`、`mqtt_discovery_responses`、`mqtt_inbound_inbox`、`mqtt_messages`、`nms_alarm_actions`、`nms_alarm_push_records`、`nms_alert_rule_hit_facts`、`nms_alert_rule_hits`、`nms_customers`、`nms_dtu_rs485_nodes`、`nms_jumpers`、`nms_mac_analysis_runs`、`nms_mac_events`、`nms_mac_policies`、`nms_mac_policy_lists`、`nms_mac_snapshots`、`nms_mapping_sync_targets`、`nms_mib_profiles`、`nms_operation_logs`、`nms_patch_panel_event_facts`、`nms_patch_panel_ports`、`nms_patch_panels`、`nms_port_relations`、`nms_role_permissions`、`nms_scheduler_runs`、`nms_service_health`、`nms_switch_cli_configs`、`nms_switch_ports`、`nms_switches`、`nms_system_configs`、`nms_terminal_macs`、`nms_timeline_entries`、`nms_user_modes`、`nms_vct_jobs`、`nms_vct_test_records`、`notification_configs`、`notification_events`、`planned_link_verifications`、`planned_port_links`、`ports`、`qr_batch_jobs`、`racks`、`report_snapshots`、`rooms`、`scan_jobs`、`scan_results`、`screen_configs`、`snmp_profiles`、`static_link_nodes`、`static_link_segments`、`static_links`、`work_order_logs`、`work_orders`。

### 9.2 Controller 接口入口索引

按源码注解抽取类级基路径；无类级路径的控制器需直接查看方法路径。方法数只是声明数量，不是展开后的唯一URL数量；通配资源需结合ResourceRegistry。此处不代替第二阶段API契约表。

| Controller | 类级入口 | HTTP方法注解数 |
|---|---|---|
| [AlarmAliasController](../../../../backend/src/main/java/com/smartpatch/panel/controller/AlarmAliasController.java) | "/api/alarms" | 7 |
| [AlertCenterController](../../../../backend/src/main/java/com/smartpatch/panel/controller/AlertCenterController.java) | "/api/alerts" | 12 |
| [AuthController](../../../../backend/src/main/java/com/smartpatch/panel/controller/AuthController.java) | "/api/auth" | 3 |
| [BuildingController](../../../../backend/src/main/java/com/smartpatch/panel/controller/BuildingController.java) | "/api/buildings" | 3 |
| [CadImportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java) | "/api/cad/imports" | 9 |
| [CommandActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java) | "/api/commands" | 2 |
| [ControlInterfaceTestController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ControlInterfaceTestController.java) | "/api/system/control-interface-test" | 4 |
| [DashboardController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DashboardController.java) | "/api/dashboard" | 1 |
| [DeviceBrandController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DeviceBrandController.java) | "/api/system/device-brands" | 4 |
| [DeviceController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DeviceController.java) | "/api/devices" | 8 |
| [DeviceModelManagementController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DeviceModelManagementController.java) | "/api/device-model-management" | 5 |
| [DeviceTemplateActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DeviceTemplateActionController.java) | "/api/device-models" | 12 |
| [DtuActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DtuActionController.java) | "/api/dtus" | 1 |
| [FloorController](../../../../backend/src/main/java/com/smartpatch/panel/controller/FloorController.java) | "/api/floors" | 9 |
| [HealthController](../../../../backend/src/main/java/com/smartpatch/panel/controller/HealthController.java) | "/api/health" | 1 |
| [ImportExportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java) | "/api" | 1 |
| [InfoPointController](../../../../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java) | "/api/info-points" | 10 |
| [MapController](../../../../backend/src/main/java/com/smartpatch/panel/controller/MapController.java) | "/api/maps" | 4 |
| [MobileInfoPointController](../../../../backend/src/main/java/com/smartpatch/panel/controller/MobileInfoPointController.java) | "/api/mobile" | 1 |
| [MqttBroadcastController](../../../../backend/src/main/java/com/smartpatch/panel/controller/MqttBroadcastController.java) | "/api/mqtt/broadcast" | 5 |
| [NmsDtuPortalController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java) | "/api/dtus" | 17 |
| [NmsMacMonitorController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsMacMonitorController.java) | "/api/nms-mac" | 6 |
| [NmsPatchPanelPortalController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsPatchPanelPortalController.java) | 方法级路径 | 5 |
| [NmsSwitchPortalController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsSwitchPortalController.java) | 方法级路径 | 9 |
| [NmsVctController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java) | "/api/nms-vct" | 9 |
| [OpsMonitorController](../../../../backend/src/main/java/com/smartpatch/panel/controller/OpsMonitorController.java) | "/api/ops-monitor" | 4 |
| [Phase2CrudController](../../../../backend/src/main/java/com/smartpatch/panel/controller/Phase2CrudController.java) | "/api/phase2" | 5 |
| [Phase2DashboardController](../../../../backend/src/main/java/com/smartpatch/panel/controller/Phase2DashboardController.java) | "/api/dashboard" | 1 |
| [Phase3CrudController](../../../../backend/src/main/java/com/smartpatch/panel/controller/Phase3CrudController.java) | "/api/phase3" | 5 |
| [PortController](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortController.java) | "/api/ports" | 3 |
| [PortOverviewController](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewController.java) | "/api/port-overview" | 7 |
| [PortOverviewRealtimeController](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewRealtimeController.java) | "/api/port-overview/events" | 1 |
| [QrBatchController](../../../../backend/src/main/java/com/smartpatch/panel/controller/QrBatchController.java) | "/api/qrcodes" | 2 |
| [RackController](../../../../backend/src/main/java/com/smartpatch/panel/controller/RackController.java) | "/api/racks" | 7 |
| [RackTopologyController](../../../../backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java) | "/api/racks/{rackId}" | 13 |
| [ReportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java) | "/api/reports" | 3 |
| [RoomController](../../../../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java) | "/api/rooms" | 3 |
| [ScanController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ScanController.java) | "/api/scan-jobs" | 4 |
| [ScreenController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ScreenController.java) | "/api/screen" | 4 |
| [SearchController](../../../../backend/src/main/java/com/smartpatch/panel/controller/SearchController.java) | "/api/search" | 2 |
| [ServiceCommandQueryController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ServiceCommandQueryController.java) | "/api/service/commands" | 2 |
| [SystemMqttConfigController](../../../../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java) | "/api/system/mqtt-configs" | 6 |
| [TemplateImportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/TemplateImportController.java) | "/api" | 6 |
| [UserController](../../../../backend/src/main/java/com/smartpatch/panel/controller/UserController.java) | "/api/users" | 5 |
| [WebPortalCompatibilityController](../../../../backend/src/main/java/com/smartpatch/panel/controller/WebPortalCompatibilityController.java) | 方法级路径 | 18 |
| [WorkOrderActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java) | 方法级路径 | 5 |

### 9.3 项目文档全量文件索引

“资料角色”仅区分用途：CURRENT候选仍须逐事实核查；历史记录的内容有效性UNKNOWN不能用作当前能力证明；不是简单按日期判定其所有内容失效。列出目录内全部文件（忽略OS元数据），包含未提交资料。二进制/图片仅盘点存在性，未做内容验真。

| 文件 | 资料角色/内容判定 | 标题或类型 |
|---|---|---|
| [AGENTS.md](../../baseline-2026-09-09/AGENTS.previous.md) | CURRENT工作入口；本次阶段边界优先 | AGENTS.md |
| [CONTRIBUTING.md](../../../../CONTRIBUTING.md) | 参考/发布资料；逐项有效性待核查 | 参与开发 |
| [README.md](../../../../README.md) | CURRENT候选描述；存在过期混合风险 | smart-patch-panel |
| [docs/2026-06-09-full-requirements-gap-analysis.md](../../reference/2026-06-09-full-requirements-gap-analysis.md) | 历史审查快照；非当前事实 | smart-patch-panel 完整需求差距分析 |
| [docs/2026-06-23-backend-api-list.md](../../reference/2026-06-23-backend-api-list.md) | 历史审查快照；非当前事实 | 后端 REST API 清单 |
| [docs/2026-06-23-linkpanel-web-frontend-precheck.md](../../reference/2026-06-23-linkpanel-web-frontend-precheck.md) | 历史审查快照；非当前事实 | LinkPanel NMS 前端 WEB 门户前置审查报告 |
| [docs/2026-06-23-mqtt-and-web-api-final-check.md](../../reference/2026-06-23-mqtt-and-web-api-final-check.md) | 历史审查快照；非当前事实 | MQTT 规范与 WEB 门户 API 最终核对记录 |
| [docs/2026-06-23-nms-dtu-switch-gap-and-completion.md](../../reference/2026-06-23-nms-dtu-switch-gap-and-completion.md) | 历史审查快照；非当前事实 | NMS 与 DTU / 交换机实现审查与完成记录 |
| [docs/CAD-DXF文件交付与系统处理说明（B级）.docx](../../../CAD-DXF文件交付与系统处理说明（B级）.docx) | UNKNOWN：二进制/附件内容待核查 | .docx |
| [docs/DECISIONS.md](../../baseline-2026-09-09/DECISIONS.md) | CURRENT候选描述；存在过期混合风险 | Decisions |
| [docs/FEATURES.md](../../../PROJECT_CORE.md) | CURRENT候选描述；存在过期混合风险 | 功能说明索引 |
| [docs/IODemo.xls](../../../IODemo.xls) | UNKNOWN：二进制/附件内容待核查 | .xls |
| [docs/PROJECT_CORE.md](../../baseline-2026-09-09/PROJECT_CORE.md) | CURRENT候选描述；存在过期混合风险 | smart-patch-panel 项目核心文档 |
| [docs/TASK_BOARD.md](../../baseline-2026-09-09/TASK_BOARD.md) | 历史完成/验证流水；非本轮结果 | Task Board |
| [docs/WINDOWS_SETUP.md](../../../WINDOWS_SETUP.md) | 参考/发布资料；逐项有效性待核查 | Windows 本地开发与权限说明 |
| [docs/changes/2026-07-23-system-resource-management.md](../../../changes/2026-07-23-system-resource-management.md) | 历史变更证据；现行有效性UNKNOWN | 系统与资源管理集中交付 |
| [docs/changes/2026-07-24-repository-governance.md](../../../changes/2026-07-24-repository-governance.md) | 历史变更证据；现行有效性UNKNOWN | 仓库协作与知识治理 |
| [docs/changes/2026-07-25-operations-building-digital-twin.md](../../../changes/2026-07-25-operations-building-digital-twin.md) | 历史变更证据；现行有效性UNKNOWN | 综合运营大屏楼栋数字孪生重构 |
| [docs/changes/2026-07-26-deployment-source-package.md](../../../changes/2026-07-26-deployment-source-package.md) | 历史变更证据；现行有效性UNKNOWN | 服务器源码部署包 |
| [docs/changes/2026-07-26-information-point-marker-persistence.md](../../../changes/2026-07-26-information-point-marker-persistence.md) | 历史变更证据；现行有效性UNKNOWN | 信息点创建后图标不显示修复 |
| [docs/changes/2026-07-26-secondary-menu-page-layout.md](../../../changes/2026-07-26-secondary-menu-page-layout.md) | 历史变更证据；现行有效性UNKNOWN | 二级菜单页面标题统一 |
| [docs/changes/2026-07-29-mqtt-system-config-runtime.md](../../../changes/2026-07-29-mqtt-system-config-runtime.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 系统配置环境同步与联通测试 |
| [docs/changes/2026-07-30-dtu-monitor-discovery.md](../../../changes/2026-07-30-dtu-monitor-discovery.md) | 历史变更证据；现行有效性UNKNOWN | DTU监控大屏主动发现入口 |
| [docs/changes/2026-07-31-compose-mqtt-broker-profile.md](../../../changes/2026-07-31-compose-mqtt-broker-profile.md) | 历史变更证据；现行有效性UNKNOWN | Compose 内置 MQTT Broker 容器开关 |
| [docs/changes/2026-07-31-dtu-custom-management.md](../../../changes/2026-07-31-dtu-custom-management.md) | 历史变更证据；现行有效性UNKNOWN | DTU监控大屏自定义 DTU 管理 |
| [docs/changes/2026-07-31-mqtt-config-edit-postgres-null-cast.md](../../../changes/2026-07-31-mqtt-config-edit-postgres-null-cast.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 配置编辑空密码 SQL 修复 |
| [docs/changes/2026-07-31-mqtt-config-optional-customer-id.md](../../../changes/2026-07-31-mqtt-config-optional-customer-id.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 配置租户 ID 改为选填 |
| [docs/changes/2026-07-31-mqtt-debug-logging.md](../../../changes/2026-07-31-mqtt-debug-logging.md) | 历史变更证据；现行有效性UNKNOWN | Backend MQTT 双向 DEBUG 日志 |
| [docs/changes/2026-07-31-mqtt-inbound-reliability.md](../../../changes/2026-07-31-mqtt-inbound-reliability.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 入站可靠性、未知 DTU 重放与发现闭环 |
| [docs/changes/2026-07-31-mqtt-password-edit-mask.md](../../../changes/2026-07-31-mqtt-password-edit-mask.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 配置编辑密码掩码 |
| [docs/changes/2026-08-01-auth-cache-monitor-refresh.md](../../../changes/2026-08-01-auth-cache-monitor-refresh.md) | 历史变更证据；现行有效性UNKNOWN | 认证用户短缓存与 DTU 监控分频刷新 |
| [docs/changes/2026-08-01-independent-navigation-help-scroll.md](../../../changes/2026-08-01-independent-navigation-help-scroll.md) | 历史变更证据；现行有效性UNKNOWN | 后台菜单与帮助文档独立滚动 |
| [docs/changes/2026-08-01-login-page-copy.md](../../../changes/2026-08-01-login-page-copy.md) | 历史变更证据；现行有效性UNKNOWN | 登录页系统名称与提示精简 |
| [docs/changes/2026-08-01-mqtt-single-active-runtime.md](../../../changes/2026-08-01-mqtt-single-active-runtime.md) | 历史变更证据；现行有效性UNKNOWN | MQTT Gateway 永久装配与单一运行配置 |
| [docs/changes/2026-08-02-container-timezone.md](../../../changes/2026-08-02-container-timezone.md) | 历史变更证据；现行有效性UNKNOWN | 2026-08-02 Compose 容器与宿主机时区统一 |
| [docs/changes/2026-08-02-dashboard-building-actions.md](../../../changes/2026-08-02-dashboard-building-actions.md) | 历史变更证据；现行有效性UNKNOWN | 2026-08-02 首页快捷操作与楼栋刷新布局 |
| [docs/changes/2026-08-02-device-model-rack-instance-port-alignment.md](../../../changes/2026-08-02-device-model-rack-instance-port-alignment.md) | 历史变更证据；现行有效性UNKNOWN | 设备型号、上架实例与机柜端口对齐 |
| [docs/changes/2026-08-02-floor-marker-legend-icons.md](../../../changes/2026-08-02-floor-marker-legend-icons.md) | 历史变更证据；现行有效性UNKNOWN | 楼层地图标记与图例图标统一 |
| [docs/changes/2026-08-02-ota-protocol-audit.md](../../../changes/2026-08-02-ota-protocol-audit.md) | 历史变更证据；现行有效性UNKNOWN | OTA 协议闭环审计与 manifest 模板 |
| [docs/changes/2026-08-02-rack-device-edit-button.md](../../../changes/2026-08-02-rack-device-edit-button.md) | 历史变更证据；现行有效性UNKNOWN | 机柜设备详情编辑按钮修复 |
| [docs/changes/2026-08-02-remove-default-rack-seed.md](../../../changes/2026-08-02-remove-default-rack-seed.md) | 历史变更证据；现行有效性UNKNOWN | 移除默认核心机柜种子数据 |
| [docs/changes/2026-08-02-system-config-firmware-page-cleanup.md](../../../changes/2026-08-02-system-config-firmware-page-cleanup.md) | 历史变更证据；现行有效性UNKNOWN | 2026-08-02 系统配置与固件升级页面精简 |
| [docs/changes/2026-08-03-rack-link-planning-and-identity.md](../../../changes/2026-08-03-rack-link-planning-and-identity.md) | 历史变更证据；现行有效性UNKNOWN | 设备与端口身份统一及链路规划闭环 |
| [docs/changes/2026-08-03-rack-planning-and-default-data-optimization.md](../../../changes/2026-08-03-rack-planning-and-default-data-optimization.md) | 历史变更证据；现行有效性UNKNOWN | 机柜 U 位、规划弹窗与默认业务数据优化 |
| [docs/changes/2026-08-04-mqtt-managed-device-assets-and-monitoring.md](../../../changes/2026-08-04-mqtt-managed-device-assets-and-monitoring.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 设备资产与 DTU 监控优化 |
| [docs/changes/2026-08-04-optional-environment-sensor-reading.md](../../../changes/2026-08-04-optional-environment-sensor-reading.md) | 历史变更证据；现行有效性UNKNOWN | 环境传感器可选采样时间处理 |
| [docs/changes/2026-08-04-secondary-title-dashboard-screen-assets.md](../../../changes/2026-08-04-secondary-title-dashboard-screen-assets.md) | 历史变更证据；现行有效性UNKNOWN | 二级标题、工作台与运营大屏数据优化 |
| [docs/changes/2026-08-05-control-interface-test.md](../../../changes/2026-08-05-control-interface-test.md) | 历史变更证据；现行有效性UNKNOWN | 7.10 控制接口测试入口 |
| [docs/changes/2026-08-07-control-interface-test-response.md](../../../changes/2026-08-07-control-interface-test-response.md) | 历史变更证据；现行有效性UNKNOWN | 控制接口测试展示 DTU 响应结果 |
| [docs/changes/2026-08-07-ops-monitor-trend-nav-and-heartbeat.md](../../../changes/2026-08-07-ops-monitor-trend-nav-and-heartbeat.md) | 历史变更证据；现行有效性UNKNOWN | DTU 监控趋势窗口导航与 7.4 心跳更新 |
| [docs/changes/2026-08-09-final-database-schema-baseline.md](../../../changes/2026-08-09-final-database-schema-baseline.md) | 历史变更证据；现行有效性UNKNOWN | 全新环境最终数据库基线 |
| [docs/changes/2026-08-09-information-point-import-export-alignment.md](../../../changes/2026-08-09-information-point-import-export-alignment.md) | 历史变更证据；现行有效性UNKNOWN | 信息点导入导出 15 列对齐 |
| [docs/changes/2026-08-09-mqtt-config-create-and-trend-nav.md](../../../changes/2026-08-09-mqtt-config-create-and-trend-nav.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 配置新增修复与趋势导航去文字 |
| [docs/changes/2026-08-09-static-link-import-planning-alignment.md](../../../changes/2026-08-09-static-link-import-planning-alignment.md) | 历史变更证据；现行有效性UNKNOWN | 静态链路导入与规划创建统一 |
| [docs/changes/2026-08-10-device-management-dtu-panel-topology.md](../../../changes/2026-08-10-device-management-dtu-panel-topology.md) | 历史变更证据；现行有效性UNKNOWN | DTU 配线架关系与设备管理双视图 |
| [docs/changes/2026-08-10-rack-link-status-command-reconciliation.md](../../../changes/2026-08-10-rack-link-status-command-reconciliation.md) | 历史变更证据；现行有效性UNKNOWN | 机柜链路状态与7.10状态响应闭环 |
| [docs/changes/2026-08-11-device-management-floor-query.md](../../../changes/2026-08-11-device-management-floor-query.md) | 历史变更证据；现行有效性UNKNOWN | 修复设备管理楼层字段查询 |
| [docs/changes/2026-08-11-rack-device-selection-cascade.md](../../../changes/2026-08-11-rack-device-selection-cascade.md) | 历史变更证据；现行有效性UNKNOWN | 机柜上架设备三级筛选 |
| [docs/changes/2026-08-11-rack-planning-dialog-design.md](../../../changes/2026-08-11-rack-planning-dialog-design.md) | 历史变更证据；现行有效性UNKNOWN | 创建规划弹窗按确认样张重构 |
| [docs/changes/2026-08-12-device-model-port-management-integration.md](../../../changes/2026-08-12-device-model-port-management-integration.md) | 历史变更证据；现行有效性UNKNOWN | 设备型号与端口管理合并 |
| [docs/changes/2026-08-12-port-instance-overview-and-led.md](../../../changes/2026-08-12-port-instance-overview-and-led.md) | 历史变更证据；现行有效性UNKNOWN | 端口实例前面板总览与 LED 闭环 |
| [docs/changes/2026-08-12-port-overview-navigation-realtime.md](../../../changes/2026-08-12-port-overview-navigation-realtime.md) | 历史变更证据；现行有效性UNKNOWN | 端口管理设备导航与实时更新 |
| [docs/changes/2026-08-12-port-overview-options-sql-fix.md](../../../changes/2026-08-12-port-overview-options-sql-fix.md) | 历史变更证据；现行有效性UNKNOWN | 端口管理初始化 SQL 修复 |
| [docs/changes/2026-08-12-rack-link-interaction-and-info-topology.md](../../../changes/2026-08-12-rack-link-interaction-and-info-topology.md) | 历史变更证据；现行有效性UNKNOWN | 机柜链路交互与信息点静态实际拓扑 |
| [docs/changes/2026-08-12-rfid-snmp-planned-link-verification.md](../../../changes/2026-08-12-rfid-snmp-planned-link-verification.md) | 历史变更证据；现行有效性UNKNOWN | RFID + SNMP 规划链路联合核验 |
| [docs/changes/2026-08-13-device-model-confirmed-port-count.md](../../../changes/2026-08-13-device-model-confirmed-port-count.md) | 历史变更证据；现行有效性UNKNOWN | 型号端口数量以最终确认结果为准 |
| [docs/changes/2026-08-13-dtu-broadcast-config-tenant-scope.md](../../../changes/2026-08-13-dtu-broadcast-config-tenant-scope.md) | 历史变更证据；现行有效性UNKNOWN | 7.15 DTU 批量配置广播页面对齐 |
| [docs/changes/2026-08-13-feature-completion-and-optimization-checklist.md](../../../changes/2026-08-13-feature-completion-and-optimization-checklist.md) | 历史变更证据；现行有效性UNKNOWN | 功能完成与优化清单 |
| [docs/changes/2026-08-13-formal-mapping-sync-entry.md](../../../changes/2026-08-13-formal-mapping-sync-entry.md) | 历史变更证据；现行有效性UNKNOWN | 生产映射同步入口 |
| [docs/changes/2026-08-13-mqtt-p0-data-correctness-and-mapping-delivery.md](../../../changes/2026-08-13-mqtt-p0-data-correctness-and-mapping-delivery.md) | 历史变更证据；现行有效性UNKNOWN | MQTT P0 数据正确性与映射确认闭环 |
| [docs/changes/2026-08-13-mqtt-protocol-closure.md](../../../changes/2026-08-13-mqtt-protocol-closure.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 协议闭环修正 |
| [docs/changes/2026-08-13-ops-loop-menu-and-switch-tables.md](../../../changes/2026-08-13-ops-loop-menu-and-switch-tables.md) | 历史变更证据；现行有效性UNKNOWN | 运维闭环菜单与交换机双表优化 |
| [docs/changes/2026-08-13-p2-cleanup-real-snmp-mac-scan.md](../../../changes/2026-08-13-p2-cleanup-real-snmp-mac-scan.md) | 历史变更证据；现行有效性UNKNOWN | P2 菜单清理与真实 SNMP MAC 扫描 |
| [docs/changes/2026-08-13-port-overview-hide-realtime-status.md](../../../changes/2026-08-13-port-overview-hide-realtime-status.md) | 历史变更证据；现行有效性UNKNOWN | 端口管理实时状态精简与标签可读性 |
| [docs/changes/2026-08-13-port-overview-sse-disconnect-error.md](../../../changes/2026-08-13-port-overview-sse-disconnect-error.md) | 历史变更证据；现行有效性UNKNOWN | 端口管理 SSE 断线错误收尾修复 |
| [docs/changes/2026-08-13-remove-legacy-batch-operations.md](../../../changes/2026-08-13-remove-legacy-batch-operations.md) | 历史变更证据；现行有效性UNKNOWN | 移除遗留批量运维入口 |
| [docs/changes/2026-08-13-sidebar-menu-consolidation.md](../../../changes/2026-08-13-sidebar-menu-consolidation.md) | 历史变更证据；现行有效性UNKNOWN | 后台菜单清理与业务入口整合 |
| [docs/changes/2026-08-14-alert-evidence-timeline.md](../../../changes/2026-08-14-alert-evidence-timeline.md) | 历史变更证据；现行有效性UNKNOWN | 告警事实、关联证据与时间线 |
| [docs/changes/2026-08-14-device-snmp-community-and-spp-title.md](../../../changes/2026-08-14-device-snmp-community-and-spp-title.md) | 历史变更证据；现行有效性UNKNOWN | 2026-08-14 修复交换机 SNMP 团体字回显与 SPP 标题 |
| [docs/changes/2026-08-14-information-point-floor-map-visibility.md](../../../changes/2026-08-14-information-point-floor-map-visibility.md) | 历史变更证据；现行有效性UNKNOWN | 信息点与楼层图可见性对齐 |
| [docs/changes/2026-08-14-mac-monitoring-baseline-and-event-closure.md](../../../changes/2026-08-14-mac-monitoring-baseline-and-event-closure.md) | 历史变更证据；现行有效性UNKNOWN | MAC 监控基线与事件闭环 |
| [docs/changes/2026-08-14-service-command-query-center.md](../../../changes/2026-08-14-service-command-query-center.md) | 历史变更证据；现行有效性UNKNOWN | 2026-08-14 服务中心指令查询与测试指令边界 |
| [docs/changes/2026-08-14-vct-cli-ssh-execution.md](../../../changes/2026-08-14-vct-cli-ssh-execution.md) | 历史变更证据；现行有效性UNKNOWN | VCT CLI/SSH 真实检测 |
| [docs/changes/2026-08-16-device-panel-edge-port-detection.md](../../../changes/2026-08-16-device-panel-edge-port-detection.md) | 历史变更证据；现行有效性UNKNOWN | 设备样张边缘与辅助端口识别修复 |
| [docs/changes/2026-08-16-device-panel-samples-and-2u-model.md](../../../changes/2026-08-16-device-panel-samples-and-2u-model.md) | 历史变更证据；现行有效性UNKNOWN | 设备样张标准化与2U默认型号 |
| [docs/changes/2026-08-16-rack-device-unmount-and-dtu-selection.md](../../../changes/2026-08-16-rack-device-unmount-and-dtu-selection.md) | 历史变更证据；现行有效性UNKNOWN | 机柜设备移除与配线架控制 DTU 选择 |
| [docs/changes/2026-08-17-building-info-point-and-quick-search.md](../../../changes/2026-08-17-building-info-point-and-quick-search.md) | 历史变更证据；现行有效性UNKNOWN | 楼栋信息点删除、类型扩展与快速查询菜单调整 |
| [docs/changes/2026-08-17-dtu-broadcast-tenant-selection-fix.md](../../../changes/2026-08-17-dtu-broadcast-tenant-selection-fix.md) | 历史变更证据；现行有效性UNKNOWN | DTU 批量配置广播标题与租户选择修复 |
| [docs/changes/2026-08-17-system-config-firmware-ui-optimization.md](../../../changes/2026-08-17-system-config-firmware-ui-optimization.md) | 历史变更证据；现行有效性UNKNOWN | 2026-08-17 系统配置与固件升级页面交互优化 |
| [docs/changes/2026-08-18-device-management-single-line-table.md](../../../changes/2026-08-18-device-management-single-line-table.md) | 历史变更证据；现行有效性UNKNOWN | 设备管理表格单行展示优化 |
| [docs/changes/2026-08-18-dtu-broadcast-customer-label-visibility.md](../../../changes/2026-08-18-dtu-broadcast-customer-label-visibility.md) | 历史变更证据；现行有效性UNKNOWN | DTU 批量配置广播租户显示修复 |
| [docs/changes/2026-08-19-mac-monitor-summary-cards.md](../../../changes/2026-08-19-mac-monitor-summary-cards.md) | 历史变更证据；现行有效性UNKNOWN | MAC 监控汇总卡片布局 |
| [docs/changes/2026-08-19-port-overview-hierarchical-navigation.md](../../../changes/2026-08-19-port-overview-hierarchical-navigation.md) | 历史变更证据；现行有效性UNKNOWN | 端口管理层级设备导航 |
| [docs/changes/2026-08-19-service-command-display-semantics.md](../../../changes/2026-08-19-service-command-display-semantics.md) | 历史变更证据；现行有效性UNKNOWN | 指令管理对象、时间与结果语义优化 |
| [docs/changes/2026-08-19-switch-port-boundary-and-system-manual.md](../../../changes/2026-08-19-switch-port-boundary-and-system-manual.md) | 历史变更证据；现行有效性UNKNOWN | 交换机端口数据边界与系统操作手册 |
| [docs/changes/2026-08-22-rack-workbench-usability.md](../../../changes/2026-08-22-rack-workbench-usability.md) | 历史变更证据；现行有效性UNKNOWN | 机柜工作台与链路规划易用性优化 |
| [docs/changes/2026-08-22-system-operation-manual-workflow.md](../../../changes/2026-08-22-system-operation-manual-workflow.md) | 历史变更证据；现行有效性UNKNOWN | 系统操作手册流程重构 |
| [docs/changes/2026-08-23-rack-compact-view-and-mapping-preview.md](../../../changes/2026-08-23-rack-compact-view-and-mapping-preview.md) | 历史变更证据；现行有效性UNKNOWN | 机柜紧凑视图与 DTU 映射预检 |
| [docs/changes/2026-08-23-rack-ledger-full-visibility.md](../../../changes/2026-08-23-rack-ledger-full-visibility.md) | 历史变更证据；现行有效性UNKNOWN | 机柜链路台账完整展示优化 |
| [docs/changes/2026-08-23-rack-view-mode-device-actions.md](../../../changes/2026-08-23-rack-view-mode-device-actions.md) | 历史变更证据；现行有效性UNKNOWN | 机柜视图模式语义与设备操作优化 |
| [docs/changes/2026-08-29-building-multi-floor-dxf-import.md](../../../changes/2026-08-29-building-multi-floor-dxf-import.md) | 历史变更证据；现行有效性UNKNOWN | 2026-08-29 整栋多层 DXF 识别交付 |
| [docs/changes/2026-09-06-cable-manager-device-type.md](../../../changes/2026-09-06-cable-manager-device-type.md) | 历史变更证据；现行有效性UNKNOWN | 理线架设备类型与机柜占位 |
| [docs/changes/2026-09-07-cad-import-retry-and-converter-request.md](../../../changes/2026-09-07-cad-import-retry-and-converter-request.md) | 历史变更证据；现行有效性UNKNOWN | CAD 任务收起、重新解析与转换请求修复 |
| [docs/changes/2026-09-07-cad-recognition-hardening.md](../../../changes/2026-09-07-cad-recognition-hardening.md) | 历史变更证据；现行有效性UNKNOWN | CAD 识别 P0/P1 优化 |
| [docs/changes/2026-09-07-mqtt-startup-retry.md](../../../changes/2026-09-07-mqtt-startup-retry.md) | 历史变更证据；现行有效性UNKNOWN | MQTT 首次连接失败自动恢复 |
| [docs/changes/README.md](../../../changes/README.md) | 历史变更证据；现行有效性UNKNOWN | 变更记录 |
| [docs/decisions/ADR-001-github-multi-terminal-workflow.md](../../../decisions/ADR-001-github-multi-terminal-workflow.md) | 决策证据；逐条有效性待第二阶段 | ADR-001：GitHub 多人多终端协作 |
| [docs/decisions/ADR-002-documentation-sources-of-truth.md](../../../decisions/ADR-002-documentation-sources-of-truth.md) | 决策证据；逐条有效性待第二阶段 | ADR-002：项目知识四层事实源 |
| [docs/decisions/ADR-003-dtu-record-source-and-editability.md](../../../decisions/ADR-003-dtu-record-source-and-editability.md) | 决策证据；逐条有效性待第二阶段 | ADR-003：DTU 来源与可编辑性 |
| [docs/decisions/ADR-004-mqtt-inbound-reliability-and-identity.md](../../../decisions/ADR-004-mqtt-inbound-reliability-and-identity.md) | 决策证据；逐条有效性待第二阶段 | ADR-004：MQTT 入站可靠收件箱与 DTU 精确身份 |
| [docs/decisions/ADR-005-single-active-mqtt-runtime.md](../../../decisions/ADR-005-single-active-mqtt-runtime.md) | 决策证据；逐条有效性待第二阶段 | ADR-005：MQTT Gateway 永久装配且运行时只启用一条 Broker 配置 |
| [docs/decisions/ADR-006-short-lived-auth-user-cache.md](../../../decisions/ADR-006-short-lived-auth-user-cache.md) | 决策证据；逐条有效性待第二阶段 | ADR-006：认证用户详情采用短缓存并在用户写入后主动失效 |
| [docs/decisions/ADR-007-compose-runtime-timezone.md](../../../decisions/ADR-007-compose-runtime-timezone.md) | 决策证据；逐条有效性待第二阶段 | ADR-007：Compose 服务统一运行时区但协议时间戳保持 UTC |
| [docs/decisions/ADR-008-device-model-rack-instance-boundary.md](../../../decisions/ADR-008-device-model-rack-instance-boundary.md) | 决策证据；逐条有效性待第二阶段 | ADR-008：设备型号与上架设备实例分离并稳定绑定端口 |
| [docs/decisions/ADR-009-unified-device-port-identity-and-rack-planning.md](../../../decisions/ADR-009-unified-device-port-identity-and-rack-planning.md) | 决策证据；逐条有效性待第二阶段 | ADR-009：统一设备/端口业务身份并限定机柜规划链路 |
| [docs/decisions/ADR-010-mqtt-managed-device-assets.md](../../../decisions/ADR-010-mqtt-managed-device-assets.md) | 决策证据；逐条有效性待第二阶段 | ADR-010：MQTT 管理 DTU/配线架设备资产 |
| [docs/decisions/ADR-011-final-schema-baseline.md](../../../decisions/ADR-011-final-schema-baseline.md) | 决策证据；逐条有效性待第二阶段 | ADR-011：全新环境使用最终数据库基线 |
| [docs/decisions/ADR-012-dtu-panel-model-policy-and-device-views.md](../../../decisions/ADR-012-dtu-panel-model-policy-and-device-views.md) | 决策证据；逐条有效性待第二阶段 | ADR-012：DTU 配线架统一型号策略与双视图设备管理 |
| [docs/decisions/ADR-013-mqtt-status-query-and-actual-link-reconciliation.md](../../../decisions/ADR-013-mqtt-status-query-and-actual-link-reconciliation.md) | 决策证据；逐条有效性待第二阶段 | ADR-013 MQTT状态查询闭环与实际链路协调 |
| [docs/decisions/ADR-014-manual-planning-static-actual-boundary.md](../../../decisions/ADR-014-manual-planning-static-actual-boundary.md) | 决策证据；逐条有效性待第二阶段 | ADR-014：手动规划可选信息点与静态实际链路边界 |
| [docs/decisions/ADR-015-port-instance-overview-and-controlled-led.md](../../../decisions/ADR-015-port-instance-overview-and-controlled-led.md) | 决策证据；逐条有效性待第二阶段 | ADR-015：实例端口只读总览、型号模板边界与受控 LED |
| [docs/decisions/ADR-016-rfid-snmp-planned-link-verification.md](../../../decisions/ADR-016-rfid-snmp-planned-link-verification.md) | 决策证据；逐条有效性待第二阶段 | ADR-016：RFID + SNMP 规划链路联合核验 |
| [docs/decisions/ADR-017-device-model-port-atomic-configuration.md](../../../decisions/ADR-017-device-model-port-atomic-configuration.md) | 决策证据；逐条有效性待第二阶段 | ADR-017：设备型号与型号端口原子配置 |
| [docs/decisions/ADR-018-sidebar-business-navigation-consolidation.md](../../../decisions/ADR-018-sidebar-business-navigation-consolidation.md) | 决策证据；逐条有效性待第二阶段 | ADR-018：侧栏使用业务主入口并在页面内承接模块操作 |
| [docs/decisions/ADR-019-p2-scope-cleanup-and-real-snmp-mac-scan.md](../../../decisions/ADR-019-p2-scope-cleanup-and-real-snmp-mac-scan.md) | 决策证据；逐条有效性待第二阶段 | ADR-019：P2 收窄为 SPP 核心业务并保留真实 SNMP MAC 扫描 |
| [docs/decisions/ADR-020-remove-health-and-consolidate-ops-loop.md](../../../decisions/ADR-020-remove-health-and-consolidate-ops-loop.md) | 决策证据；逐条有效性待第二阶段 | ADR-020：运维闭环菜单整合与运维健康页面下线 |
| [docs/decisions/ADR-021-formal-mapping-sync-entry.md](../../../decisions/ADR-021-formal-mapping-sync-entry.md) | 决策证据；逐条有效性待第二阶段 | ADR-021：生产映射同步入口与联调工具边界 |
| [docs/decisions/ADR-022-remove-legacy-batch-operations.md](../../../decisions/ADR-022-remove-legacy-batch-operations.md) | 决策证据；逐条有效性待第二阶段 | ADR-022：移除遗留批量运维入口并保留正式导出能力 |
| [docs/decisions/ADR-023-dtu-broadcast-config-tenant-scope.md](../../../decisions/ADR-023-dtu-broadcast-config-tenant-scope.md) | 决策证据；逐条有效性待第二阶段 | ADR-023：7.15 广播配置按已注册租户直接发布 |
| [docs/decisions/ADR-024-service-command-query-and-test-command-boundary.md](../../../decisions/ADR-024-service-command-query-and-test-command-boundary.md) | 决策证据；逐条有效性待第二阶段 | ADR-024：服务中心生产指令查询与控制接口测试边界 |
| [docs/decisions/ADR-025-vct-cli-ssh-execution.md](../../../decisions/ADR-025-vct-cli-ssh-execution.md) | 决策证据；逐条有效性待第二阶段 | ADR-025：VCT 使用受控 CLI/SSH 厂商适配器执行 |
| [docs/decisions/ADR-026-device-panel-sample-height-and-operator-boundary.md](../../../decisions/ADR-026-device-panel-sample-height-and-operator-boundary.md) | 决策证据；逐条有效性待第二阶段 | ADR-026：设备样张高度、标准化和运维配置边界 |
| [docs/decisions/ADR-027-switch-configured-observed-port-boundary.md](../../../decisions/ADR-027-switch-configured-observed-port-boundary.md) | 决策证据；逐条有效性待第二阶段 | ADR-027：交换机配置端口与SNMP观测接口边界 |
| [docs/decisions/ADR-028-building-multi-floor-dxf-review-publish.md](../../../decisions/ADR-028-building-multi-floor-dxf-review-publish.md) | 决策证据；逐条有效性待第二阶段 | ADR-028：整栋多层 DXF 采用候选复核后发布 |
| [docs/decisions/ADR-029-cable-manager-passive-rack-asset.md](../../../decisions/ADR-029-cable-manager-passive-rack-asset.md) | 决策证据；逐条有效性待第二阶段 | ADR-029：理线架作为无端口机柜占位资产 |
| [docs/decisions/README.md](../../../decisions/README.md) | 决策证据；逐条有效性待第二阶段 | 架构决策记录 |
| [docs/demo.xls](../../../demo.xls) | UNKNOWN：二进制/附件内容待核查 | .xls |
| [docs/features/README.md](../../README.md) | CURRENT候选描述；存在过期混合风险 | 功能文档 |
| [docs/features/alert-operations.md](../../features/alert-operations.md) | CURRENT候选描述；存在过期混合风险 | 告警事实与处置 |
| [docs/features/building-management.md](../../features/building-management.md) | CURRENT候选描述；存在过期混合风险 | 楼栋管理 |
| [docs/features/cad-building-import.md](../../features/cad-building-import.md) | CURRENT候选描述；存在过期混合风险 | 楼栋 CAD 图纸识别 |
| [docs/features/deployment-runtime.md](../../features/deployment-runtime.md) | CURRENT候选描述；存在过期混合风险 | 容器运行时与时区 |
| [docs/features/device-management.md](../../features/device-management.md) | CURRENT候选描述；存在过期混合风险 | 设备管理 |
| [docs/features/dtu-monitoring-and-ota.md](../../features/dtu-monitoring-and-ota.md) | CURRENT候选描述；存在过期混合风险 | DTU 监控与固件升级 |
| [docs/features/information-point-management.md](../../features/information-point-management.md) | CURRENT候选描述；存在过期混合风险 | 信息点管理 |
| [docs/features/operations-workbench.md](../../features/operations-workbench.md) | CURRENT候选描述；存在过期混合风险 | 工作台与综合运营大屏 |
| [docs/features/port-management.md](../../features/port-management.md) | CURRENT候选描述；存在过期混合风险 | 端口管理 |
| [docs/features/rack-management.md](../../features/rack-management.md) | CURRENT候选描述；存在过期混合风险 | 机柜管理 |
| [docs/features/secondary-menu-page-layout.md](../../features/secondary-menu-page-layout.md) | CURRENT候选描述；存在过期混合风险 | 二级菜单内容页框架 |
| [docs/features/service-center.md](../../features/service-center.md) | CURRENT候选描述；存在过期混合风险 | 服务中心 |
| [docs/features/spp-operations.md](../../features/spp-operations.md) | CURRENT候选描述；存在过期混合风险 | SPP 运维与 SNMP MAC 扫描 |
| [docs/features/system-management.md](../../features/system-management.md) | CURRENT候选描述；存在过期混合风险 | 系统管理 |
| [docs/regression/README.md](../../../regression/README.md) | 回归要求；不代表已执行 | 回归清单 |
| [docs/regression/building-information-point.md](../../../regression/building-information-point.md) | 回归要求；不代表已执行 | 楼栋与信息点回归 |
| [docs/regression/cad-building-import.md](../../../regression/cad-building-import.md) | 回归要求；不代表已执行 | CAD 图纸识别回归 |
| [docs/regression/container-timezone.md](../../../regression/container-timezone.md) | 回归要求；不代表已执行 | 容器时区回归 |
| [docs/regression/operations-screen-digital-twin.md](../../../regression/operations-screen-digital-twin.md) | 回归要求；不代表已执行 | 综合运营大屏楼栋数字孪生回归 |
| [docs/regression/page-shell-and-help-scroll.md](../../../regression/page-shell-and-help-scroll.md) | 回归要求；不代表已执行 | 后台壳层与帮助文档滚动回归 |
| [docs/regression/port-management.md](../../../regression/port-management.md) | 回归要求；不代表已执行 | 端口管理回归 |
| [docs/regression/rack-and-port-link.md](../../../regression/rack-and-port-link.md) | 回归要求；不代表已执行 | 机柜与端口链路回归 |
| [docs/regression/service-center-command-query.md](../../../regression/service-center-command-query.md) | 回归要求；不代表已执行 | 服务中心指令查询回归 |
| [docs/regression/spp-operations-snmp-scan.md](../../../regression/spp-operations-snmp-scan.md) | 回归要求；不代表已执行 | SPP 运维与 SNMP MAC 扫描回归 |
| [docs/regression/system-device-and-ota.md](../../../regression/system-device-and-ota.md) | 回归要求；不代表已执行 | 系统设备与 OTA 回归 |
| [docs/smart-patch-panel功能描述表-all.xlsx](../../../smart-patch-panel功能描述表-all.xlsx) | UNKNOWN：二进制/附件内容待核查 | .xlsx |
| [docs/smart-patch-panel功能描述表-v1.xlsx](../../../smart-patch-panel功能描述表-v1.xlsx) | UNKNOWN：二进制/附件内容待核查 | .xlsx |
| [docs/superpowers/mockups/2026-05-29-ui-ux-options.html](../../designs/superpowers/mockups/2026-05-29-ui-ux-options.html) | 历史设计/过程；有效性逐项判定 | .html |
| [docs/superpowers/plans/2026-05-24-smart-patch-panel.md](../../designs/superpowers/plans/2026-05-24-smart-patch-panel.md) | 历史设计/过程；有效性逐项判定 | Smart Patch Panel Implementation Plan |
| [docs/superpowers/plans/2026-05-29-phase2-enhancement.md](../../designs/superpowers/plans/2026-05-29-phase2-enhancement.md) | 历史设计/过程；有效性逐项判定 | Phase 2 Enhancement Implementation Plan |
| [docs/superpowers/plans/2026-05-29-phase3-enhancement.md](../../designs/superpowers/plans/2026-05-29-phase3-enhancement.md) | 历史设计/过程；有效性逐项判定 | Phase 3 Enhancement Implementation Plan |
| [docs/superpowers/plans/2026-05-29-ui-ux-operations-workbench.md](../../designs/superpowers/plans/2026-05-29-ui-ux-operations-workbench.md) | 历史设计/过程；有效性逐项判定 | UI/UX Operations Workbench Implementation Plan |
| [docs/superpowers/plans/2026-05-29-whole-system-optimization.md](../../designs/superpowers/plans/2026-05-29-whole-system-optimization.md) | 历史设计/过程；有效性逐项判定 | Whole-System Optimization Implementation Plan |
| [docs/superpowers/plans/2026-05-31-cad-dxf-phase-d-e.md](../../designs/superpowers/plans/2026-05-31-cad-dxf-phase-d-e.md) | 历史设计/过程；有效性逐项判定 | CAD/DXF Phase D + Phase E Implementation Plan |
| [docs/superpowers/plans/2026-05-31-gis-phase-b-c.md](../../designs/superpowers/plans/2026-05-31-gis-phase-b-c.md) | 历史设计/过程；有效性逐项判定 | GIS Phase B + Phase C Implementation Plan |
| [docs/superpowers/plans/2026-05-31-openlayers-gis-phase-a.md](../../designs/superpowers/plans/2026-05-31-openlayers-gis-phase-a.md) | 历史设计/过程；有效性逐项判定 | OpenLayers GIS Phase A Implementation Plan |
| [docs/superpowers/plans/2026-06-07-rack-port-realtime-visualization.md](../../designs/superpowers/plans/2026-06-07-rack-port-realtime-visualization.md) | 历史设计/过程；有效性逐项判定 | Rack Port Realtime Visualization Implementation Plan |
| [docs/superpowers/plans/2026-06-22-mqtt-dtu-protocol.md](../../designs/superpowers/plans/2026-06-22-mqtt-dtu-protocol.md) | 历史设计/过程；有效性逐项判定 | MQTT DTU Protocol Implementation Plan |
| [docs/superpowers/plans/2026-06-22-nms-phase2-operations-productization.md](../../designs/superpowers/plans/2026-06-22-nms-phase2-operations-productization.md) | 历史设计/过程；有效性逐项判定 | NMS Phase 2 Operations Productization Implementation Plan |
| [docs/superpowers/plans/2026-09-06-cable-manager.md](../../designs/superpowers/plans/2026-09-06-cable-manager.md) | 历史设计/过程；有效性逐项判定 | 理线架设备类型实施计划 |
| [docs/superpowers/specs/2026-05-24-smart-patch-panel-design.md](../../designs/superpowers/specs/2026-05-24-smart-patch-panel-design.md) | 历史设计/过程；有效性逐项判定 | Smart Patch Panel Phase 1 Design |
| [docs/superpowers/specs/2026-05-28-phase2-phase3-architecture-design.md](../../designs/superpowers/specs/2026-05-28-phase2-phase3-architecture-design.md) | 历史设计/过程；有效性逐项判定 | Smart Patch Panel Phase 2 + Phase 3 Architecture Design |
| [docs/superpowers/specs/2026-05-29-ui-ux-operations-workbench-design.md](../../designs/superpowers/specs/2026-05-29-ui-ux-operations-workbench-design.md) | 历史设计/过程；有效性逐项判定 | Smart Patch Panel UI/UX Operations Workbench Design |
| [docs/superpowers/specs/2026-05-29-whole-system-optimization-design.md](../../designs/superpowers/specs/2026-05-29-whole-system-optimization-design.md) | 历史设计/过程；有效性逐项判定 | Smart Patch Panel Whole-System Optimization Design |
| [docs/superpowers/specs/2026-05-31-gis-cad-dxf-enhancement-design.md](../../designs/superpowers/specs/2026-05-31-gis-cad-dxf-enhancement-design.md) | 历史设计/过程；有效性逐项判定 | GIS + CAD/DXF Enhancement Design |
| [docs/superpowers/specs/2026-06-22-nms-phase2-operations-productization-design.md](../../designs/superpowers/specs/2026-06-22-nms-phase2-operations-productization-design.md) | 历史设计/过程；有效性逐项判定 | NMS 阶段 2 运维产品化设计说明 |
| [docs/superpowers/specs/2026-09-08-windows-native-deployment-design.md](../../designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md) | PLANNED：未提交设计 | Windows 原生部署最小改动设计 |
| [docs/templates/adr.md](../../../templates/adr.md) | 文档模板；非能力声明 | ADR-NNN：决定标题 |
| [docs/templates/change.md](../../../templates/change.md) | 文档模板；非能力声明 | 变更主题 |
| [docs/templates/feature.md](../../../templates/change.md) | 文档模板；非能力声明 | 功能名称 |
| [docs/templates/regression.md](../../../templates/regression.md) | 文档模板；非能力声明 | 功能回归 |
| [docs/管理单元信息.xls](../../../管理单元信息.xls) | UNKNOWN：二进制/附件内容待核查 | .xls |
| [docs/线架系统功能完成与优化清单.md](../../reference/线架系统功能完成与优化清单.md) | 参考/发布资料；逐项有效性待核查 | 线架系统功能完成与优化清单 |
| [docs/线架系统功能需求与MQTT协议设计.md](../../../线架系统功能需求与MQTT协议设计.md) | 参考/发布资料；逐项有效性待核查 | 电子线架系统 - 功能需求与MQTT协议设计 |
| [docs/链路信息查询.xls](../../../链路信息查询.xls) | UNKNOWN：二进制/附件内容待核查 | .xls |
| [docs/静态链路信息.xlsx](../../../静态链路信息.xlsx) | UNKNOWN：二进制/附件内容待核查 | .xlsx |
| [frontend/public/docs/mqtt-protocol.md](../../../../frontend/public/docs/mqtt-protocol.md) | 参考/发布资料；逐项有效性待核查 | 电子线架系统 - 功能需求与MQTT协议设计 |
| [frontend/public/docs/system-operation-manual.md](../../../../frontend/public/docs/system-operation-manual.md) | 参考/发布资料；逐项有效性待核查 | 智能配线架系统操作手册 |

### 9.4 覆盖与尚未取证的边界

- 已覆盖用户列出的frontend、cad-converter、backend、database/migrations、MQTT、DTU、RS485、配线架、switch/SNMP/SSH/VCT、资产、空间/机柜/设备/端口/链路/信息点、导入导出、认证、部署、测试、配置和文档索引。
- 二进制功能工作簿、DOCX交付说明和图形附件只建立存在性索引，不能声称已完成内容一致性审计；第二阶段需要读取内容再引用。
- 未运行真实数据库，静态表名集不是经过PostgreSQL解析器执行的最终Schema导出；触发器、约束与运行权限仍需实际环境取证。
- 未穷举所有REST DTO与前端类型的字段映射，未完成所有历史文档逐句裁决；这是第二阶段范围。
- 未检查其他仓库的DTU/配线架固件、线上配置和现场设备。UNKNOWN不是断言这些能力不存在。

**阶段门：本文件交付后等待用户确认；不自动开始第二阶段，不生成CURRENT_STATE或替换核心文档。**
