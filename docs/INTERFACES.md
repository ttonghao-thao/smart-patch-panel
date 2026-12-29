# INTERFACES

集中维护平台REST、实时通道、MQTT、RS485、SNMP/SSH、VCT、导入及运行参数。对象身份只见[DOMAIN_MODEL](DOMAIN_MODEL.md)，模块调用链只见[ARCHITECTURE](ARCHITECTURE.md)。这是当前代码契约，不把已知缺口写成期望行为。

<a id="auth"></a>
## REST通用规则与认证

- 默认API前缀/api，浏览器使用同站路径及Bearer JWT。登录POST `/api/auth/login`，当前用户GET `/api/auth/me`，改密POST `/api/auth/change-password`；请求字段见[AuthController.java](../backend/src/main/java/com/smartpatch/panel/controller/AuthController.java)。401为未认证，403为角色拒绝，428为必须改密；参数、缺失对象和并发冲突另走具体处理器。
- JWT 校验用户名、账号 ID 和启用状态。BCrypt 存储密码。用户详情默认缓存 15 秒，写入时清理本进程缓存。删除后同名重建不能复用旧令牌。
- 仅固定 `admin`（SUPER_ADMIN）能访问 `/api/users` 全部方法。创建必须提交 `role`（ADMIN 或 VIEWER）和非空 `menuPaths`（以逗号分隔的一级菜单路径，例如 `/racks,/ports`）。更新可省略未修改项。非法角色、空授权、未知菜单和 `/users` 返回 400。固定账号不允许删除、改名、停用和降级。登录响应中的 user、本人信息和用户列表均返回 menuPaths。
- [菜单授权](../backend/src/main/java/com/smartpatch/panel/security/MenuAccess.java)先校验菜单，再执行既有操作权限。普通管理员可操作授权菜单，只读用户不能写业务、下发、测试、采集、导出和下载二维码。本人改密、申请实时票据及只读的 POST 全局检索独立处理，检索须获全部业务菜单。机柜与告警 WebSocket 握手核对对应菜单。共享的选择项、关联诊断和概览按页面依赖放行读取，不提供行级隔离。
- AUTH-02 补充。下列 GET 路径均相对 `/api`。DTU 监控和管理通过 `/ops-monitor/customer-options` 读取启用项的 customer_id、enabled、status，不授权完整 MQTT 配置。设备登记使用 `/info-points/options`，可按 infoPointId 或 keyword 查询，最多返回 50 条 id、code、location。机柜及信息点使用 `/buildings/options` 与 `/rooms/options` 读取位置选项，CAD 仅需楼栋选项。完整楼栋和房间列表归楼栋管理。
- 信息点和楼栋的接入详情请求 `/nms/access`、`/nms/access/events` 须带正整数 pointId。设备管理仍可查全局接入，网络拓扑可查全局事件。共享 MIB 观测要求端口条件，按 IP 查询归网络拓扑。共享 `/link-health` 要求信息点的 pointId、机柜的 linkId 或告警的 alertId。网络拓扑保留全局诊断。
- 账号缓存失效时，同一后端进程清除该用户名的未消费票据，断开既有告警和机柜 WebSocket，结束端口 SSE。多实例部署未提供跨进程撤权广播。
- 当前由一个运维团队统一管理，customer_id用于MQTT路由和设备归属筛选，不是登录用户的数据隔离边界；REST不承诺按客户行级隔离。
- `/api/auth/login`、`/api/health`、`/api/mobile/**`、`/uploads/**`、`/ws/**`在HTTP过滤链放行，另放行OPTIONS及ASYNC/ERROR分派；WebSocket握手另由一次性票据认证，其他请求至少登录。逐操作角色仍以方法/类注解为准，不能把页面按钮权限当作后端保护。[SecurityConfig.java](../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)、[WebSocketTicketHandshakeInterceptor.java](../backend/src/main/java/com/smartpatch/panel/security/WebSocketTicketHandshakeInterceptor.java)。
- `GET /api/health` 在 Spring Boot 完成启动任务后返回 HTTP 200、`status=UP` 和 `buildVersion`。就绪前或停止接收流量时返回 HTTP 503、`status=DOWN` 及同一版本字段。[HealthController.java](../backend/src/main/java/com/smartpatch/panel/controller/HealthController.java)
- A 和 O 均表示 SUPER_ADMIN 或获相应菜单的 ADMIN，原运维员已并入普通管理员；该缩写仅用于本文件。通用phase2/phase3读要求登录，phase2可写资源只允许A；phase3当前注册资源只读。资源键只能从其注册的phase路由访问。
- MyBatis分页IPage与通用Map均有records/total/current/size；还有List、聚合Map、文件响应，无统一data包装。通用分页size限制1～200；专用接口各自定义筛选。[BaseCrudController.java](../backend/src/main/java/com/smartpatch/panel/common/BaseCrudController.java)、[GenericCrudService.java](../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java)。
- 实体常用camelCase，JdbcTemplate Map和部分DTO使用snake_case；前端有显式转换。字段可缺失与JSON null不同，机柜视图的SQL外连接可空字段已在TS声明为`| null`并由消费点归一化。不要全局改名或按视图ID猜数据库主键。

<a id="rest"></a>
## REST入口目录

下表覆盖当前controller目录全部处理器，按用途合并；是入口/签名索引，不是“每个前缀都支持CRUD”的承诺。完整子路径、query参数、请求DTO、返回Map须从链接处理器和调用服务读取，继承GET还需读BaseCrudController。关键写入契约在后文展开；旧六月API清单不作为当前契约。

| 入口族 | 当前用途/边界 | 处理器与字段来源 |
|---|---|---|
| `/api/auth、/api/users、/api/health` | 登录/本人信息/改密、仅 admin 管理用户、健康检查 | [AuthController.java](../backend/src/main/java/com/smartpatch/panel/controller/AuthController.java)、[UserController.java](../backend/src/main/java/com/smartpatch/panel/controller/UserController.java)、[HealthController.java](../backend/src/main/java/com/smartpatch/panel/controller/HealthController.java) |
| `/api/buildings、/api/floors、/api/rooms` | 空间CRUD及楼层options/markers/房间详情；写入A | [BuildingController.java](../backend/src/main/java/com/smartpatch/panel/controller/BuildingController.java)、[FloorController.java](../backend/src/main/java/com/smartpatch/panel/controller/FloorController.java)、[RoomController.java](../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java) |
| `/api/maps` | GET列表/详情、POST upload multipart、DELETE底图；专用楼层资源校验 | [MapController.java](../backend/src/main/java/com/smartpatch/panel/controller/MapController.java) |
| `/api/racks` | 机柜CRUD、overview、visualization、delete-impact；写入A | [RackController.java](../backend/src/main/java/com/smartpatch/panel/controller/RackController.java) |
| `/api/racks/{rackId}/planned-links、/mapping-sync` | 规划/核验/期望映射；写入A，预检与命令状态读取 | [RackTopologyController.java](../backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java) |
| `/api/devices` | 资产/上架、available-for-rack、dtu-options-for-rack、management-overview、DTU组级panel-model；离线删除 O，其他写入 A | [DeviceController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceController.java) |
| `/api/system/device-brands、/api/device-model-management` | 品牌与型号生命周期；全量configuration为A、受限panel-configuration及rear-image为O | [DeviceBrandController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceBrandController.java)、[DeviceModelManagementController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceModelManagementController.java) |
| `/api/device-models` | visual-editor、supported-types、templates、panel-image、ports识别/生成/保存、apply-to-device等仍有处理器；不是均已退役的URL | [DeviceTemplateActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceTemplateActionController.java) |
| `/api/ports、/api/port-overview` | 配置端口查询、导航/详情、交换机实例用途、受控LED与命令状态；/api/ports写为denyAll | [PortController.java](../backend/src/main/java/com/smartpatch/panel/controller/PortController.java)、[PortOverviewController.java](../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewController.java)、[PortOverviewRealtimeController.java](../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewRealtimeController.java) |
| `GET /api/link-health` | 登录用户只读查询统一诊断 | [LinkHealthController.java](../backend/src/main/java/com/smartpatch/panel/controller/LinkHealthController.java) |
| `/api/info-points` | 台账、map-marker(s)、position、operation、room-summary/operation-detail | [InfoPointController.java](../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java) |
| `/api/mobile/info-points/{code}、/api/qrcodes` | 公开扫码详情；认证二维码PNG及批量ZIP | [MobileInfoPointController.java](../backend/src/main/java/com/smartpatch/panel/controller/MobileInfoPointController.java)、[QrBatchController.java](../backend/src/main/java/com/smartpatch/panel/controller/QrBatchController.java) |
| `/api/information-points/import、/api/rack/static-links/import` | template/validate/commit；详见导入契约 | [TemplateImportController.java](../backend/src/main/java/com/smartpatch/panel/controller/TemplateImportController.java) |
| `/api/cad/imports、/api/cad/recognition-rules` | 上传、parse、review、candidates、registration、regions、publish及楼栋识别规则维护；查看登录、写入A | [CadImportController.java](../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java)、[CadRecognitionRuleController.java](../backend/src/main/java/com/smartpatch/panel/controller/CadRecognitionRuleController.java) |
| `/api/ops-monitor` | DTU列表、snapshot、trend及主动refresh | [OpsMonitorController.java](../backend/src/main/java/com/smartpatch/panel/controller/OpsMonitorController.java) |
| `/api/dtus` | 查询、location、rs485-chain、registers/status-records/env-readings、query-*、firmware/OTA；专用CRUD拒绝，遗留heartbeat返回410 | [NmsDtuPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java)、[DtuActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/DtuActionController.java) |
| `/api/system/control-interface-test` | options、DTU topology、POST commands与命令状态；O，真实设备操作 | [ControlInterfaceTestController.java](../backend/src/main/java/com/smartpatch/panel/controller/ControlInterfaceTestController.java) |
| `/api/system/mqtt-configs、/api/mqtt/broadcast` | 活动连接配置/测试；discover及config广播与进度读取 | [SystemMqttConfigController.java](../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java)、[MqttBroadcastController.java](../backend/src/main/java/com/smartpatch/panel/controller/MqttBroadcastController.java) |
| `/api/patch-panels、/api/patch-panel-ports` | NMS配线架/端口视图、LED、事件/告警；ID按处理器的NMS实体解释 | [NmsPatchPanelPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsPatchPanelPortalController.java) |
| `/api/switches、/api/switch-ports` | 配置/观测端口、MAC、discover/poll、兼容vct-test | [NmsSwitchPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsSwitchPortalController.java) |
| `/api/scan-jobs、/api/nms-mac` | 真实SNMP任务与结果、MAC分析/事件/策略 | [ScanController.java](../backend/src/main/java/com/smartpatch/panel/controller/ScanController.java)、[NmsMacMonitorController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsMacMonitorController.java) |
| `/api/nms-vct` | options、manual/from-alert、CLI配置/探测/测试、history/jobs | [NmsVctController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java) |
| `/api/alerts、/api/alarms` | 告警列表、处置、详情、timeline/导出；alarms是别名分支 | [AlertCenterController.java](../backend/src/main/java/com/smartpatch/panel/controller/AlertCenterController.java)、[AlarmAliasController.java](../backend/src/main/java/com/smartpatch/panel/controller/AlarmAliasController.java) |
| `/api/service/commands、/api/commands` | 生产命令只读聚合含获授权的 VIEWER；遗留通用run/cancel返回410 | [ServiceCommandQueryController.java](../backend/src/main/java/com/smartpatch/panel/controller/ServiceCommandQueryController.java)、[CommandActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java) |
| `/api/work-orders及alerts/{id}/to-work-order` | 转工单、process/close为O，assign为A，logs要求登录；审计操作者取Principal，状态与日志同事务 | [WorkOrderActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java)、[WorkOrderActionService.java](../backend/src/main/java/com/smartpatch/panel/service/WorkOrderActionService.java) |
| `/api/realtime/tickets` | 认证用户申请30秒一次性WebSocket票据；返回ticket、expiresInSeconds | [RealtimeTicketController.java](../backend/src/main/java/com/smartpatch/panel/controller/RealtimeTicketController.java) |
| `/api/reports、/api/exports` | 当前存量/期间事件聚合、导出及受控下钻；筛选契约见本页Import节 | [ReportController.java](../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)、[ImportExportController.java](../backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java) |
| `/api/dashboard、/api/screen、/api/search` | 聚合、大屏资源/配置、快速与全局搜索 | [DashboardController.java](../backend/src/main/java/com/smartpatch/panel/controller/DashboardController.java)、[Phase2DashboardController.java](../backend/src/main/java/com/smartpatch/panel/controller/Phase2DashboardController.java)、[ScreenController.java](../backend/src/main/java/com/smartpatch/panel/controller/ScreenController.java)、[SearchController.java](../backend/src/main/java/com/smartpatch/panel/controller/SearchController.java) |
| `/api/phase2/{resource}、/api/phase3/{resource}` | 通用资源按phase隔离；协议事实、观测及任务资源只读，phase2其余写入为A；字段白名单不等于领域完整校验 | [ResourceRegistry.java](../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java)、[Phase2CrudController.java](../backend/src/main/java/com/smartpatch/panel/controller/Phase2CrudController.java)、[Phase3CrudController.java](../backend/src/main/java/com/smartpatch/panel/controller/Phase3CrudController.java) |
| `/api/cabinets、/api/wiring-rooms及兼容子路径` | 别名机柜、位置、图/地图对象、信息点链路/二维码、文件上传、dashboard trends等保留 | [WebPortalCompatibilityController.java](../backend/src/main/java/com/smartpatch/panel/controller/WebPortalCompatibilityController.java) |

注册表中的每个resource键、表、可写字段和搜索列集中在[ResourceRegistry.java](../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java)；调用端必须查该定义，不臆造资源名。SNMP观测ID、统一设备/端口ID和MQTT业务ID的区别见[领域身份](DOMAIN_MODEL.md#ports)。

[DETAIL-01](changes/2026-12-28-detail.md) 增补只读字段。设备总览中的交换机按设备主键关联 nms_switches，返回可空的 `collectionStatus` 和 `lastSuccessfulPollAt`，上次成功不代表本次成功。机柜 `GET /api/racks/{rackId}/mapping-sync/dtus/{dtuId}/live-preview/{queryId}` 的复核结果中 `queryPublishedAt` 为查询发布时间，端口采样和应用响应各自计时。DTU 列表和单条查询将 PostgreSQL 数组字段按 JSON 数组返回，包括 `removed_panel_addresses`。未改权限、写入或 MQTT 协议。

`GET /api/devices/management-overview` 对同一 DTU、同一资产主键、同一 `panel_id` 的有地址与无地址关系使用有地址行，台账、筛选及汇总采用同一口径。离线归属按 [V18 规则](DOMAIN_MODEL.md#schema) 展示，原始关系可通过只读资源 `dtu-panels` 查询。筛选仅匹配子项时保留上级标识。dtuGroups[].positionAbnormal 为布尔值，按筛选前同一 DTU 的有效活动资产检查位置是否从 1 连续、唯一且完整，仅供页面提示。chainPosition 为设备上报的级联位置，modbusAddress 为总线地址。端口概览 panelPosition 与 DTU 链路 chain_position 使用同一上报值。位置为空时不按地址、数组次序、历史人工值或机柜 U 位补齐。

`DELETE /api/devices/{id}/offline` 允许 O 角色删除离线 MQTT 资产，id 为 devices 主键，无请求体。服务端在同一事务锁定控制器和关系，复核归属及状态。单删配线架须为 OFFLINE，包括 V28 可唯一定位的运行缺报。仅凭注册缺号不授权删除。删除后同事务复核该组和级联告警，保留其他故障。未知和上级不可达均不允许单删。删除 OFFLINE 的 DTU 时包含其全部归属配线架，保留已迁走的资产。同步清理相关端口、静态及规划链路、运行投影与控制器级联记录。成功返回 deleted、id、deletedPanels（实际删除配线架数）。无权限返回 403，资产不存在返回 404，状态或归属冲突返回 409。原通用删除权限不变。

`PUT /api/port-overview/ports/{portId}/purpose` 仅 SUPER_ADMIN、ADMIN。使用 ports.id，请求 purpose 为 BUSINESS、MANAGEMENT、CONSOLE、CONTROL、POWER、OTHER、UNKNOWN，或 MODEL 恢复型号默认。expectedVersion 原样提交详情的 purposeVersion。成功返回端口详情，含 portPurpose、purposeOverridden、modelPortPurpose、purposeVersion。非启用交换机、无效用途或缺少恢复来源返回 400。过期版本、活动规划改为非业务用途返回 409。业务错误读取 message。操作记入 SWITCH_PORT_PURPOSE 审计，不发设备指令。

`GET /api/port-overview` 与设备导航、详情排除 DTU 本体。无端口设备的 portCount 为 0，详情 ports 为空数组，不计入端口统计。

`GET /api/nms-mac/timeline`、事件详情及仪表盘近期事件共用位置查询。switch_name、port_name、info_point_code 优先用事件快照。历史证据不足时字段可空。名称可还原但实体已删除时，不提供失效的实体跳转。

`PUT /api/devices/{id}` 首次上架 MQTT 配线架时，若请求省略 `dtuControllerId`，服务端按配线架资产主键确认已有活动控制关系。控制 DTU 须为未归档的 MQTT DTU，配线架已登记租户时须与 DTU 租户一致。查无有效关联时返回 400。有有效关联时沿用该配线架的 MQTT 身份，按设备型号校验机柜容量和 U 位占用并保存安装位置。设备更新及 `PUT /api/devices/{id}/rack-placement` 提交的 dtuControllerId 必须匹配活动注册关系，否则返回 409。

### 关键REST写入契约

| 操作 | 请求与结果 |
|---|---|
| 型号配置 | PUT /api/device-model-management/models/{id}/configuration；panel-configuration为受限样张/端口保存；removed_port_ids必须与服务端差集一致；字段由DeviceModelManagementService解析 |
| 规划创建/预检 | POST /api/racks/{rackId}/planned-links及/precheck；portAId/portBId（亦接受snake_case），portBId 为空表示直连，portAId 必须是交换机端口主键，直连创建必填 infoPointId；label 可选 |
| 移动/信息点 | PATCH .../planned-links/{linkId}/endpoint：movingEnd、targetPortId、expectedVersion、可选traceId（接受snake_case）；PUT .../info-point：仅经配线架的手工链路允许 infoPointId 为空 |
| 核验/映射 | POST .../{linkId}/verify 向目标 panel_id 发送 READ_PANEL_STATUS，发布成功返回 PENDING；无有效目标、离线或同类查询在途返回 409，缺少规划返回 404；3.5 的 STATUS 采样完成查询，目标端口缺失、旧回包及超时记 UNKNOWN；单端 mapping-sync 保留 VALUE / CLEAR，直接 CURRENT 或省略模式返回 409，采用现场值走下述实时预览。历史恢复保留 GET all/preview 和 POST all，仅用于已保存策略重发；GET mapping-sync/commands/{commandId}读结果 |
| 控制测试 | POST /api/system/control-interface-test/commands：{dtuId,command,target,params}，dtuId为DTU台账主键；options/topology提供真实选择；GET commands/{commandId}读取结果和关联的MQTT回包 |
| MQTT配置 | POST/PUT /api/system/mqtt-configs：client_id/broker_uri/username/password/root_topic/customer_id/enabled；client_id由环境约束；专用响应脱敏；root_topic支持多层并统一规范化。管理员 POST /api/system/mqtt-configs/{id}/test 返回 id、mqtt_status、message。启用行复用已订阅连接或立即建立长期连接，失败开启新一轮重试。停用行只短暂探测 |
| 发现/配置下发 | POST /api/mqtt/broadcast/discover可带customerId/customer_id。POST /config含customer_id、scope=ALL、config_version、可选force_apply及items，走租户广播并由GET config/{messageId}跟踪；scope=SELECTED返回400，当前DTU固件不支持指定设备下发 |
| SNMP扫描 | POST /api/scan-jobs选择起止IPv4范围，只筛选已有合规交换机；GET /{id}和/{id}/results读取持久化进度/结果 |
| VCT | POST /api/nms-vct/manual使用query devicePortId优先、兼容switchPortId、impactConfirmed；202返回异步任务，GET /jobs/{jobId}读取，非同步检测值 |
| 服务中心 | GET /api/service/commands聚合查询，位置来自当前资产；广播无单台位置；不提供生产页运行/取消入口 |

`POST /api/device-model-management/models` 和完整 `PUT /api/device-model-management/models/{id}/configuration` 接收两个内置配线架编码。可选布尔值 supports_rfid 为真时后端选 ELECTRONIC_PATCH_PANEL，为假选 PASSIVE_PATCH_PANEL，省略则沿用提交编码。panel_medium 取 COPPER 或 FIBER，新增省略默认 COPPER，编辑省略保留原介质。非配线架禁止提交 RFID 或指定介质。受限 panel-configuration 不修改这些属性。读取时按 device_category 回显 RFID，型号和 visual-editor 返回 panel_medium。编辑器的 panel_referenced 表示 DTU 默认或 nms_patch_panels 引用，与 device_count 一起决定锁定。已引用时修改属性返回 409。设备、型号和模板操作的 ResponseStatusException 响应保留 HTTP 状态码，并返回 status 和 message，页面可显示具体限制原因。

型号目录保留已完成的光纤型号。设备选型分页 `GET /api/phase2/device-models` 仅列出已完成且非光纤的型号。设备建档、DTU 选型、旧端口识别、模板配置与应用均拦截光纤。保存型号按 port_types.interface_category 与 media 同时校验，不将支持光模块的 SLOT 作为光纤接口。既有铜缆型号可保留未改类型的历史端口。

`GET /api/device-models/supported-types` 返回 `standardUHeights`、`sampleWidth` 和 `sampleHeightPerU`。内置 1U 和 2U 选项的 `samples[].width`、`samples[].height` 对应实际 PNG 的 3200 × 300 和 3200 × 600 像素。`POST /api/device-models/panel-image` 接收 `modelId` 和 multipart `file`，按保存的高度优化图片。管理员可传 `uHeight` 指定待保存的高度。返回 `width`、`height` 为输出 PNG 画布像素，`originalWidth`、`originalHeight` 为上传源图像素。每次上传分配独立 `url`，配置保存后型号才引用该地址。已有上传路径继续可读。

`PUT /api/device-model-management/models/{id}/rear-image` 接收 multipart `file` 与 `expectedVersion`，按型号在库的高度生成同规格画布。成功返回 `id`、`panel_rear_image_url` 和更新后的 `version`，与正面配置共用版本校验，冲突返回 409。上传即更新型号背面地址、版本和更新时间。型号目录、型号编辑和机柜可视化返回可空的 `panel_rear_image_url`。运维人员可上传正背面样张，输出按型号在库的 U 高确定。1U、2U、4U 分别为 3200 × 300、3200 × 600、3200 × 1200，将原图拉伸铺满目标画布。自建型号缺少背图时，型号页和机柜使用正面图，内置型号保留专用背图。正背面均接受 PNG、JPG、JPEG，大小上限取 `APP_UPLOAD_MAX_FILE_SIZE_BYTES`，输出 PNG 跟随现有持久化目录。

型号页使用 `POST /api/device-models/{id}/ports/detect?save=false`。已上传图片传 `imageUrl`，内置样张传 `imageUrl` 和 `imageData`。响应 `imageWidth`、`imageHeight` 为坐标基准；`calibrated=true` 表示命中了当前内置源图的标注。未匹配的图片使用像素候选和建议编号，需对照实物确认。

手动规划在选择信息点前调用预检，提交时再次校验。规划业务校验失败返回 HTTP 400 和安全的 message。端口须为 RJ45 铜缆业务口，UNKNOWN 用途须先核实。直连不要求信息点 IP、MAC、主机名或联系人。

页面的直连信息点包括无中间端口和经普通架端口两种请求。下文接口中的直连指无中间端口，包含经无端口理线架走线。经普通架时仍传真实 portBId，查询信息点使用 panelPortId。

机柜快照 device.routeEligible 标识无端口走线候选。POST /api/racks/{rackId}/planned-links 及其 /precheck 接受可选 routeDeviceId（设备主键），仅限无中间端口的手工直连，须符合[同柜走线规则](DOMAIN_MODEL.md#运行-schema)。PUT /api/racks/{rackId}/planned-links/{linkId}/info-point 省略该字段保留原值，显式 null 清除，沿用版本检查与写权限。规划行返回 route_device_id、route_device_code、route_start_u。端口概览与信息点 topology 使用 routeDeviceCode、routeStartU。移动端信息点 routedLinks 返回已登记的途经走线。静态导入列保持不变。

机柜 GET /api/racks/{rackId}/available-info-points 的 panelPortId 与 switchPortId 二选一。直连用 switchPortId。直连返回 port_b_id=null、verification_state=DIRECT、verification_reason_code=NOT_APPLICABLE，端口概览 state=DIRECT、plannedStatus=PLANNED。链路诊断的 management、rfid 为 NOT_APPLICABLE。直连没有重新核验或映射下发能力。

LINK-04 GET /api/link-health 的 rows 增加可空 panel_type、wiring_confirmed_at、wiring_confirmed_by，来自当前规划，独立于诊断缓存和业务在线状态。panel_type 保留原设备类型编码（内置普通架为 PASSIVE_PATCH_PANEL）。内置及符合[端口规则](DOMAIN_MODEL.md#运行-schema)的自定义普通架规划返回 verification_state=PASSIVE、verification_reason_code=NOT_APPLICABLE 和可空 wiring_confirmed_by、wiring_confirmed_at。两端口 state=PASSIVE，verificationStatus、诊断 management 和 rfid 为 NOT_APPLICABLE。端口详情、信息点 operation-detail 的 topology 返回 wiringConfirmedAt，信息点 comparisonStatus 为 PASSIVE。移动端详情追加 passiveLinks，含活动普通架两端编号、端口名、static_link_id 和 wiring_confirmed_at。设备和端口概览 summary.passivePanels 单计内置普通架，端口 summary.passive 计可见规划端口。

POST /api/racks/{rackId}/planned-links/{linkId}/confirm-wiring 需要机柜写权限和 expectedVersion。仅允许有信息点的活动普通架规划。锁定规划后校验版本，记录当前用户和时间，递增版本并写 RACK_WIRING_CONFIRM 审计，返回更新行。缺版本或类型不适用返回 400，过期返回 409，非所在柜或非活动返回 404。

机柜 planned-links 和 visualization 的 plannedLinks 共用读模型。verification_state、verification_reason_code 和 verification_level 表示配线架 RFID 核验。switch_diagnostic_status 为 OBSERVED / UNBOUND / OFFLINE / STALE，最近采集的管理状态、运行状态、时间与最近有效变化独立展示。mapping_version、applied_mapping_version、mapping_applied_jumper_uid、mapping_last_error_code/message 分别展示平台请求、设备确认及交付错误。

表内请求例子为字段结构说明，不是可直接使用的现场参数。服务端详细校验来源：[DeviceModelManagementService.java](../backend/src/main/java/com/smartpatch/panel/service/DeviceModelManagementService.java)、[RackTopologyController.java](../backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java)、[ControlInterfaceTestService.java](../backend/src/main/java/com/smartpatch/panel/service/ControlInterfaceTestService.java)、[SystemMqttConfigController.java](../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java)、[MqttBroadcastService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java)、[ScanController.java](../backend/src/main/java/com/smartpatch/panel/controller/ScanController.java)、[NmsVctController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java)。

控制测试状态接口的 `responses` 按接收顺序返回已关联的上行报文。每条包含实际 `topic` 和完整信封的缩进 JSON 文本 `payloadText`。3.8 命令返回结束该命令的回包，状态查询返回已满足等待项的回包，查询全部配线架时可在等待期间逐条查看。READ_PANEL_STATUS 发在面板状态主题上的回包（type=RESPONSE）也列入，仅作证据，不完成查询。没有可读取的关联报文时返回 `[]`。

<a id="exceptions"></a>
### 兼容入口约束

- 通用GET从mqtt-configs、notification-configs响应移除password、smtp_password，只返回password_configured、smtp_password_configured布尔标志；更新请求中的空值、null或`********`不覆盖已存密码。
- export-jobs、qr-batch-jobs、dtus、dtu-heartbeats、commands、command-logs、mqtt-messages、dtu-panels、dtu-port-states、dtu-env-readings、alerts、alert-events、report-snapshots、notification-events、work-orders、work-order-logs在通用入口只读，写请求返回405。
- POST /api/commands/{id}/run、/cancel及POST /api/dtus/{id}/heartbeat是已关闭兼容动作，认证且具备O角色的请求返回410；调用方必须改用控制测试、DTU专用查询/OTA、映射同步等正式入口。平台不再通过HTTP伪造MQTT心跳事实。
- 原actual-links、demo/events、GIS/inspection等退役接口不纳入可用目录；残留表/路由名不证明恢复能力。

<a id="realtime"></a>
### 综合运营大屏

- `GET /api/screen/overview` 保留原字段，新增 `alertSummary.total` 与 `alertSummary.bySeverity`。两者统计所有活跃告警，与 `activeAlerts` 共用活跃口径。列表按等级、时间降序取前十条，等级依次为 CRITICAL、MAJOR、WARNING、MINOR、其他。
- `buildings` 增加 `dtu_total`、`dtu_online`、`alert_count`。楼栋、楼层和机柜的 DTU 计数均排除归档记录，空间计数只覆盖已关联机柜的资源。楼层和机柜告警数与楼栋统计使用相同的解析逻辑。
- `activeAlerts` 增加 `alert_type` 及可空的 `building_id/name`、`floor_id/name`、`rack_id/name`。使用 RACK、配线架观测端口或配置端口的主键关系定位。配线架投影与正式设备上架记录冲突时不返回空间位置。未定位的记录仍参与全局统计。
- `GET /api/screen/digital-twin?buildingId={id}` 保留楼栋、楼层、房间、机柜响应。大屏沿用 `/maps`、`/cad/floors/{id}/geometry`、`/floors/{id}/markers` 和 `/info-points/map-markers`，仅凭当前图纸内已发布的 CABINET 与本层正式机柜 ID 映射定位，缺少可靠坐标时保留列表。`patchPanelPortUsage.abnormal` 单独统计，可以与占用重叠。
- `GET /api/alerts?active=true` 增加活跃过滤及分页，覆盖 ACTIVE、ACKED、PROCESSING 并排除历史终态。既有状态参数及 `/api/alarms` 默认行为延续。大屏传 `/phase2/alerts?alertId={id}` 打开指定告警详情，后端鉴权与处置权限沿用现有规则。

## 实时通道与文件

GET /api/port-overview/events为认证text/event-stream；只发变化标识，客户端合并通知后静默重读 REST，保留当前面板与交互状态。事件只用于刷新客户端数据。Nginx关闭此路径缓冲并透传Authorization。该流已提交后，MVC 在异步派发时处理已识别的客户端断连，不向断开的连接追加错误响应。

/ws/racks按rackId订阅，/ws/alerts广播告警。浏览器先以Bearer JWT调用POST /api/realtime/tickets，再将返回ticket作为WebSocket query参数；服务端在握手时一次性消费，缺失、过期或复用均返回401，并将登录用户设为WebSocket Principal。默认有效期30秒，票据保存在单Backend进程内。公开/uploads由Backend本地文件服务提供；它与mobile公开详情一起属于明确可见范围，不是统一私有下载服务。证据：[WebSocketConfig.java](../backend/src/main/java/com/smartpatch/panel/config/WebSocketConfig.java)、[WebSocketTicketService.java](../backend/src/main/java/com/smartpatch/panel/security/WebSocketTicketService.java)、[realtime.ts](../frontend/src/utils/realtime.ts)、[nginx.conf](../frontend/nginx.conf)。

<a id="mqtt"></a>
## MQTT Topic与Payload

运行默认根为`线架系统`，`root_topic`可为单层或多层，例如`公司/园区/线架系统`。保存时去除尾部`/`，拒绝开头`/`、空层级和MQTT通配符`#`/`+`；入站先精确匹配完整根前缀，再解析以下相对结构，相似前缀不匹配。设备身份/状态语义见[DOMAIN_MODEL](DOMAIN_MODEL.md#edge)。

| Topic | 方向/类型 |
|---|---|
| {root}/{customer_id}/dtu/{dtu_id}/register | 上行REGISTER |
| {root}/{customer_id}/dtu/{dtu_id}/status | 上行STATUS，含LWT与OTA状态分支 |
| {root}/{customer_id}/dtu/{dtu_id}/control | 下行CONTROL |
| {root}/{customer_id}/dtu/{dtu_id}/response | 上行RESPONSE |
| {root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/event | 上行EVENT |
| {root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/alarm | 上行ALARM |
| {root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/status | 上行STATUS；READ_PANEL_STATUS回包为RESPONSE |
| {root}/{customer_id}/jumper/{dtu_id}/status | 上行STATUS汇总 |
| {root}/{customer_id}/env/{dtu_id}/sensor | 上行STATUS环境采样 |
| {root}/broadcast/dtu/discover、{root}/broadcast/dtu/config | 下行DISCOVER/CONFIG；租户在Payload筛选 |

通用信封为msg_id、timestamp（Unix毫秒）、dtu_id、type、payload；广播dtu_id为PLATFORM。LWT允许省略msg_id/timestamp。对控制指令的响应在信封顶层和payload各带一份original_msg_id，平台从payload读取。Topic、信封和panel载荷身份大小写精确匹配；绑定运行租户时拒绝其他租户，空配置租户表示当前Broker内不限制单一租户。

上行消息按协议定义处理字段；信封、payload及嵌套数组对象中的非规范新增字段一律忽略，不校验其类型、格式或值，不映射到业务字段，不影响规范字段的校验和处理。原始收件箱及消息审计仍完整保留报文。`panel_uid`只在设备侧RS485地址配置中定义，不属于REGISTER、Panel STATUS或Jumper STATUS的MQTT字段，携带时按新增字段忽略。

| Payload分支 | 当前主字段与校验 |
|---|---|
| REGISTER | firmware_version、network_type、panel_count、uptime、panels；可选hardware_version、signal_strength、discovery_request_id；network_type为ethernet/wifi/cellular，兼容旧固件的4g/5g；uptime为非负毫秒时长；panel_count 与数组长度各为 0～247，数量不符接收并告警；panel含panel_id/address/position |
| DTU STATUS | network_status、panel_online/offline、mqtt_connected、rs485_status；可选 CPU/内存及 panel_count（0～247，省略保留）；OTA和LWT按独立分支校验 |
| EVENT | panel_id、port_id、event_id、event_type及jumper_uid/previous_jumper_uid；CONNECT新有旧空、DISCONNECT新空旧有、MOVE新旧均有且不同 |
| ALARM | panel_id、port_id、alarm_type、severity、expected_jumper_uid、actual_jumper_uid；ILLEGAL_CONNECT实际UID与期望不同，ILLEGAL_DISCONNECT实际为空；WARNING/CRITICAL |
| Panel STATUS | panel_id/position/address/online/last_poll_time/ports；采样与映射复核允许 last_poll_time 最多晚于 timestamp 1 ms；ports含port_id、status、jumper_uid等快照字段 |
| Jumper STATUS | panels数组，逐面板panel_id/position/ports；保留端口观测，按已确认的活动配线架关系更新运行状态与核验；未知配线架等待带地址的REGISTER或Panel STATUS建档 |
| ENV | temperature/humidity/sensor_update_time可缺；无采样时间只记日志，不写读数；有效湿度0～100 |
| RESPONSE | original_msg_id、command、success、result、error_code、error_message；成功为success=true、error_code=0、对象result、null错误描述，BROADCAST_CONFIG幂等跳过为success=true且error_code=1011；失败为success=false、null或空对象result、非空错误描述，error_code缺省按0处理、非0须在白名单内；错误码白名单见Validator |
| 配置items | heartbeat_interval 10～3600、poll_interval_ms 100～10000、modbus_timeout_ms 200～5000、mqtt_keepalive 10～300、event_debounce_ms 0～5000、alarm_enabled布尔；其他键拒绝。v3固件对mqtt_keepalive、modbus_timeout_ms、event_debounce_ms仅保存不生效 |

3.5 / 3.6 快照按端口隔离。面板结构错误仍拒收。无效编号跳过，重复编号、字段冲突或读卡失败写物理 `UNKNOWN`，当前 UID 为空，保留原报文。`UNKNOWN`、`DISCONNECTED` 带 UID，或 `CONNECTED` 缺少 UID，均视为读数不确定：端口总览 `telemetryKnown=false`，机柜与链路核验显示未知，活动告警保持。`ILLEGAL` 按 v3 分两种：带 UID 为非法插入，保留卡号并判已连接；空 UID 为读卡成功的非法拔出，判物理断开并作为可信采样。告警解除规则不变，仍要求实测卡号等于已应用期望，无卡只在无已应用期望时解除。硬件映射预览仍要求全量可信采样。EVENT、ALARM 和命令校验不变。

逻辑端口1～24；address 1～247，position 为 1～247 的整数，REGISTER 和 Panel STATUS 均写入位置，跳线 STATUS 只校验位置。REGISTER 的 position 为列表顺序，Panel STATUS 的 position 默认等于 address，两处口径不同时以较新样本覆盖。panel_id 默认 `PANEL_{dtu_id}_{address}`，DTU 可经 `panel_id_mapping` 自定义；平台要求非空、不超过128字符、不含 `/`、`+`、`#` 和空白，不再要求等于默认形式，资产身份仍按 DTU + address 识别。上报 jumper_uid 为16位大写hex（前4位 DTU 前缀 + 后12位硬件卡号）；平台下发与比对按后12位卡号，期望值接受12位或16位，台账保留上报原值。该表提炼主字段，完整字段以[协议源](线架系统功能需求与MQTT协议设计v3.md)对应消息章节为准，不因实现读取了额外字段而将其升级为协议要求。字段存在、null和必填条件的校验实现见[MqttProtocolValidator.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)，Topic路由见[MqttTopicRouter.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopicRouter.java)。

跳线状态是配线架端观测，不能构造精确跳线对。

### 控制命令与完成主题

CONTROL.payload={command,target,params}。下表target为报文目标，不是REST主键。

| command | target / params | 完成判据 |
|---|---|---|
| SET_PORT_LED | panel_id；port_id、led_mode=OFF/BLINK_RED/BLINK_GREEN/BLINK_BLUE | 3.8 response |
| READ_PANEL_STATUS | panel_id或all | patchpanel status等待集合 |
| QUERY_JUMPER_STATUS | all | jumper status |
| QUERY_ENV_SENSOR | all | env sensor |
| QUERY_DTU_STATUS | dtu | dtu status |
| SYNC_PORT_MAPPING | panel_id；port_id、jumper_uid（12或16位，null清除） | 3.8 response后更新已应用映射 |
| SYNC_ALL_MAPPING | all；mappings 数组元素为 panel_id、port_id、jumper_uid，不下发 position | 3.8 response；范围为整个DTU |
| REBOOT | dtu | 3.8 response |
| OTA_UPGRADE | dtu；firmware_url、firmware_version、file_size、checksum_type=MD5/SHA1/SHA256、checksum、可选force_upgrade | 多阶段response/status，最终目标版本REGISTER确认 |

正式测试入口支持其中除OTA的8种，OTA独立入口。v3 没有 `APPLY_DTU_CONFIG`，平台不再创建或下发该命令，历史任务与回包仍按 3.8 解码展示。四类查询由状态主题完成，不套用“每个命令一条response”的概括。READ_PANEL_STATUS 的回包发在面板状态主题（type=RESPONSE），按 original_msg_id、租户和 DTU 关联查询命令并写入命令日志；端口状态和查询完成仍由其后的 STATUS 采样驱动，回包不提前完成查询。正式response同时关联租户、DTU、命令、original_msg_id；查询、映射及OTA有准备/超时状态；旧通用run已关闭。

发现广播以request_id关联REGISTER的discovery_request_id，可用空租户发现全部；配置下发只支持按已注册租户广播，要求明确租户、config_version/items，按BROADCAST_CONFIG response统计租户目标快照。success=true且error_code=1011表示设备已有同版本配置而跳过应用，任务记未知并保留1011，须人工核查。发布、响应、完成及失败分别保留，不把发布成功当设备执行成功。

默认QoS=1；panel status/env订阅QoS=0，其余用配置值；下发retained=false。入站独立收件箱、未知DTU重放与错误持久化见[架构](ARCHITECTURE.md)。

原始协议[源文件](线架系统功能需求与MQTT协议设计v3.md)与[帮助页副本](../frontend/public/docs/mqtt-protocol.md)当前一致。REGISTER 和配线架 STATUS 不再要求 panel_id 等于 `PANEL_{dtu_id}_{address}`。资产身份按 DTU + address 识别，DTU 或 address 变化视为新资产，机柜/U位变化不改变身份；同一 DTU 上 panel_id 与 address 的对应关系与建档值不一致时，该条观测不更新状态，原报文保留在收件箱。v3 待设备方确认的四项（firmware.json 版本字段名、离线 STATUS 的 last_poll_time、position 口径、0x10 寄存器映射）见[变更记录](changes/2026-12-24-mqtt-v3.md)。后续协议变更仍须同步源、副本、校验/处理器和测试，并明确设备兼容影响。

证据：[MqttStatusCommandTracker.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttStatusCommandTracker.java)、[MqttCommandTimeoutService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttCommandTimeoutService.java)、[MqttBroadcastService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java)、[NmsMappingSyncService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsMappingSyncService.java)、[MqttMessageProcessor.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)。v3适配的方案取舍见[适配方案](SPP-mqtt-v3-design.md)，组件职责见[架构](ARCHITECTURE.md#mqtt-v3)。

<a id="rs485"></a>
## RS485与外部设备责任

设备协议为9600/8N1 Modbus-RTU：0x03读保持寄存器，0x06写单寄存器，0x10写多寄存器（v3固件用其下发24路期望卡号，寄存器映射待设备方补充），0x40～0x44发现/分配/确认地址。LED寄存器0x0001值为(port_id << 8) | color_mode，模式0/1/2/3对应灭/红闪/绿闪/蓝闪；端口n卡号起始为0x0002+(n−1)×4，占4寄存器，CRC低字节在前。

具体帧和时序仅引用[设备协议第6章](线架系统功能需求与MQTT协议设计.md#6-dtu-与配线架间协议modbus-rtu)，平台无固件或串口执行实现，不能把文档示例及247地址上限称作现场实测。

<a id="switch"></a>
## SNMP、SSH与VCT

VCT-02 · GET /api/nms/observations/traps 和返回相同 receiver 的概览增加 `receiver.lastRejection`。无记录时为空对象，否则包含 source、version、time（UTC ISO 时间）、reason（原因码）。仅保留当前进程最近一次拒收，成功接收不会清除。累计 rejected 包含身份及协议拒收。详见[取证步骤](changes/2026-12-17-h3c-vct.md)。

H3C_COMWARE 的 SSH、Telnet VCT 使用独立会话，按用户、系统、目标物理接口视图依次核对提示符，在接口执行一次 `virtual-cable-test` 并直接读取结果。GET /api/nms-vct/jobs/{jobId} 沿用 pair_status_json 的 overall 或 pairA 至 pairD，线对状态 OPEN 的 lengthMeters 为故障距离。任务失败时 error_message 提供执行阶段和安全诊断，脱敏回显仍受 /output 权限限制。

管理员 PUT /api/nms-vct/switches/{id}/cli-config 的 protocol 为 SSH（省略默认）或 TELNET。沿用 sshPort 和读取字段 ssh_port，默认分别为 22、23。切换协议须重填密码，SSH 必填 hostKeyFingerprint。配置与 readiness 返回 protocol。执行模式 SSH_CLI 或 TELNET_CLI，不自动降级。Telnet 仅支持用户名、密码和交互式命令提示符，不支持额外验证码、二次登录和提权。Telnet 仅限隔离管理网，传输无加密和主机身份验证。

GET /api/nms/observations/traps 的 receiver 增加 address、port，容器模式显示宿主管理地址。启用方法见[部署手册](DEPLOYMENT.md#trap)。

`POST /api/devices` 和 `PUT /api/devices/{id}` 允许交换机的 `ipAddress`、`snmpVersion`、`snmpCommunity` 分别留空，空白归一为 `null`。`snmpVersion` 填写时仅接受 v1 或 v2c。旧 v3 可查看，保存时可清空版本或改为受支持的版本。设备型号及上架校验继续按设备规则执行。

Trap 使用 UDP 源地址校验，要求唯一启用采集的活动 SWITCH 资产与目标的管理 IP、版本、团体字一致，再校验请求版本与团体字。v1 使用 enterprise、agentAddress、genericTrap、specificTrap、timeTicks，v2c 记录 requestId、errorStatus、errorIndex，事件 OID 来自 snmpTrapOID。参数数组按报文顺序保留重复项，包含 oid、syntax、tag、value、hex、name、meaning。计数值使用字符串，字节串以 hex 为准，合法文本另供阅读。只取唯一正 ifIndex，不据此推断物理端口。仅标准或显式映射的通知安排复查。[范围与启用](DEPLOYMENT.md#trap)

SNMP4J Collector 从管理 IP、受支持版本和团体字均已配置的目标读取系统、接口和 MAC。清空任一配置后，已有目标保留历史观测并暂停 SNMP 采集。资料补齐后复用原目标。OID、端口命名、物理识别及绑定以 [Snmp4jNmsSwitchCollector.java](../backend/src/main/java/com/smartpatch/panel/service/snmp/Snmp4jNmsSwitchCollector.java) 和 [NmsSnmpPollingService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java) 为准。扫描范围为已配置交换机，覆盖 v1/v2c 支持的系统、接口及 MAC 数据。

`dot1dTpFdbAddress` 和 `dot1dTpFdbPort` 支持同一表列内乱序返回的唯一 OID。MAC 地址和转发表端口按索引关联，桥端口通过 `dot1dBasePortIfIndex` 映射到观测接口。两列遇到重复 OID、超时或协议错误则终止采集。接口列和桥端口映射列校验 OID 递增。

VCT只使用固定Huawei VRP/H3C Comware/Cisco IOS适配器；接口名严格校验，不接受任意CLI。SSHJ连接固定SHA-256主机指纹，密码经部署密钥AES-GCM加密，探测只提供待核对候选值；不自动enable提权。[VctVendorProfile.java](../backend/src/main/java/com/smartpatch/panel/service/vct/VctVendorProfile.java)、[SshjSwitchCliClient.java](../backend/src/main/java/com/smartpatch/panel/service/vct/SshjSwitchCliClient.java)、[VctCredentialCipher.java](../backend/src/main/java/com/smartpatch/panel/service/vct/VctCredentialCipher.java)。

任务状态PENDING/RUNNING/COMPLETED/FAILED/UNSUPPORTED；检测结果NORMAL/FAULT/FAILED/UNSUPPORTED/UNKNOWN。每交换机同一时刻最多一个等待/执行任务，保存四线对、长度、故障距离和受限原始回显；结果由[VctResultParser.java](../backend/src/main/java/com/smartpatch/panel/service/vct/VctResultParser.java)解析。impactConfirmed是实际影响确认；任务受理不等于完成，实机兼容性未验收。

OTA固件包为v3 4.9的`.tar.gz`应用包，内含`firmware/firmware.json`、`backend/**`、`frontend/dist/**`。`POST /api/dtus/firmware/upload`以multipart的file上传，仅限ADMIN、SUPER_ADMIN，只接受`.tar.gz`：流式落盘到`uploads/firmware/`并计算整包SHA-256，读取包内`firmware/firmware.json`的`firmware_version`（或`version`）作为版本，不整包读入内存、不解包到磁盘。单包上限`APP_FIRMWARE_MAX_FILE_SIZE_BYTES`（默认64 MiB），`firmware.json`不超过64KB，读到清单前累计扫描不超过256 MiB或20000个条目。返回firmwareVersion、firmwareUrl、relativeUrl、fileSize、checksum、checksumType=SHA256、forceUpgrade=false；被拒或无法解析的包返回400并删除已落盘文件。`POST /api/dtus/{id}/ota-upgrade`接受firmwareUrl、firmwareVersion、fileSize、checksumType（MD5/SHA1/SHA256）、checksum及可选forceUpgrade，校验下载地址为HTTP(S)及校验值位数。授权域名、下载安装和回退属于设备侧责任。[NmsDtuPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java)、[DtuFirmwarePackageService.java](../backend/src/main/java/com/smartpatch/panel/service/DtuFirmwarePackageService.java)。

<a id="import"></a>
## 数据导入与导出

### Excel

GET `/api/information-points/import/template`和`/api/rack/static-links/import/template`返回现行空XLSX。对应POST validate接受multipart字段file（xlsx/xls），返回importId、createdAt、expiresAt、total、validCount、invalidCount、rows[{rowIndex,valid,data,errors}]；POST commit JSON引用importId，onlyValid默认true，信息点duplicateStrategy为overwrite/skip/error（默认overwrite，未知值也回落overwrite）。成功/失败行数以返回结果为准，不能按HTTP200宣称整批成功。

- 信息点Sheet匹配“信息点”，15列顺序：楼栋名称、楼层名称、楼层号、房间名称、房间号、房间类型、信息点ID、信息点IP、信息点MAC、信息点主机名称、部门、联系人、电话、类型、重要程度。
- 静态链路Sheet匹配“静态链路信息”，原 A–R 共 18 列，顺序分三组：交换机7列（楼栋名称、楼层名称、房间名称、房间类型、交换机ID、交换机端口ID、交换机端口名）；配线架6列（楼栋名称、楼层名称、房间名称、房间类型、配线架ID、配线架端口）；信息点5列（楼栋名称、楼层名称、房间名称、房间类型、信息点ID）。直连时 H–M 六列全空，其他列必填。经配线架时 A–R 必填。下载模板另含 S“交换机机柜编号”、T“配线架机柜编号”、U“配线架类型”及填写说明。跨柜必填 S、T，兼容旧 20 列和同柜 18 列。直连 T、U 留空。U 可选普通配线架或电子配线架，自定义普通架兼容原类型编码，留空按台账识别，冲突拒绝。预览经架行增加 panelType 设备类型码。提交逐行锁定端口并复核机柜及类型。已解除的静态记录保留，重新导入生成独立编号。预览有效行返回 direct 布尔值。直连静态记录仅包含信息点、交换机端口两个节点与一个线段。不创建缺失位置。
- 表头数量/顺序严格；静态附件旧4列及IODemo/demo不是当前模板。信息点导出同15列，可重新导入。端口ID含义见[领域标识](DOMAIN_MODEL.md#ports)，不能传数据库主键代替模板中的业务端口编号。
- 预览为Backend进程内有界缓存，默认有效30分钟、最多100份且合计50000行，默认每60秒清理过期项；容量满返回429。提交开始即原子占用并移除importId，同一预览的并发或重复提交只有一个请求可执行；每行独立事务，整批可能部分成功。Backend重启、预览过期、正在/已经提交或请求切换实例后，提交返回400并要求重新上传校验；已提交数据不会撤销。多实例部署需粘性会话或接受重新校验。

字段格式、位置/枚举、重复策略及响应计数的唯一实现来源：[TemplateExcelImportService.java](../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)。旧附件适用范围见[历史导入样例](LEGACY_IMPORT_SAMPLES.md)。

### 报表

GET `/api/reports/{type}`、`/{type}/export`和`/{type}/drilldown`使用相同集合与筛选。汇总响应声明`semantics/dateField/keywordEnabled/dateEnabled/drilldownEnabled`；页面保存最近成功生成的类型与筛选快照，条件变化后必须重新生成才能导出或下钻。不支持的类型或筛选返回400。

| type | 口径 | 可用筛选 | 下钻维度 |
|---|---|---|---|
| info-point-usage | 当前信息点状态 | keyword | status |
| department-info-points | 当前信息点部门；无profile/空部门归“未设置” | keyword | department |
| patch-port-usage | 当前电子配线架配置端口状态；不含交换机/其他设备端口 | keyword | status |
| assets | 当前楼栋、房间、机柜、设备、端口数量 | 无 | 无 |
| devices | 当前设备清单 | keyword | 无 |
| links | 当前`static_links`状态 | keyword | status |
| commands | 期间创建的命令及当前状态 | keyword、startDate/endDate按`created_at` | status |
| port-alerts | 期间首次发生的端口告警；只含PATCH_PANEL_PORT/DEVICE_PORT来源 | keyword、startDate/endDate按`first_seen_at` | alert_type |

日期格式为`YYYY-MM-DD`，开始日包含00:00起，结束日包含全天并以次日00:00为排他上界；结束日不得早于开始日。当前存量报表拒绝日期参数，不提供历史时点快照。静态/信息点/指令其他正式导出见[ImportExportController.java](../backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java)。

下钻另接收`page`（默认1）和`size`（默认20，范围1～100），返回`total/page/size/pages/rows`；排序使用稳定的事件时间或主键倒序，前端可翻阅超过100条的完整结果。`devices`是明细表，不绘制count柱图；其余聚合报表只用响应中的count绘图。

### CAD

[CAD-20](changes/2026-12-28-cad20.md) 在任务详情返回 `sheets[].previewIssue`（正常为空串），旧房间可含 `measurementWarning`。转换结果的图框增加 `drawingPaths`，房间证据可含 `areaAnnotation {text,sourceHandle,explicit}`，前端在房间的 `evidence.evidence` 下读取。无单位数字仅作疑似标注。空图诊断为 EMPTY_PREVIEW 或 HIDDEN_PREVIEW。

管理员 POST `/api/cad/imports/{id}/sheets/{sheetId}/repair-preview?reviewVersion=...` 返回入队后的任务详情，沿用进度查询。限当前版本可复核任务内未入账的异常图框，允许其他楼层已入账。后端校验原文件摘要、图框唯一性、布局、楼层、范围及新 SVG。失败保留原成果。修复不写台账。逐层预览与提交按本层实际选用的底图检查，禁止使用空图或将未改名的疑似面积直接确认为新房间。

[CAD-16](changes/2026-12-27-cad16.md) 在任务详情 `sheets[].scale` 返回 `originalUnit, unit, method, canUseUnits, raster, calibration`。换算有效时附 `widthMeters, heightMeters, metersPerDrawingUnit`。模型空间支持 MILLIMETER、CENTIMETER、METER、INCH、FOOT 自动换算。旧校准保留原有换算系数。

- 草稿 PUT 继续传 `reviewVersion, sheetId`，成功返回新任务详情。正式底图 GET / PUT `/api/maps/{id}/calibration` 返回同结构并增加 `versionNo, revision, active`。PUT 需楼栋权限和 ADMIN 或 SUPER_ADMIN，回传两个版本字段。非活动底图或版本过期返回 409。
- 两处 PUT 共用 `method`。省略或 TWO_POINT 需 `x1,y1,x2,y2`（整图左上角为原点，0–100）及正数 `knownMeters`，图片另需原始像素 `imageWidth,imageHeight`。UNIT 指定 `unit`，限有效 CAD 范围。AUTO 清除人工设置。无效参数返回 400。人工记录含 `reviewedBy, reviewedAt`，两点模式另存端点、长度及换算因子。

[CAD-15](SPP-cad-review-design.md) 沿用 V37、原有路径和权限。以下差异优先于 CAD-13。

- `DELETE /api/cad/imports/{id}` 需 CAD 菜单及 ADMIN 或 SUPER_ADMIN。成功返回 200 空响应。V40 以 cad_import_jobs.deleted_at 标记删除并写 CAD_IMPORT_DELETE 审计，保留文件、发布资产及外键。处理中返回 409，不存在或已删除返回 404。
- `PUT /cad/imports/{id}/review` 的 confirmation 可附带 roomCandidateId 表示人工分配。rooms 传空数组，points 传本次所选 ID，草稿点位同时提交目标房间和 confirmed=true。事务检查目标楼层、房间、点位范围与实际保存结果。失败整次回滚。assistance 的 ASSIGN_ROOM 仍为只读核对。
- `GET /cad/imports/{id}/publish-preview` 与 `POST /cad/imports/{id}/publish` 增加可选 query 参数 floorCandidateId（候选 ID）。预览返回 floorCandidateIds，页面核对单一目标后提交同一范围及 reviewVersion。服务端锁任务、楼栋、目标层及底图，重验范围、容量、归属、编号和图纸。NEEDS_REVIEW 或 READY_TO_PUBLISH 均可提交合格单层。未传范围时保留原整批流程，已有单层发布后拒绝整批重发。
- 每次提交成功递增 reviewVersion。详情 floors[].publishedFloorId 为正式楼层 ID，后续草稿排除已发布楼层、图纸和候选。重复提交和旧版本返回 409。summary.publishResult 为最近批次，reviewIssues 反映剩余范围。所有纳入层完成后状态为 PUBLISHED，之前按剩余校验结果返回 NEEDS_REVIEW 或 READY_TO_PUBLISH。正式点位页面复用 GET /info-points 的 floorId 筛选。
- 规划和资产按显式 floorCandidateId 或唯一匹配的图纸楼层归属写入，最后一批仍未明确归属的已采用成果阻止提交。已更新楼层不可重写。已有发布记录时禁止重跑识别或采纳整图差异，需新建任务。

[CAD-13](changes/2026-12-26-cad13.md) 沿用现有路径和角色权限，V37 无新增迁移。以下规则优先于此前的全量暂存和分级建议说明。

- 进度的 `stage.readyFloors` 表示转换器完成楼层数，`storedFloors` 为工作区已存数量。首次多层处理在运行目录原子写入 `ready-NNN.json`，Backend 校验本轮身份和主图后逐层入库。详情 `earlyReview` 表示同一轮 PARSING、FAILED 或 CANCELLED 的完成层可提前保存。review 仍需 `reviewVersion`，提前保存另原样回传 `floors[].floorVersion`。过期返回 409。重试已有图纸先生成差异。
- 人工确认在 review 中提交候选的 `confirmed` 和可选范围 `confirmation={floorId,rooms:number[],points:number[]}`，后端校验范围、记录审计。低置信度、未分配和缺号可先人工确认，独立校验发布条件。删除使用 SKIP，房间退出时解除相关点归属。永久删除沿用下列 DELETE 和 batch-delete。房间分配复用 assistance 的 ASSIGN_ROOM，校验后直接用 review 保存。
- CAD-18 单层和整批均只写入已选中、未跳过且 confirmed 的房间和点位。预览 changes 中未确认项计 PENDING，主动排除项计 SKIP。批次结果保留 changes。已确认点必须引用本层已确认房间，编号唯一性按本批及正式表复查。预览 blockingPointIds 返回最多 20 个归属或编号冲突点位的候选 ID，供定位。无已确认房间的楼层不写入所属规划、不收集交换机参数。楼层冲突、容量、底图版本和坐标保护仍然生效。
- 复核保存按最终 proposedFloorNo 重算来源明确且完整匹配原自动格式的 ID，地上 F、地下 B。旧草稿可选字段 points[].floorAdjustedCode 提供校正建议，保存后生效。已发布楼层不参与，正式点位 ID 不变。手动新增信息点标记时，省略或留空 pointType 沿用数据库默认分类，编辑时保留原分类。
- 详情 `existingPointCodes` 仅返回任务候选编号与正式信息点编号的去重交集，已发布任务为空。按保存版本展示，提交时重新检查唯一性。publish-preview 的 changes 将未选中、已跳过及随楼层跳过的房间和点位计入 SKIP，图纸未选中的资产和规划候选也计为 SKIP。
- 同源更新后，引用该楼层原活动版本的点位随事务改指新版本，保留坐标、房间及点位身份。已有正式房间轮廓不重复写入。
- MATCH 楼层的 review 草稿传 `mapPolicy`（接口省略时为 KEEP，复核页新关联已有底图时预选 UPDATE，可切换并保留已保存策略）和 `expectedMapId`（既有活动图 ID）。方案存入任务 `summary_json.mapPlans`，详情提供 `existingFloors` 与楼层 `mapPlan`。publish-preview 的 `maps` 返回新旧图地址、策略、版本变化 stale、同源 aligned 和已有定位 positioned。发布事务重验。同源要求校验值、图框键、布局、完整边界一致。原图保留或已有定位时不能采用未经证实的坐标。成功后 `summary.publishResult.floorIds` 供楼栋工作台跳转。

[CAD-12](changes/2026-12-26-cad12.md) 沿用 V2 和 V36，以下均为候选 `evidence.evidence` 的可选证据。房间 `name=ROOM_ANCHOR` 配合 `boundary=LABEL_ONLY` 表示房名定位。点位 `room` 可为 `ROOM_ANCHOR`（强建议，复核通过才可批量确认）、`CHECK_ANCHOR`（预填待核）、`REVIEW_ANCHOR`（保留线索，不预填）。`anchorName`、`alternativeNames`、`anchorDistanceMm`、`wallCrossings`、`walkMm`、`facing` 分别为原房名、备选名称、图内直线距离、相交墙线数、网格路径长度及方向。距离单位毫米。已配准的 `pointPosition` 和 `anchorPosition` 使用主图百分比坐标对。符号证据增加 `BLOCK_MARK` 和 `LEGEND_ALIAS`。复核可返回 `ANCHOR_REVIEW`（待核）及 `ANCHOR_CHANGED`（原建议需复验）。原图证据与用户当前选择分开保留。

[CAD-11](changes/2026-12-26-cad11.md) 在 V2 上增加以下可选字段。需同步升级转换器、后端及前端。

- `POST /api/cad/imports` 可附 multipart `floorNumbers`，`POST /api/cad/imports/{id}/parse` 可附同名 query。使用逗号分隔的有序非零整数，最多 80 个，不可重复。上传省略时选全部，重试省略则沿用上次非局部范围，显式空值 `?floorNumbers=` 恢复整图。指定楼层无主图时明确失败。结果主图楼层集合与指定范围不一致则不入库，范围外图框不列为移除。局部 `recognize-region` 可传布尔 `pointsOnly`，不生成房间、设备和管线的新增或移除建议。
- `GET /api/cad/imports/{id}/progress` 的 `stage.completed[]` 包含 `index/title/floor/rooms/points/reused`，计数为配准与诊断前原始候选。`GET /api/cad/imports/{id}/progress/{index}?parseToken=...` 返回当前执行已完成图框的 SVG 字节，令牌失效或未完成返回 409。内部 `resumeToken` 由同任务上次非局部执行提供。报告 `performance` 增加 `indexReused/reusedSheets/sourceEntityCount`，`expandedEntityCount` 只统计本次展开。
- 楼层详情增加 `mappingConflict/mappingAcknowledged`。保存复核传 `floors[].mappingAcknowledged`。单层文件标准楼层名、识别层号、发布层号有冲突时按当前目标确认，修改主图或目标后须重新核对。单层文件判别支持 2F、F2、2层、B2 等纯层名。多层不按文件名判定。
- 管理员 `POST /api/cad/imports/{id}/assistance` 继续传 `reviewVersion/draft/floorCandidateId`。`CONFIRM_FLOOR` 模拟整层同号楼层和同名同类型房间匹配、生成编号随楼层的调整、严格空间归属及分级确认。`CONFIRM_SPACE` 另传 `roomCandidateId`，范围限定在选中房间。草稿变更顺序应用，确认前复核所有变动。同一候选可有多项变动。没有独立提交接口，仍由 review 的版本校验、权限及事务保护。
- `NUMBER_POINTS` 传 `pointIds`（1–500 项）、`prefix`（1–54 位英文字母、数字或连字符）、`start`（0–999999999）、`direction`（X 或 Y 优先升序）。仅给选中且未确认、无原编号及系统 ID 的主图新点生成系统 ID 草稿，重号跳过。保留原始编号，确认值仍为 false。无编号证据不批量确认。

CAD 任务上传使用 `POST /api/cad/imports`，multipart 参数为已有 `buildingId` 和 `file`。按文件头与扩展名验证 DWG、ASCII/Binary DXF。列表和详情保持原路径，上传与全量 `parse` 将任务持久化为 `QUEUED`。新上传在同一事务预留队列容量、创建任务和入队，容量耗尽返回 503 且不创建任务或持久化原图。确认回滚时删除此次上传专用目录，存量任务仍可使用重试接口。取消排队项后立即结束，运行项收到取消请求后待解析进程组退出。失败重试生成独立 `parseToken`。`PUBLISHED` 不可重新识别。

| 路径 | 方法和参数 |
|---|---|
| `/api/cad/imports/{id}/candidates/{kind}/{candidateId}` | DELETE。kind 为 ROOM 或 POINT，必填 query `reviewVersion`。仅 ADMIN、SUPER_ADMIN 在 NEEDS_REVIEW、READY_TO_PUBLISH 可操作。返回更新后的完整详情。无效种类或缺版本 400，权限不足 403，任务不存在 404，状态、版本、候选归属或依赖冲突 409 |
| `/api/cad/imports/{id}/candidates/batch-delete/preview` | POST。实体 `{reviewVersion, items:[{kind,id}]}`，`items` 为 1～500 项且不得重复，`kind` 为 ROOM 或 POINT。只读预览，返回 `reviewVersion`、`deletable[{kind,id,code,label,dependents}]`、`blocked[{kind,id,label,reason}]`、`affectedPoints`、`unmergedSources`，房间排在信息点之前 |
| `/api/cad/imports/{id}/candidates/batch-delete` | POST。同一实体、权限和状态。空列表、超过 500 项或重复 400，版本不一致 409。一个事务删除全部 `deletable`，`blocked` 中的候选保留。响应为预览结构，加删除后的 `reviewVersion`、完整任务详情 `job` 和 `deleted` 数量 |
| `/api/cad/imports/{id}/progress` | GET。队列位置、阶段、心跳、取消状态、业务错误 |
| `/api/cad/imports/{id}/cancel` | POST。取消排队或执行 |
| `/api/cad/imports/{id}/report`、`/issues`、`/unknown-symbols` | GET。批次质量报告、当前成果异常和未知符号组 |
| `/api/cad/imports/{id}/layers` | GET、PUT。PUT 提供 `reviewVersion` 和 `layers[{layerName,category,visible,selected}]` |
| `/api/cad/imports/{id}/geometry?sheetId=` | GET。按图提供房间边界、符号实例、资产、管线及拓扑候选 |
| `/api/cad/imports/{id}/recognize-region` | POST。提供 `reviewVersion`、`sheetKey` 和可选 `layers`、`bounds=[左,上,右,下]` 百分比范围 |
| `/api/cad/imports/{id}/recognize-region/apply` | POST。提供 `reviewVersion`、`parseToken`、已选择的 `roomKeys`、`pointKeys` 和 `applyOther`，只纳入新增项 |
| `/api/cad/imports/{id}/recognition-diff/apply` | POST。实体 `{reviewVersion, parseToken, choices:[{sheetKey,kind,key,decision}]}`。最多 500 项，`kind` 为 `SHEET/ROOM/POINT`，`decision` 为 `ADD/UPDATE/REMOVE/KEEP`。只处理最新成功批次，事务中重核差异与人工保护。移除标记跳过并保留来源，冲突可记为保留人工结果 |
| `/api/cad/imports/{id}/calibration` | PUT。提供 `reviewVersion`、`sheetId` 与 CAD-16 校准参数 |
| `/api/cad/imports/{id}/publish-preview` | GET。返回当前版本、变更统计、阻断项与待创建交换机身份 |
| `/api/cad/symbol-templates`、`/symbol-templates/{id}` | GET、POST、PUT、DELETE。按 `buildingId` 查询适用模板。写入已有模板需要 `version`，DELETE 以 query 传版本 |
| `/api/cad/layer-profiles` | GET、POST。保存 `buildingId`、`name`、`layers`。更新时提供 `id` 和 `version` |
| `/api/cad/queue`、`/api/cad/engine/capabilities` | GET。队列与在线转换器已启用的格式能力 |
| `/api/cad/floors/{id}/geometry` | GET。已发布空间及规划图层，按原图版本提供 |

删除单项立即生效，递增复核版本并重算候选数量、发布阻断项和状态。删房间保留信息点并清空其归属、撤销确认。新建机柜仍引用时拒绝删除。删合并目标后，来源点解除合并并恢复 CREATE，保留原纳入选择，须重新确认。删除不修改原始报告或正式资源。与差异采纳 REMOVE 的保留并跳过行为分开。

批量删除与单项删除共用同一套依赖规则。候选已不存在、存在跨任务引用、房间已用于新建机柜时列为阻断项，不尝试删除。执行时没有可删项则不改动数据、不递增版本；有可删项时只递增一次复核版本并写一条 `CAD_CANDIDATE_DELETE` 审计，记录删除清单和阻断项。阻断原因处理并保存后可再次选择。

`/assistance` 预览的 `changes` 每项带 `tier`：`HIGH` 为识别置信度最高档且证据完整；`SUGGESTED` 为置信度低于最高档，但符号与编号证据齐全。响应的 `suggested` 是建议确认的数量。`skipped` 每项带稳定原因码 `code`，以 [CadReviewAssistance.java](../backend/src/main/java/com/smartpatch/panel/service/CadReviewAssistance.java) 为准，前端据此按原因成组选中。文字类疑点、编号冲突、缺编号证据和缺可靠归属依据继续留在人工处理。建议确认与原有一键确认走同一个 `review` 保存，发布校验不变。

既有 `review`、`candidates`、`registration`、`regions`、`assistance`、`floor-capacity`、`publish` 保留。已保存的 `reviewVersion` 控制写入，`publish` 使用 query 传版本。复核可以附带 `roomGeometries` 和 `decisions`，分别保存房间边界和资产/规划对象的动作。新建交换机时，发布请求可在 JSON 中按设备候选 ID 提供 `version/community/ipAddress`，这些值随现有设备管理流程使用。DTU 和电子配线架继续按已登记资产关联。显式两端端口证据可经现有规划校验建立规划连接。发布和业务绑定在同一个数据库事务。失败由该事务回滚。已发布数据的版本回退按 [部署恢复](DEPLOYMENT.md#cad-v2-升级) 核验。所有读操作需登录，写操作限 ADMIN 或 SUPER_ADMIN。 [Controller 和权限](../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java)

详情继续提供 `existingFloors`、`existingRooms`、`floorCapacity`、候选及坐标。V2 增加 `sourceFormat`、`confidenceLevel`、`evidence`、`sourceX/sourceY`、`floorX/floorY`、`transformVersion`。原有候选数据和 SVG 可继续查看。编号规则入口 `/api/cad/recognition-rules` 保留楼栋作用域，`sourcePattern` 含唯一 `#` 数字占位符。

后端到转换器保留 `POST /convert/building-dxf` 和 `GET /health`。请求带 `schemaVersion=2.0`、任务 ID、`parseToken`、共享路径、区域、编号规则、图层配置、符号模板、识别选项及可选局部范围。JSON 结果含引擎版本、原图校验值、图层和图纸元数据、质量、阶段耗时及报告。大型候选证据和几何保存在执行专用目录。Backend 验证身份、校验值和文件引用后读取 JSON，发布 SVG 使用既有底图链接。进度、心跳和取消指令通过原子文件交接。 [转换服务](../cad-converter/app.py)

I29 内部契约已由用户批准。`jobId` 按正十进制 ASCII 字符串传输，长度 1 至 19。`parseToken` 由 Backend 生成 UUID，HTTP 契约要求小写 ASCII 十六进制及标准连字符位置。源文件须为共享根内且不在运行目录中的真实文件，输出目录须为同一根下 `.cad-runs/<jobId>/<parseToken>` 的规范路径，路径或身份不匹配返回 400。后端 REST 任务 ID 接口保持原样。 [请求定义](../cad-converter/cad_engine/contracts.py) · [路径校验](../cad-converter/app.py)

整图重复识别的每次执行保留自己的报告与解析产物。有存量图纸时，`report.runs[].report.reparseDiff.sheets` 按图列出房间和点位差异，现有候选继续作为复核工作区。局部申请纳入前再核对候选身份与冲突。房间边界的复核保存和事务发布均校验外环、自相交及孔洞拓扑。

局部执行的快照包含已保存的图框、图层及范围。图框内原始几何可由 `selectionGeometry` 用于创建模板，尺寸为 CAD 绘图单位。F113 识别冲突为 `IDENTIFIER_CONFLICT`，候选 `evidence.evidence.identifierEvidence` 保留编号、属性标签、实体和引线句柄。存在冲突时须逐项人工确认。候选几何保存编辑图的锚点及主图投影，原始 CAD 证据保留。图元或几何未能映射时保持来源图语义。

<a id="dtu-config-tasks"></a>
## 基础资料、环境配置与 DTU 任务

- `/api/system/{device-types,port-types,info-point-types,room-types}` 提供分页查询与 `options`，后者同时返回启用及停用分类供业务显示。创建、编辑和删除限管理员。品牌继续使用 `/api/system/device-brands`。
- `GET /api/system/device-types` 分页记录额外返回只读布尔值 `assetCapabilitiesLocked`。内置或已有设备、型号引用时为真。前端不回传该值，锁定时省略 `supports_rack`、`supports_ports`、`supports_ip`，保存时后端仍校验实际变更及当前引用。接入关系开关独立，`options` 不变。
- 房间写入可提供 `classificationCode`；后端派生原有 `roomType`、`normalRoom`、`wiringRoom`。楼栋工作台 `roomType` 接受基础类别及细分编码。信息点接口的 `serviceType` 支持启用的自定义码；端口型号及实例增加 `port_purpose`。
- 邮件配置保留 `/api/phase2/notification-configs`。新增 `smtp_security` 取值 NONE、STARTTLS_OPTIONAL、STARTTLS、TLS。管理员使用 `POST /api/system/mail/{id}/test` 提交 `email`。SMTP 接受后记录时间；通知记录使用 `GET /api/system/notifications`，支持关键词、状态和日期。
- 测试指令使用 `/api/system/test-commands` 和 `/api/system/test-command-logs`，原控制测试接口及角色保留。生产指令查询排除有控制测试来源标记的指令。
- `POST /api/dtu-config/tasks` 接受 `customer_id`、`scope`（省略为ALL）、`dtu_ids`、`config_version`、`items`、`force_apply`，以 UUID `Idempotency-Key` 去重，返回 202 和任务。`scope=SELECTED` 返回 400：v3 没有对单台 DTU 下发配置的指令，当前固件不支持指定设备下发。管理员查询同一路径的历史以及 `/{id}`、`/{id}/targets`、`/{id}/attempts`。列表支持版本、租户、范围、状态、DTU 编号及日期过滤。
- `POST /api/dtu-config/tasks/{id}/retry-preview` 和 `POST /{id}/retry` 当前返回 409，提示当前 DTU 固件不支持定向重试，请按租户重新下发配置。定向重试的实现、历史 SELECTED 任务和尝试记录均保留，未改表结构。旧 `/api/mqtt/broadcast/config` 经同一任务执行，`scope=SELECTED` 同样返回 400，其余保留 msgId 或 commands 等旧结果。
- 下发只按租户广播。该租户满足有效条件的设备组成统计快照。快照外回包可查原报文。后台广播等待 30 秒。未发送的过期任务记明确发布失败，已尝试且没有确定结果的记未知。同版本已绑定其他参数或同租户有进行中的任务时返回 409。
- 回包通过现有协议校验并匹配原始消息、设备、租户、命令类型后，才进入任务执行证据。矛盾的成功回包不确认配置。success=true且error_code=1011表示设备已有同版本配置、本次未应用，记未知并保留1011，须人工核查。
- v3固件对`mqtt_keepalive`、`modbus_timeout_ms`、`event_debounce_ms`仅保存不生效，页面在下发前说明；协议取值范围照常校验。
- `GET /api/dtu-config/tasks/legacy` 显示无法恢复目标快照的旧操作。旧任务保留实际已知状态，历史目标不从当前设备补猜。

<a id="config"></a>
## 运行配置契约

以下为仓库默认值。实际部署用独立环境文件，Compose 解析文件并以同名 shell 变量优先。[application.yml](../backend/src/main/resources/application.yml) · [docker-compose.yml](../docker-compose.yml) · [.env.example](../.env.example) · [云端容器部署](DEPLOYMENT.md) · [环境变量逐项说明](CONFIGURATION.md)

| 边界 | 当前默认/行为 |
|---|---|
| HTTP入口 | Vite 开发服务默认 5173。Compose 宿主 8088 → Nginx 80，Backend 8080 默认映射到 `127.0.0.1`，converter 8090 仅在容器网络可用 |
| 数据与缓存 | PostgreSQL 16、Redis 7 的宿主端口默认映射到 `127.0.0.1`。Compose 要求 `POSTGRES_PASSWORD`。Flyway 位置及当前迁移链见 [运行 Schema](DOMAIN_MODEL.md#schema) |
| MQTT | `APP_MQTT_*` 同步默认配置，Gateway 管理单一活动连接、重试和重载。[独立 Broker](DEPLOYMENT.md#broker) 或外部服务。首次失败或断线后每 30 秒重试，最多 10 次 |
| 身份与时效 | `JWT_SECRET` 至少 32 字节。新库默认用 `APP_BOOTSTRAP_ADMIN_PASSWORD` 创建 `admin` 并要求首次改密。用户缓存默认 15s，WebSocket 一次性票据默认 30s，均在当前进程。按实际来源设置 `APP_CORS_ALLOWED_ORIGINS` |
| 观测 | SNMP周期默认关闭、300s间隔；RFID 核验与独立 SNMP 诊断新鲜度分别默认 5m，后台每 10 秒检查失效或待重算的台账；DTU心跳超时180s、指标历史7天 |
| VCT | APP_NMS_VCT_CREDENTIAL_KEY默认空，max-output-chars默认50000；存在代码不等于凭据已配置 |
| 文件/CAD | 普通上传 20 MiB、DTU 固件包 64 MiB（`APP_FIRMWARE_MAX_FILE_SIZE_BYTES`，仅 `.tar.gz`）、CAD 256 MiB。Spring 文件 256 MB、请求 260 MB，Nginx 260m。转换参数 4 MiB、单文件结果 32 MiB、执行默认 600 秒。等待容量默认 20，计算并发为 1。Backend 连接 10 秒、响应读取 660 秒 |
| Excel预览 | Compose 将 `APP_IMPORT_PREVIEW_*` 传给 Backend，默认 TTL 30m、MAX_ENTRIES 100、MAX_ROWS 50000、CLEANUP_DELAY_MS 60000，作用域为当前进程 |
| CAD运行 | 本地及 Compose 都使用同一 CAD V2 HTTP 入口。Compose 默认运行上限 4 CPU / 8 GiB，无启动资源预留。内存加交换空间总上限等于内存上限，CPU 竞争时采用较低权重。进程组默认内存保护值 3,584 MiB，较低的 cgroup 上限会下调该值。单任务工作目录上限 2 GiB，同一执行令牌最多启动三次 |
| 日志与时间 | Compose 业务包默认 INFO，可用 `BACKEND_LOG_LEVEL` 调整。非 Compose 默认 DEBUG，可能记录完整 MQTT Payload。业务动作审计取认证 Principal，协议原文与应用日志分别留存。Compose 时区默认 Asia/Shanghai，协议时间戳为 Unix 毫秒 |
| 镜像版本 | `CAD_PIP_INDEX_URL` 仅用于 CAD 镜像构建，默认 https://pypi.org/simple 。`APP_BUILD_VERSION` 在构建时写进 Backend 和 Frontend 镜像。部署脚本经 Nginx 核对 `/api/health` 和 `/build-info.json` |

目标环境验收状态见 [TASK_BOARD](TASK_BOARD.md)。

<a id="spp-operations"></a>
## SPP 运维工作台

分页字段为 `records, total, current, size`。可选 `from/to` 使用 `YYYY-MM-DD`，截止日包含全天，按数据库业务时间。登录账号可查询；O 可执行采集、扫描、分析、关闭事件、调整 MAC 策略与 VCT。A 可读取和管理 CLI 配置及探测指纹和测试 CLI。VIEWER 可查询，与身份相关的改密及实时票据仍可使用。现有账号和权限由 V10 保留。

交换机运维业务拒绝沿用 HTTP 状态，JSON `message` 指明实际操作条件或失败阶段。数据库访问失败使用安全说明，浏览器遇到无响应正文的网关错误或自身请求超时时会提示先核对操作状态。异步扫描与 VCT 以任务或目标的已保存原因作为现场证据。

| 路径 | 约定 |
|---|---|
| `GET /api/switches`、`GET /api/switches/{id}` | 采集投影含最近尝试、最近成功时间、`collection_status` 与 `last_poll_diagnostic`。已完整采集或尚未记录原因时，诊断为空。字段白名单省略团体字。 |
| `POST /api/switches/{id}/poll`、`/{id}/discover` | 立即采集。SNMP 采集异常返回 HTTP 502，`message` 说明未回应、标量不可读或表读取失败。表读取失败提供表 OID 和行数。接口和 MAC 成功而附加指标不完整时返回 `collectionStatus=PARTIAL` 和 `diagnostic`。 |
| `GET /api/switches/assets[/{deviceId}]`、`GET /api/switches/assets/{deviceId}/ports` | 活动交换机分页及资产详情；资产有 `device_id`，未创建网络投影时 `id` 为空。配置端口基于 `ports`，可脱离采集查看。列表支持 `keyword/snmpOnly`。 |
| `GET /api/switches/{id}/observed-ports?unmatchedOnly=true` | 未建立绑定的有效观测接口。原因 `NON_PHYSICAL` 表示采集明确判定为非物理，`UNBOUND` 表示没有稳定绑定。 |
| `GET /api/switches/{id}/mac-snapshot` | 最近成功快照，支持 `mac/vlan/devicePortId/switchPortId/current/size`。返回 `collected/snapshotAt` 与全快照去重 MAC、学习接口统计。旧 `mac-table?limit=` 仍提供原历史查询。 |
| `GET /api/switches/device-ports/{id}/context` | 使用 `ports.id` 查询交换机配置端口、所在机柜和已有规划信息点。传 `switchId` 时校验归属。 |
| `GET /api/nms/observations/traps`、`/api/link-health` | Trap 定向复查保留 `port_check`，同时返回 `port_check_diagnostic` 说明无响应、接口状态不可读或 UDP 通信失败。链路诊断可读取当前仍保留的源 Trap 原因。 |
| `POST /api/scan-jobs[/preview]` | 请求体使用 `startIp/endIp` 或 `deviceIds`（资产主键），上限 1024 台。仅活动且 SNMP v1/v2c 配置完整的已登记 IPv4 交换机。预览不发送报文；创建时重新校验并保留目标快照。 |
| `GET /api/scan-jobs[/{id}]` | 列表支持 `jobId/ip/status/from/to` 并统计筛选范围。进度根据成功、失败和未知目标计算，`has_target_details=false` 代表旧任务缺少逐台事实。 |
| `GET /api/scan-jobs/{id}/targets`、`/{id}/results` | 目标按状态及设备编码/IP 筛选。采集失败保留 `error_code=COLLECTION_FAILED`，`error_message` 使用与立即采集相同的诊断。结果按 `switchId/mac/port/vlan/endpointIp` 分页。可选 endpointIp 为完整 IPv4 或 IPv6，仅精确匹配已关联的终端 IP，格式错误返回 400。部分采集可保留已读记录，须同时查看目标状态。 |
| `POST /api/scan-jobs/{id}/retry` | 可传 `targetIds`（原任务目标主键），为空对象时重试全部失败及未知目标。目标重试再校验当前配置、归属与活动扫描，创建新任务并保留 `parent_job_id`。无逐台记录的旧任务不能重试。 |
| `GET /api/nms-mac/timeline`、`/events/{id}` | 事件可按 `mac/eventType/status/switchId/devicePortId/from/to` 分页，旧 `limit` 继续可用。 |
| `GET /api/nms-mac/terminal?mac=` | 接收标准化完整 MAC；按观测交换机、接口、稳定配置端口和 VLAN 分组，保留每组最近观测及历史标记。 |
| `GET/POST /api/nms-mac/policies`、`POST /policies/{id}/status` | 关联配置端口 `devicePortId`。查询支持角色、设备与策略状态；启停状态为 `ACTIVE/INACTIVE`，关闭保留历史。 |
| `GET /api/nms-vct/history` | 默认全网，按 `switchId/switchPortId/devicePortId/jobStatus/resultStatus/triggerType/from/to` 搜索，返回同范围服务端汇总。 |
| `GET /api/nms-vct/switches/{id}/readiness`、`/capabilities` | 读取连接准备状态和厂商适配能力。`readiness` 返回已保存的 `last_poll_diagnostic`、`last_test_status`、`last_test_message`、`last_tested_at`，读取时不发起 CLI 连接。 |
| `POST /api/nms-vct/switches/{id}/probe-host-key` | A 使用交换机管理地址及当前表单的 `sshPort`、`connectTimeoutSeconds` 探测候选主机指纹。探测失败时返回 HTTP 502 和安全 `message`。探测阶段不登录，不写入指纹或最近连接测试状态。 |
| `POST /api/nms-vct/switches/{id}/test-connection` | A 发起已保存 CLI 配置的只读连接测试。测试失败仍返回 HTTP 502，JSON `message` 提供失败阶段和排查方向，并写入最近测试状态及审计。响应不包含底层异常原文、密码、密文或 CLI 回显。 |
| `POST /api/nms-vct/manual`、`/from-alert/{id}` | 显式风险确认后创建任务。告警入口必须证明与所选交换机/端口的关系。执行时验证活动目标、近 30 分钟有效 SNMP、电口、稳定绑定、CLI 接口与核对的主机指纹。 |
| `GET /api/nms-vct/jobs/{id}`、`/{id}/output` | 独立返回实际任务状态与诊断结果。需要 O 权限才能读取新版任务的脱敏原始输出。没有确定终态的中断任务保留为 `UNKNOWN`，由操作者发起新检测。 |

跨页参数 `switchId` 为 `nms_switches.id`，`deviceId` 为资产主键，`devicePortId` 为 `ports.id`，`switchPortId` 为观测接口主键。另支持 `mac/scanJobId/vctJobId/eventId/alertId`。机柜、信息点、告警和工单通过真实关联主键定位，删除对象及不匹配端口返回明确反馈。

## 设备监控接口

`GET /api/alerts/{id}/detail` 的 last_payload 保留 ports 明细。CASCADE_INTERRUPTED 新增可选 cascadeBoundary，lastOnline、firstAffected、end 依次为最后正常、首个异常、受影响末端的物理位置。registrationGaps 和 runtimeGaps 是注册缺报和运行缺报的位置数组。位置从 1 开始。旧告警及普通单台离线不要求提供该对象。

DTU_PORT_OFFLINE 在 last_payload 中提供 firstHop，含 status（normal、error、busy 或 unknown）、summary、scope 和 steps。物理位置完整时附带 cascadeBoundary，lastOnline 为空，firstAffected 为 1。未知或重复位置不生成边界。RS485_STATUS_ERROR 表示配线架在线但 DTU 报告总线异常。

新增查询均需认证。原有接口、MQTT 主题和报文格式保持兼容。DTU 快照中的 panelCount、panelOnline、panelOffline 改用持久化关联和有效观测，并新增 panelUnknown。不可达计入未知，明细标明原因。

| 方法与路径 | 契约 |
|---|---|
| GET /api/dtu-ports?dtuId= | 可省略 ID。同一控制器一组，管理口固定为 1。返回 state、online、offline、unknown 和 panels。监控查询及 snapshot 按 V31 统计。address_registered 表示当前有效注册快照包含该地址，不代表当前在线。warning 提示数量、物理位置缺失、重复、越界或上游离线而下游在线。合法通信地址无需连续。removed_positions 为本轮已删除的已知位置，逗号分隔。runtime_missing 表示汇总及逐台观测确认的运行缺报，awaiting_status 表示等待新样本。last_online_at 取有效成功轮询和最近一次包含该地址的注册时间中较新者，无证据为空。can_delete 表示可显示资产删除入口，仍需运维权限及服务端复核。removedAddresses 为本次注册周期内已删除地址。register_missing 标识注册缺报离线，register_online 标识注册上报在线。缺报且无法唯一定位资产的行仅有位置和监控信息，address、id、device_id、panel_id 为空，禁止编辑或跳转资产。通信为 ONLINE、OFFLINE、UNKNOWN、UNREACHABLE，口另有 EMPTY、PARTIAL。 |
| GET /api/dtu-ports/cascades | 登录后返回所有可见控制器的 {summary, warning} 数组，按控制器主键升序。summary.code 为 dtu_id，dtuStatus 为控制器通信状态。controller 包含 customerId、deviceId（资产主键）、rack、startU、lastOnlineAt、canDelete、rs485Status。rs485Status 为有效在线汇总对应的 RS-485 状态，证据失效时为空。大屏以资产主键调用离线资产删除。 |
| GET /api/dtu-ports/{id}/cascade | 登录后读取单台 DTU 的 summary 和 warning。summary.expected 为配置数，panels 按 position 升序排列，空值排最后，management_port 为 1，position 为只读物理顺序。单台及批量级联均不再返回历史人工字段 confirmed_position。已移除返回 404。 |
| PUT /api/dtu-ports/{id}/panels/{rowId} | ADMIN、SUPER_ADMIN 仅维护管理口 port，接受 1 或空，逻辑管理口始终为 1。rowId 为 dtu_panels.id。提交非空 position 或归属变化返回 409，省略或 null 不改变位置。 |
| GET /api/ops-monitor/dtus?view=monitor | 权限沿用原列表，仅返回未归档且未隐藏的控制器，records 含 id、code、customer_id、online_status、monitor_hidden，顺序沿用原列表。省略 view 保留原完整列表及 OTA 字段。 |
| DELETE /api/ops-monitor/dtus/{id} | ADMIN、SUPER_ADMIN 从监控列表移除 OFFLINE 控制器，在线或重复移除返回 409。GET /api/ops-monitor/dtus 通过 monitor_hidden 标记，固件页仍可查。成功无响应体。 |
| PUT /api/dtu-ports/{id}/{port} | ADMIN 或 SUPER_ADMIN。空对象登记实际管理口。管理口仅接受 1。可提交 panelRowId（dtu_panels.id）。提交非空 position 返回 409，省略或 null 不改变位置。 |
| GET /api/nms/observations | 全局数量与接收状态。可选 switchId 限定健康明细。COMPLETE、PARTIAL、FAILED、UNKNOWN 与查询时计算的 STALE 区分。未支持或无效指标不补零。 |
| PUT /api/nms/observations/{id}/interval?seconds= | ADMIN 或 SUPER_ADMIN。交换机采集投影 ID，30 到 86400 秒，0 恢复全局。 |
| GET /api/nms/observations/traps | 最近 2000 条中按时间桶和来源、事件、端口、处理状态汇总最近 100 组。bindings 为最近脱敏摘要，packet_groups 为有明细的去重事件 ID，逗号分隔、最新在前。UNVERIFIED 只用于历史记录，UNKNOWN 未映射（企业树 event_type 为 PRIVATE），PENDING 待查，REVIEWED 已有后续完整查询。receiver.rejected 为本进程身份拒收数。 |
| GET /api/nms/observations/traps/{id}/packets | ADMIN、SUPER_ADMIN。按去重事件 ID 倒序取最多 5 包，响应 rows 与 nextBefore（无后续时为空），下一次用 before 传游标。每项 packet_id 为十进制字符串，received_at 为接收时间，detail 为 JSON 字符串。无记录返回空页。 |
| GET /api/nms/observations/trend?devicePortId= | 资产端口 ID，最近 24 条，速率 Mbps，利用率百分比，CRC 与收发错误增速取最大值，单位次每秒。 |
| MAC 策略原保存接口 | 可增加 important、baselineMbps，0 表示关闭降速判断。新增端口用途 PRINTER、CAMERA、ACCESS_CONTROL、IP_PHONE、AP_TUNNEL、DOWNSTREAM、VIRTUAL、RESERVED、UNKNOWN。 |

支持标准 BRIDGE-MIB 与 Q-BRIDGE-MIB，按桥端口映射接口。仅唯一映射的转发域填写 VLAN。共享或未知域不猜 VLAN。扩展指标配置、周期、保留和受信监听见[部署说明](DEPLOYMENT.md#monitoring)。

## 链路诊断

`GET /api/link-health` 支持可选查询 `linkId`、`devicePortId`（交换机设备端口）、`pointId`、`dtuId`、`trapId`、`macEventId`、`alertId`、`q`（位置子串，最多 160 字符）、`status`（NORMAL、WARNING、FAULT、UNKNOWN）。分页 `current` 从 1 开始，`size` 默认 20，范围 1–100。无效分页、状态或过长关键字返回 400。响应含 total、rows、alerts、history。rows 中 evidence 为当前六维诊断证据，timeline 为当前版本最近 10 条记录。超过一分钟未计算或缺少当前版本快照时返回 UNKNOWN。alerts 提供所选告警的主子关系。history 可按 Trap 或 MAC 事件查原版本位置，不替代当前规划。

Trap 汇总行增加最近一条 trap_id 和 port_check（UP、DOWN、UNKNOWN、FAILED 或空）。逐包权限不变。新 PLANNED_LINK 主告警的手动 recover 和 resolve 返回 409，恢复由后续有效观测确认。已有关闭和忽略操作保留。

## 网络拓扑

`GET /api/nms/topology/graph` 要求登录，读取全局只读快照，无请求参数。客户端按位置筛选整条路径，搜索、展开、统计和详情共用该快照。未登录返回 401。此接口不触发设备采集或写入资产。

- `nodes[]` 以 `id` 唯一标识，含 `name`、`kind` 和可用的位置、登记 IP、设备状态、采样时间。资产使用 device、point、dtu 命名空间，动态观测节点不具有正式资产身份。
- `paths[]` 含 `id`、有序的 `nodes` ID 数组、`evidence` 和 `detail`。相邻节点组成边，合并显示保留原始路径。PLANNED_LINK 使用现行规划，FDB 使用当前端口学习记录，LLDP 使用邻居观测，WIRELESS 使用 AC 关联，RS485 只在管理视图展示。
- `detail` 按证据提供 `planned_link_id`、`device_port_id`、`source_port`、`panel_port`、`status`、`rfid`、`diagnosis`、`alert_id`、`observed_at`、`in_mbps`、`out_mbps` 等。状态引用同版本一分钟内的链路诊断，管理关系则显示通信状态。带宽均指交换机口。AC 的 `association_time`、`ap_identity` 独立于有线采样时间。有线上联未确认时仅返回 AP 到终端。RS485 的 bus 为 1，address 为总线地址，detail.position 替代 confirmed_position，取 REGISTER 物理顺序。
- `wirelessStatus` 为 DISABLED、INCOMPLETE、PENDING、READY、NO_EVIDENCE、STALE 或 FAILED。空表与未实现标准表可能无法区分。见[配置](CONFIGURATION.md#snmp-主动采集)。

## V23 信息点接入

- 登录可读 `GET /api/nms/access`，可按 pointId 过滤。返回活动登记路径、来源状态、最新任务及有效 samples（JSON 字符串）。`GET /api/nms/access/points?ids=1,2` 一次 1 至 500 项，返回直挂名称、登记下挂终端数和新鲜的端口 MAC 观测。无有效观测时数量为空。事件使用 `GET /api/nms/access/events?keyword=&before=0`，按 ID 倒序每批 100 条，下页传末条 ID。
- 管理员 `POST /api/nms/access` 全量保存。code、name、mode、reason 必填，编辑需 id、version。可选 typeCode、brand、model、ip、macs（逗号分隔）、assetId、pointId、parentId、managerId、interfaceName、archived。pointId 与 parentId 互斥。返回 id，关系冲突或版本过期返回 409。mode 支持 UNKNOWN、TERMINAL、PHONE、BRIDGE、TUNNEL、NAT、SWITCH、AC、AP。
- 管理员 `POST /api/nms/access/{id}/source` 配置 host（IPv4）、protocol（CAPWAP 或 FDB）、seconds（30～86400）、enabled、community（同址留空保留）、可选 watchMac。凭据不回显。运维及管理员 `POST /api/nms/access/{id}/poll` 返回 id 与 PENDING，重复或未启用返回 409。登录查询 `GET /api/nms/access/jobs/{id}`。RUNNING 表示执行中，目标版本变化返回 CANCELLED，超时未确认返回 UNKNOWN。结果 READY、NO_EVIDENCE、CREDENTIAL_ERROR、DUPLICATE_SOURCE、TRANSPORT_ERROR、SNMP_ERROR、FAILED 分别表示取得记录、无证据、凭据错误、全局 AC 重复、通信异常、SNMP 读取异常和其他失败。
- 拓扑接口增加可选 expanded=true，启用 ACCESS 节点与 MANUAL、AC、CONFLICT 路径。默认保持原路径类型。链路诊断行追加 info_point_id 和 registered_count。MAC 策略 MULTI_LIMIT 限 IP_PHONE、AP_BRIDGE、DOWNSTREAM、VIRTUAL，按显式 macLimit 检查连续超限。

## V24 字典与接入扩展

- 两类字典原分页记录、options、POST、PUT 均使用 iconKey。省略保持原值，新建默认空，显式 null 恢复默认。仅允许 [内置资源键](../backend/src/main/resources/mdi-keys.txt)，非法输入返回 400。设备类型另支持 category_name（最多 64 字符）、supports_access、supports_downstream、supports_management。沿用 ADMIN / SUPER_ADMIN 写权限和登录读取权限。
- 管理员 GET /api/nms/access/assets?keyword= 可按编码搜索活动、未关联资产，最多 100 条，current 可包含正在编辑的资产 ID。POST /api/nms/access 可另传 forwardingMode（UNKNOWN、BRIDGE、TUNNEL、NAT），省略保留；mode 继续兼容旧值。绑定资产时服务端读取类型、品牌、型号和 IP。GET 对应列表新增 asset_code、forwarding_mode；points 摘要新增 direct_ip、direct_macs。events 可按 pointId 查询当时有证据的接入变化。
- 拓扑资产、登记设备和信息点节点新增 type_code，分别取资产类型、接入类型和 service_type。保留 point_type 原返回语义。移动端点位详情直接返回 iconKey、color，无需授权访问字典。

## 多机柜 REST

以下路径含 /api 前缀。登录角色可读，配置、导入、规划和设备位置写入限 ADMIN、SUPER_ADMIN。沿用现有全局角色。无单柜授权表。MQTT 主题、身份、REGISTER、STATUS、RS-485 和映射完成协议保持不变。

| 接口 | 契约 |
|---|---|
| GET /api/dtu-management-domains | controllers 为 DTU 目录，controlled 含未上架实控面板。racks 给出 path、domain_label、default_dtu_id、explicit_default、switch_count、direct_count。members 按所选柜返回全部来源和 panel_count。可传 buildingId、dtuId 筛柜，page 从 1 开始，size 1–500，省略 size 返回全部。每个机柜行含 total_count。 |
| PUT /api/dtu-management-domains/{dtuId}/racks | JSON 示例 `{"action":"ADD","rackIds":[2,3]}`。ADD、REMOVE 仅操作人工来源。DEFAULT 设为指定域，CLEAR 清除指定显式默认。1–100 个 ID，原子提交，成功 200 空响应。 |
| GET /api/racks/snapshots?rackIds=2,1,3 | 1–8 个同楼栋启用柜，按请求顺序去重，返回单柜快照数组。重复规划仅在首个关联柜的 plannedLinks 返回，双方仍有本柜端口状态。协同快照移除 snmpCommunity。 |
| GET /api/racks/{rackId}/visualization | rack 增加 managementDomainIds、managementRelationSources、defaultManagementDomainId、domainLabel。设备 controllingDtuId 表示实控。 |
| /api/racks/{rackId}/planned-links | 任一端柜可读写。返回 switchRackId、panelRackId、crossRack、controllingDtuId、switchDomain、version，保留 id 和 rack_id。POST 及 /precheck 沿用 portAId、portBId。PATCH /{linkId}/endpoint 传 movingEnd、targetPortId、expectedVersion。PUT /{linkId}/info-point 可携带 expectedVersion，DELETE /{linkId} 可用同名查询参数。旧调用省略版本仍可用。 |
| GET /api/racks/{rackId}/mapping-sync/dtus/{dtuId}/all/preview | 沿用管理员授权及活动规划校验。rackPortCounts 按物理柜 ID 或“未上架”汇总。确认清除数量、外柜影响及设备 3.8 回包。 |
| GET /api/rack/planned-links/export | 导出活动规划 XLSX，含双端位置、设备、端口、信息点、域及实际控制者。末列追加配线架类型。该报表与静态导入模板分开。 |

400 表示参数或端点条件不满足，403 表示无权操作，404 表示目标不在可操作范围或不存在。版本冲突、关联冲突和卸载保护返回 409 和可展示的 message。失败时重新读取，禁止把旧快照显示为新状态。

## MIB-01 标准 MIB

读取沿用 SPP 登录权限，策略写入及客户目录限 ADMIN、SUPER_ADMIN。设备采集沿用现有管理员 权限。客户用于关联隔离，现有账号角色没有新增租户行级授权。

| 接口 | 契约 |
|---|---|
| GET /api/nms/mib/customers | 活动网络客户 ID、编码、名称 |
| GET /api/nms/mib/switches/{id} | 有效 policy、继承状态、Profile、采样时间、分域 coverage、近 48 次有效时间、历史库存、未定位 LLDP。诊断 JSON 列以字符串返回，无凭据 |
| PUT /api/nms/mib/switches/{id} | 请求体见下。只允许补充未设置的客户，不能覆盖已有归属。policy 为 null 恢复继承。写入与采集共用设备锁，写操作记入审计。成功后重新采集 |
| GET /api/nms/mib/port | pointId 或 devicePortId 二选一。返回零或一条规划、接口、RFID、LLDP、采集范围和时效记录 |
| GET /api/nms/mib/observations | devicePortId 或完整 ip，history 默认 false，current 从 1 开始，size 默认 20 上限 100。返回 records、total、current、size |
| POST /api/nms/access/{id}/source | 现有配置增加 protocol=IP、customerId 和 policy，需已授权的非空 gateway，contexts 留空。沿用 v2c 加密凭据和原采集入口 |

示例仅说明参数格式，实际 ID 取自授权台账。

```json
{"customerId":911,"policy":{"scope":"campus/blue","gateway":{"18":100,"23":200},"contexts":[]}}
```

scope 表示已核对的二层网络与 VRF 组合，可用字母、数字、点、斜线、短横线、下划线，最长 80 字符。gateway 最多 128 对三层 ifIndex 到 VLAN 映射。空对象关闭邻居采集。contexts 最多 32 个 VLAN，限 1–4094，仅在设备明确支持独立 VLAN community 时启用，启用后只取指定上下文 FDB。设备无覆盖策略时继承活动 nms_mib_profiles.capability_json.standardMib，结构同 policy。网关观测为默认 SNMP 实例，未枚举 VRF。

终端、扫描和观测返回 switch_mgmt_ip、endpoint_ips（逗号分隔）、network_scope、vlan_candidates、fdb_status、ip_conflict。终端及观测 evidence 为各 IP 来源的 JSON 数组字符串。原扫描 ip_address 始终为管理 IP。扫描范围不完整时目标标 UNKNOWN / FDB_PARTIAL，可复查。graph.paths.detail 补充 FDB 证据 ID、scope、vlan、候选、IP、attachment、冲突与 LLDP 管理地址。LLDP 可含本端 local_chassis 与远端 chassis_subtype，仅同客户双向 MAC 型机箱身份、接口名型端口互证时设置 reciprocal。原有路径类型保留。

## 机柜实时映射 REST

ADMIN / SUPER_ADMIN 以 `/api/racks/{rackId}/mapping-sync/dtus/{dtuId}/live-preview` 为基址。

- POST 发起 READ_PANEL_STATUS，返回 queryId、status。可选 linkId 限定活动链路的面板和待写端口。
- GET `/{queryId}` 取得进度、total、missing，完成后取得 reviewId、ports、rackPortCounts 和 outsideCurrentRackPortCount。按租户、DTU、面板与查询窗口选择最新 3.5 STATUS，允许周期上报，核对原始 ports 与已接纳观测。3.5 的 STATUS 无请求 ID，不保证特定上报由查询触发。
- POST `/confirm` 提交 queryId、reviewId、approvedIds（选中范围全部变更行 id）、confirmClear 和可选 panelIds（本次采集的配线架字符串 ID 数组，非空、无重复，单端不传）。省略 panelIds 沿用原范围。全量命令中未选配线架保留平台期望，须为 APPLIED 且确认版本、UID 与期望一致，否则拒绝，服务端重验后返回 commandId、mappingCount。无有效预览、变更未全批准、目标变化或证据不足时拒绝。沿用命令结果查询及原 7.11。未变更任何 MQTT 字段。
- 机柜 WebSocket 的 DTU_HEARTBEAT 携带心跳摘要，RFID_STATUS_CHANGED 提示按机柜读取最新端口状态。GET port-statuses 和 visualization 追加 rfid，原规划 state 不变。
- RACK-08 的 planned-links、visualization.plannedLinks 与 /api/link-health 的 rows 为有电子配线架的链路追加同结构 rfid，跨柜按 port_b_id 读取。rfid.displayStatus 限 CORRECT、ILLEGAL_CONNECT、ILLEGAL_DISCONNECT、IDLE、UNKNOWN。采样时间 sampledAt 为毫秒。verification_state 和 evidence.rfid 仍是各自核验时的结论。直连无 RFID。
- /api/port-overview 电子配线架的 state 与上述五态一致，state 筛选支持两个非法状态，summary 增加 illegal_connect、illegal_disconnect。异常筛选包含两类非法和未知。交换机沿用原定义。PORT_EVENT、PORT_ALARM、PANEL_STATUS 等提交后经 RFID_STATUS_CHANGED 通知面板所在柜与关联规划所在柜。

<a id="search"></a>
## 后台资源搜索

- 登录用户 POST `/api/search/global` 为只读。JSON 请求 keyword 去首尾空白后 1～128 字符，page 从 1 开始，size 为 1～100。type 省略、空串或 null 为预览，每类最多 3 条，整体最多 8 条。ALL、INFO_POINT、ROOM、RACK、DEVICE、SCAN_RESULT 为分页模式。非法范围返回 400。原 GET `/api/search` 和 GET `/api/search/global` 保持兼容。
- 返回 records 与布尔 hasMore。记录含 type、id、code、label、location、reason、floor_id、room_id、job_id、observed_at、point_count，非适用字段可空。score、预览 pos 与 group_size 仅用于排序和分组。id 为对应类型的数据库主键。扫描时间取 snapshot_time，历史观测单列。新入口不将关键词写入跳转 URL。
- 信息点分页 keyword 保留原位置和备注条件，增加档案、用途和空间检索。GET `/api/scan-jobs/{id}/results` 新增可选 resultId，与任务 ID 和已有筛选条件取交集，未提供时行为不变。

## 园区总图 REST

[CampusController](../backend/src/main/java/com/smartpatch/panel/controller/CampusController.java) 路径以 `/api/cad/campuses` 为根。继承 CAD 菜单。只读角色仅可 GET 根列表、GET `/{id}` 发布快照。楼栋选项沿用 `GET /api/buildings/options`。以下操作仅授权管理员可用。

| 操作 | 输入与结果 |
|---|---|
| GET /drafts、/{id}/draft、/{id}/history | 草稿列表、最新快照、最近 100 条版本摘要 |
| POST 根路径 | multipart name、file、可选 layer 指定通信图层。换图额外提供 planId 与 version。返回园区 ID |
| POST /{id}/routes?version= | JSON a、z 为楼栋对象下标，start、end 为可空入楼段下标，via 为必经段下标集合，tolerance 为图幅千分比。返回至多八条候选，含 points、segments、gap、joins、crossings |
| PUT /{id}/draft | version 与完整 state，保存草稿。楼栋绑定指向真实 buildingId。各缆恰好 12 芯，每芯含 status、aPort、zPort、remark |
| POST /{id}/publish?version=、/{id}/restore/{target}?version= | 发布或恢复到新草稿，返回新版本号 |

[数据类型](../frontend/src/types/campus.ts)和[后端复验](../backend/src/main/java/com/smartpatch/panel/service/CampusService.java)。管线索引按原图后接手绘管段，从 0 起。候选搜索有预算限制，最多 2000 段、12 个必经段、单路径 512 段，容差 0～20。无候选时应调整选段和图层。400 参数或复核缺失，409 名称、版本、楼栋引用或换图冲突，422 提取失败，502/503 转换器不可用或忙。转换器内部 POST `/convert/campus/{filename}` 只接收受限共享文件名。
