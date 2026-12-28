# 模块索引

从相关行进入，跨模块时沿[事务与外部副作用](ARCHITECTURE.md#数据流与事务)追到消费者。页面名相对 [pages](../frontend/src/pages)，省略 Page.vue。Java 类从 [panel](../backend/src/main/java/com/smartpatch/panel) 检索，接口相对 /api，列为定位示例。末列为[后端测试](../backend/src/test/java/com/smartpatch/panel)类或[浏览器用例](../frontend/e2e)文件名（省略 .pw.ts），测试存在不表示现场通过。

| 任务域 | 页面 → 后端入口与关键接口 | 规则、设计及核验入口 |
|---|---|---|
| DETAIL-01 跨页详情 | 楼栋、机柜、设备、端口与运维详情 → DeviceManagementService、NmsMappingSyncService、NmsDtuPortalController | [展示规范](FRONTEND_UI.md#详情与操作)、[浏览器走查](changes/2026-12-28-detail.md) · MonitoringPostgresTest、detail-actions、switch-port-details |
| AUTH 账号与菜单 | [导航](../frontend/src/layout/AdminLayout.vue) → [路由](../frontend/src/router/index.ts) → [menuAccess](../frontend/src/utils/menuAccess.ts)；/auth、/users → JwtAuthenticationFilter、[MenuAccess](../backend/src/main/java/com/smartpatch/panel/security/MenuAccess.java)、UserController | [认证和共享读取](INTERFACES.md#auth)、[V37](DOMAIN_MODEL.md#schema) · MenuAccessTest、menu-access |
| SCREEN / SEARCH | OperationsScreen、GlobalSearch → /screen、/search/global → ScreenController、SearchController | [大屏](INTERFACES.md#realtime)、[检索](INTERFACES.md#search) · operations-screen、global-search |
| 空间和信息点 | BuildingWorkbench、InfoPointManage、MobileInfoPoint → /buildings、/maps、/info-points、/mobile → BuildingController、MapController、InfoPointController、MobileInfoPointController | [安装](DOMAIN_MODEL.md#space)、[点位和导入](DOMAIN_MODEL.md#point) · BuildingControllerTest、InfoPointControllerTest |
| CAD 识别和入账 · [底图修复](changes/2026-12-28-cad20.md) | CadImport → /cad/imports → CadImportController、CadImportService、CadParseQueue → [转换器](../cad-converter/app.py) | [复核](INTERFACES.md#cad)、[候选生命周期](decisions/ADR-035-cad-candidate-lifecycle.md) · CadUploadPostgresTest、cad-floor-review |
| GIS 园区 | Campus → /cad/campuses → CampusController、CampusImport、CampusService、CampusRouting | [园区版本](DOMAIN_MODEL.md#schema)、[发布](INTERFACES.md#园区总图-rest) · CampusPostgresTest、campus |
| 型号、设备与基础资料 | Resource、DeviceTemplate、DeviceManage → /system、/device-model-management、/devices → BasicDataController、DeviceModelManagementController、DeviceController、DevicePlacementService | [设备身份](DOMAIN_MODEL.md#device) · BasicDataPostgresTest、device-panel-ports、asset-ownership |
| [LINK-04 普通架](changes/2026-12-28-link04.md) | DeviceTemplate、DeviceManage、Rack、PortOverview、LinkHealth → PortTopologyService、TemplateExcelImportService、LinkHealthController · [本机复验](changes/2026-12-29-link04-walk.md) | [导入与确认](INTERFACES.md) · LinkHealthPostgresTest、MonitoringPostgresTest、rack-visualization · [后续场景](LINK-05.md) |
| RACK / MR / LINK | Rack → /racks、/dtu-management-domains → RackTopologyController、RackDomainController、RackVisualizationService、PlannedLinkVerificationWorker | [归属](DOMAIN_MODEL.md#多机柜归属与规划)、[核验](DOMAIN_MODEL.md#links)、[映射](INTERFACES.md#机柜实时映射-rest) · MultiRackPostgresTest、RfidLedgerPostgresTest、rack-visualization |
| PORT 与实时刷新 | PortOverview → /port-overview、/port-overview/events → PortOverviewController、PortOverviewRealtimeController；机柜另走 RackEventWebSocketHandler | [端口](DOMAIN_MODEL.md#ports)、[实时](INTERFACES.md#实时通道与文件) · PortOverviewRealtimeControllerTest、port-realtime-refresh、switch-port-details |
| MQTT / DTU 观测 | PahoMqttGateway → MqttInboundMessageService → MqttTopicRouter、MqttMessageProcessor → PanelMonitoring → /dtu-ports、/ops-monitor → OpsMonitor | [协议](INTERFACES.md#mqtt)、[设备状态](DOMAIN_MODEL.md#edge)、[ADR-036](decisions/ADR-036-mqtt-protocol-v3.md) · MqttMessageProcessorTest、MonitoringPostgresTest、dtu-cascade |
| 配置、固件和测试 | SystemConfig、DtuConfig、DtuManage、FirmwareUpgrade、ControlInterfaceTest、CommandManage → /system/mqtt-configs、/dtu-config/tasks、/dtus → SystemMqttConfigController、DtuConfigTaskService、NmsDtuPortalController | [任务](INTERFACES.md#dtu-config-tasks)、[完成主题](INTERFACES.md#控制命令与完成主题) · DtuConfigTaskPostgresTest、ControlInterfaceTestControllerTest |
| SPP 交换机与诊断 | NmsSwitchOps、SnmpScan、NmsMacMonitor、NmsTrap、NmsVct、LinkHealth → /scan-jobs、/nms-mac、/nms/observations、/nms-vct、/link-health → NmsSnmpPollingService、SwitchObservationController、NmsVctWorker、LinkHealthController | [主动运维](INTERFACES.md#switch)、[采集事实](DOMAIN_MODEL.md#operations) · SppOperationsPostgresTest、LinkHealthPostgresTest、h3c-vct |
| NET / MIB / ACCESS | NetworkTopology、AccessDevices 组件 → /nms/topology/graph、/nms/mib、/nms/access → [topology](../backend/src/main/java/com/smartpatch/panel/topology) 下 TopologyQueryService、MibController、AccessPolling | [证据边界](DECISIONS.md#mib-01-网络证据边界)、[接入](INTERFACES.md#v23-信息点接入) · spp-network-operations、link-health |
| 指令、告警、工单、通知 | ServiceCommand、AlertCenter、WorkOrder、NotificationRecords → /service/commands、/alerts、/work-orders、/phase2 → ServiceCommandQueryController、AlertCenterController、WorkOrderActionService、Phase2CrudController | [写入约束](INTERFACES.md#关键rest写入契约) · ServiceCommandQueryControllerTest、WorkOrderActionControllerTest |
| 报表与 Excel | ReportCenter 及台账导入入口 → ReportController、TemplateImportController、TemplateExcelImportService | [导入导出](INTERFACES.md#import) · ReportControllerTest、ImportExportControllerTest |
| DEP / CI | [主栈](../docker-compose.yml)、[Broker](../mosquitto/compose.yml)、[应用配置](../backend/src/main/resources/application.yml)、[CI](../.github/workflows/ci.yml) | [环境变量](CONFIGURATION.md)、[部署与核验](DEPLOYMENT.md)、[回归入口](regression/README.md) |

## 使用边界

- 业务状态和数据约束查 DOMAIN_MODEL，接口表现查 INTERFACES。前端交互查 [FRONTEND_UI](FRONTEND_UI.md)。方案标明的目标与已发布能力分开，冲突按 [DECISIONS](DECISIONS.md) 的替代关系查证。
- 新增或迁移入口时更新相应行。测试结果放 changes，进度只写 [TASK_BOARD](TASK_BOARD.md)，风险及关闭判据见 [TECH_DEBT](TECH_DEBT.md)。
