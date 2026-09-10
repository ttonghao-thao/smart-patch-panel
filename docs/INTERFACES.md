# INTERFACES

集中维护平台REST、实时通道、MQTT、RS485、SNMP/SSH、VCT、导入及运行参数。对象身份只见[DOMAIN_MODEL](DOMAIN_MODEL.md)，模块调用链只见[ARCHITECTURE](ARCHITECTURE.md)。这是当前代码契约，不把已知缺口写成期望行为。

<a id="auth"></a>
## REST通用规则与认证

- 默认API前缀/api，浏览器使用同站路径及Bearer JWT。登录POST `/api/auth/login`，当前用户GET `/api/auth/me`，改密POST `/api/auth/change-password`；请求字段见[AuthController.java](../backend/src/main/java/com/smartpatch/panel/controller/AuthController.java)。401为未认证，403为角色拒绝，428为必须改密；参数、缺失对象和并发冲突另走具体处理器。
- JWT无状态；BCrypt存密码；用户详情默认15秒进程内缓存，用户写入后失效。SUPER_ADMIN继承ADMIN/OPERATOR权限；当前账号管理主要维护ADMIN。
- `/api/auth/login`、`/api/health`、`/api/mobile/**`、`/uploads/**`、`/ws/**`放行，另放行OPTIONS及ASYNC/ERROR分派；其他请求至少登录。逐操作角色仍以方法/类注解为准，不能把页面按钮权限当作后端保护。[SecurityConfig.java](../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)、[UserPrincipal.java](../backend/src/main/java/com/smartpatch/panel/security/UserPrincipal.java)。
- A表示SUPER_ADMIN/ADMIN，O表示A加OPERATOR；该缩写仅用于本文件。通用phase2/phase3读要求登录、写主要要求O；其资源域不限制路由phase编号。
- MyBatis分页IPage与通用Map均有records/total/current/size；还有List、聚合Map、文件响应，无统一data包装。通用分页size限制1～200；专用接口各自定义筛选。[BaseCrudController.java](../backend/src/main/java/com/smartpatch/panel/common/BaseCrudController.java)、[GenericCrudService.java](../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java)。
- 实体常用camelCase，JdbcTemplate Map和部分DTO使用snake_case；前端有显式转换。字段可缺失与JSON null不同，SQL外连接可能返回null；当前TS声明尚不完整（C23）。不要全局改名或按视图ID猜数据库主键。

<a id="rest"></a>
## REST入口目录

下表覆盖当前controller目录全部处理器，按用途合并；是入口/签名索引，不是“每个前缀都支持CRUD”的承诺。完整子路径、query参数、请求DTO、返回Map须从链接处理器和调用服务读取，继承GET还需读BaseCrudController。关键写入契约在后文展开；旧六月API清单不作为当前契约。

| 入口族 | 当前用途/边界 | 处理器与字段来源 |
|---|---|---|
| `/api/auth、/api/users、/api/health` | 登录/本人信息/改密、管理员用户管理、健康检查 | [AuthController.java](../backend/src/main/java/com/smartpatch/panel/controller/AuthController.java)、[UserController.java](../backend/src/main/java/com/smartpatch/panel/controller/UserController.java)、[HealthController.java](../backend/src/main/java/com/smartpatch/panel/controller/HealthController.java) |
| `/api/buildings、/api/floors、/api/rooms` | 空间CRUD及楼层options/markers/房间详情；写入A | [BuildingController.java](../backend/src/main/java/com/smartpatch/panel/controller/BuildingController.java)、[FloorController.java](../backend/src/main/java/com/smartpatch/panel/controller/FloorController.java)、[RoomController.java](../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java) |
| `/api/maps` | GET列表/详情、POST upload multipart、DELETE底图；专用楼层资源校验 | [MapController.java](../backend/src/main/java/com/smartpatch/panel/controller/MapController.java) |
| `/api/racks` | 机柜CRUD、overview、visualization、delete-impact；写入A | [RackController.java](../backend/src/main/java/com/smartpatch/panel/controller/RackController.java) |
| `/api/racks/{rackId}/planned-links、/mapping-sync` | 规划/核验/期望映射；写入A，预检与命令状态读取 | [RackTopologyController.java](../backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java) |
| `/api/devices` | 资产/上架、available-for-rack、dtu-options-for-rack、management-overview、DTU组级panel-model；写入A | [DeviceController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceController.java) |
| `/api/system/device-brands、/api/device-model-management` | 品牌与型号生命周期；全量configuration为A、受限panel-configuration为O | [DeviceBrandController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceBrandController.java)、[DeviceModelManagementController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceModelManagementController.java) |
| `/api/device-models` | visual-editor、supported-types、templates、panel-image、ports识别/生成/保存、apply-to-device等仍有处理器；不是均已退役的URL | [DeviceTemplateActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/DeviceTemplateActionController.java) |
| `/api/ports、/api/port-overview` | 配置端口查询、导航/详情、受控LED与命令状态；/api/ports写为denyAll | [PortController.java](../backend/src/main/java/com/smartpatch/panel/controller/PortController.java)、[PortOverviewController.java](../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewController.java)、[PortOverviewRealtimeController.java](../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewRealtimeController.java) |
| `/api/info-points` | 台账、map-marker(s)、position、operation、room-summary/operation-detail | [InfoPointController.java](../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java) |
| `/api/mobile/info-points/{code}、/api/qrcodes` | 公开扫码详情；认证二维码PNG及批量ZIP | [MobileInfoPointController.java](../backend/src/main/java/com/smartpatch/panel/controller/MobileInfoPointController.java)、[QrBatchController.java](../backend/src/main/java/com/smartpatch/panel/controller/QrBatchController.java) |
| `/api/information-points/import、/api/rack/static-links/import` | template/validate/commit；详见导入契约 | [TemplateImportController.java](../backend/src/main/java/com/smartpatch/panel/controller/TemplateImportController.java) |
| `/api/cad/imports` | 上传、parse、review、candidates、registration、regions、publish；查看登录、写入A | [CadImportController.java](../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java) |
| `/api/ops-monitor` | DTU列表、snapshot、trend及主动refresh | [OpsMonitorController.java](../backend/src/main/java/com/smartpatch/panel/controller/OpsMonitorController.java) |
| `/api/dtus` | 查询、location、rs485-chain、registers/status-records/env-readings、query-*、firmware/OTA；专用CRUD拒绝但heartbeat仍直接写库 | [NmsDtuPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java)、[DtuActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/DtuActionController.java) |
| `/api/system/control-interface-test` | options、DTU topology、POST commands与命令状态；O，真实设备操作 | [ControlInterfaceTestController.java](../backend/src/main/java/com/smartpatch/panel/controller/ControlInterfaceTestController.java) |
| `/api/system/mqtt-configs、/api/mqtt/broadcast` | 活动连接配置/测试；discover及config广播与进度读取 | [SystemMqttConfigController.java](../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java)、[MqttBroadcastController.java](../backend/src/main/java/com/smartpatch/panel/controller/MqttBroadcastController.java) |
| `/api/patch-panels、/api/patch-panel-ports` | NMS配线架/端口视图、LED、事件/告警；ID按处理器的NMS实体解释 | [NmsPatchPanelPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsPatchPanelPortalController.java) |
| `/api/switches、/api/switch-ports` | 配置/观测端口、MAC、discover/poll、兼容vct-test | [NmsSwitchPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsSwitchPortalController.java) |
| `/api/scan-jobs、/api/nms-mac` | 真实SNMP任务与结果、MAC分析/事件/策略 | [ScanController.java](../backend/src/main/java/com/smartpatch/panel/controller/ScanController.java)、[NmsMacMonitorController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsMacMonitorController.java) |
| `/api/nms-vct` | options、manual/from-alert、CLI配置/探测/测试、history/jobs | [NmsVctController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java) |
| `/api/alerts、/api/alarms` | 告警列表、处置、详情、timeline/导出；alarms是别名分支 | [AlertCenterController.java](../backend/src/main/java/com/smartpatch/panel/controller/AlertCenterController.java)、[AlarmAliasController.java](../backend/src/main/java/com/smartpatch/panel/controller/AlarmAliasController.java) |
| `/api/service/commands、/api/commands` | 生产命令只读聚合/O；另有通用run/cancel，不具备同样约束 | [ServiceCommandQueryController.java](../backend/src/main/java/com/smartpatch/panel/controller/ServiceCommandQueryController.java)、[CommandActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java) |
| `/api/work-orders及alerts/{id}/to-work-order` | 转工单、assign/process/close/logs；动作权限/事务/操作者缺口未修复 | [WorkOrderActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java) |
| `/api/reports、/api/exports` | 聚合/导出/下钻；reports日期未参与SQL，不能承诺筛选生效 | [ReportController.java](../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)、[ImportExportController.java](../backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java) |
| `/api/dashboard、/api/screen、/api/search` | 聚合、大屏资源/配置、快速与全局搜索 | [DashboardController.java](../backend/src/main/java/com/smartpatch/panel/controller/DashboardController.java)、[Phase2DashboardController.java](../backend/src/main/java/com/smartpatch/panel/controller/Phase2DashboardController.java)、[ScreenController.java](../backend/src/main/java/com/smartpatch/panel/controller/ScreenController.java)、[SearchController.java](../backend/src/main/java/com/smartpatch/panel/controller/SearchController.java) |
| `/api/phase2/{resource}、/api/phase3/{resource}` | 共享通用资源注册表；写入字段白名单不等于领域完整校验 | [Phase2CrudController.java](../backend/src/main/java/com/smartpatch/panel/controller/Phase2CrudController.java)、[Phase3CrudController.java](../backend/src/main/java/com/smartpatch/panel/controller/Phase3CrudController.java) |
| `/api/cabinets、/api/wiring-rooms及兼容子路径` | 别名机柜、位置、图/地图对象、信息点链路/二维码、文件上传、dashboard trends等保留 | [WebPortalCompatibilityController.java](../backend/src/main/java/com/smartpatch/panel/controller/WebPortalCompatibilityController.java) |

注册表中的每个resource键、表、可写字段和搜索列集中在[ResourceRegistry.java](../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java)；调用端必须查该定义，不臆造资源名。SNMP观测ID、统一设备/端口ID和MQTT业务ID的区别见[领域身份](DOMAIN_MODEL.md#ports)。

### 关键REST写入契约

| 操作 | 请求与结果 |
|---|---|
| 型号配置 | PUT /api/device-model-management/models/{id}/configuration；panel-configuration为受限样张/端口保存；removed_port_ids必须与服务端差集一致；字段由DeviceModelManagementService解析 |
| 规划创建/预检 | POST /api/racks/{rackId}/planned-links及/precheck；portAId/portBId（亦接受snake_case），创建可带infoPointId/label；都是配置端口主键 |
| 移动/信息点 | PATCH .../planned-links/{linkId}/endpoint：movingEnd、targetPortId、expectedVersion、可选traceId（接受snake_case）；PUT .../info-point：infoPointId可空 |
| 核验/映射 | POST .../{linkId}/verify返回PENDING；mapping-sync接mode（默认CURRENT）/jumperUid；DTU all发送前GET all/preview，范围跨整个DTU；GET mapping-sync/commands/{commandId}读结果 |
| 控制测试 | POST /api/system/control-interface-test/commands：{dtuId,command,target,params}，dtuId为DTU台账主键；options/topology提供真实选择；GET commands/{commandId}读取结果 |
| MQTT配置 | POST/PUT /api/system/mqtt-configs：client_id/broker_uri/username/password/root_topic/customer_id/enabled；client_id由环境约束；专用响应脱敏，未限制root_topic层数 |
| 发现/广播 | POST /api/mqtt/broadcast/discover可带customerId/customer_id；config载荷为customer_id、config_version、可选force_apply及items，由MqttBroadcastService校验；GET discover/{requestId}或config/{messageId}跟踪 |
| SNMP扫描 | POST /api/scan-jobs选择起止IPv4范围，只筛选已有合规交换机；GET /{id}和/{id}/results读取持久化进度/结果 |
| VCT | POST /api/nms-vct/manual使用query devicePortId优先、兼容switchPortId、impactConfirmed；202返回异步任务，GET /jobs/{jobId}读取，非同步检测值 |
| 服务中心 | GET /api/service/commands聚合查询，位置来自当前资产；广播无单台位置；不提供生产页运行/取消入口 |

表内请求例子为字段结构说明，不是可直接使用的现场参数。服务端详细校验来源：[DeviceModelManagementService.java](../backend/src/main/java/com/smartpatch/panel/service/DeviceModelManagementService.java)、[RackTopologyController.java](../backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java)、[ControlInterfaceTestService.java](../backend/src/main/java/com/smartpatch/panel/service/ControlInterfaceTestService.java)、[SystemMqttConfigController.java](../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java)、[MqttBroadcastService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java)、[ScanController.java](../backend/src/main/java/com/smartpatch/panel/controller/ScanController.java)、[NmsVctController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java)。

<a id="exceptions"></a>
### 兼容入口的实际例外

- 通用GET mqtt-configs、notification-configs会select *返回密码列；mqtt-configs及型号通用写部分被拒绝，但dtus/dtu-panels/dtu-port-states等仍可写，不能替代专用业务接口（C04/C05）。
- POST /api/commands/{id}/run直接发布，缺少正式调度部分租户/等待集合/映射准备；cancel只改库，不撤回DTU操作。部分工单动作只登录校验、操作人来自请求，且多SQL无事务（C03/C07/C08）。
- POST /api/dtus/{id}/heartbeat以query onlineStatus（默认ONLINE）、message直接更新在线/告警/心跳时间并插入dtu_heartbeats，可创建告警。没有方法角色注解或完整事务，不代表收到真实MQTT。这是本阶段对C04/C07/C08的补充，源码[DtuActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/DtuActionController.java)；没有执行该接口。
- 原actual-links、demo/events、GIS/inspection等退役接口不纳入可用目录；残留表/路由名不证明恢复能力。所有兼容路径是否关闭仍未裁决。

<a id="realtime"></a>
## 实时通道与文件

GET /api/port-overview/events为认证text/event-stream；只发变化标识，客户端合并通知后重读REST，不能当原始MQTT数据流。Nginx关闭此路径缓冲并透传Authorization。

/ws/racks按rackId订阅，/ws/alerts广播告警；当前只配置Origin和会话参数，没有用户握手认证（C06）。公开/uploads由Backend本地文件服务提供；它与mobile公开详情一起属于明确可见范围，不是统一私有下载服务。证据：[WebSocketConfig.java](../backend/src/main/java/com/smartpatch/panel/config/WebSocketConfig.java)、[RackEventWebSocketHandler.java](../backend/src/main/java/com/smartpatch/panel/rack/RackEventWebSocketHandler.java)、[PortOverviewRealtimeController.java](../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewRealtimeController.java)、[nginx.conf](../frontend/nginx.conf)。

<a id="mqtt"></a>
## MQTT Topic与Payload

运行默认根为线架系统，当前只能按单层根解析（C26）；设备身份/状态语义见[DOMAIN_MODEL](DOMAIN_MODEL.md#edge)。各消息族完整路径为：

| Topic | 方向/类型 |
|---|---|
| {root}/{customer_id}/dtu/{dtu_id}/register | 上行REGISTER |
| {root}/{customer_id}/dtu/{dtu_id}/status | 上行STATUS，含LWT与OTA状态分支 |
| {root}/{customer_id}/dtu/{dtu_id}/control | 下行CONTROL |
| {root}/{customer_id}/dtu/{dtu_id}/response | 上行RESPONSE |
| {root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/event | 上行EVENT |
| {root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/alarm | 上行ALARM |
| {root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/status | 上行STATUS |
| {root}/{customer_id}/jumper/{dtu_id}/status | 上行STATUS汇总 |
| {root}/{customer_id}/env/{dtu_id}/sensor | 上行STATUS环境采样 |
| {root}/broadcast/dtu/discover、{root}/broadcast/dtu/config | 下行DISCOVER/CONFIG；租户在Payload筛选 |

通用信封为msg_id、timestamp（Unix毫秒）、dtu_id、type、payload；广播dtu_id为PLATFORM。LWT允许省略msg_id/timestamp。Topic、信封和panel载荷身份大小写精确匹配；绑定运行租户时拒绝其他租户，空配置租户表示当前Broker内不限制单一租户。

| Payload分支 | 当前主字段与校验 |
|---|---|
| REGISTER | firmware_version、network_type、panel_count、uptime、panels；uptime为非负毫秒时长；panel_count等于数组长度；panel含panel_id/address/position及可选panel_uid |
| DTU STATUS | network_status、panel_online/offline、mqtt_connected、rs485_status；可选CPU/内存；OTA和LWT按独立分支校验 |
| EVENT | panel_id、port_id、event_id、event_type及jumper_uid/previous_jumper_uid；CONNECT新有旧空、DISCONNECT新空旧有、MOVE新旧均有且不同 |
| ALARM | panel_id、port_id、alarm_type、severity、expected_jumper_uid、actual_jumper_uid；ILLEGAL_CONNECT实际UID与期望不同，ILLEGAL_DISCONNECT实际为空；WARNING/CRITICAL |
| Panel STATUS | panel_id/position/address/online/last_poll_time/ports；ports含port_id、status、jumper_uid等快照字段 |
| Jumper STATUS | panels数组，逐面板panel_id/position/ports；代表配线架端观测，不能构造精确跳线对 |
| ENV | temperature/humidity/sensor_update_time可缺；无采样时间只记日志，不写读数；有效湿度0～100 |
| RESPONSE | original_msg_id、command、success、result、error_code、error_message；成功为0+对象result+null错误，失败为非0+null结果+非空错误字符串；错误码白名单见Validator |
| 配置items | heartbeat_interval 10～3600、poll_interval_ms 100～10000、modbus_timeout_ms 200～5000、mqtt_keepalive 10～300、event_debounce_ms 0～5000、alarm_enabled布尔；其他键拒绝 |

逻辑端口1～24；address 1～247，position 1～128；jumper_uid为16位大写hex，panel_uid为24位大写hex。该表提炼主字段，不新增未由校验器/协议定义的扩展。字段存在、null和必填条件完整分支由[MqttProtocolValidator.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)维护，Topic路由见[MqttTopicRouter.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopicRouter.java)。

### 控制命令与完成主题

CONTROL.payload={command,target,params}。下表target为报文目标，不是REST主键。

| command | target / params | 完成判据 |
|---|---|---|
| SET_PORT_LED | panel_id；port_id、led_mode=OFF/BLINK_RED/BLINK_GREEN/BLINK_BLUE | 7.11 response |
| READ_PANEL_STATUS | panel_id或all | patchpanel status等待集合 |
| QUERY_JUMPER_STATUS | all | jumper status |
| QUERY_ENV_SENSOR | all | env sensor |
| QUERY_DTU_STATUS | dtu | dtu status |
| SYNC_PORT_MAPPING | panel_id；port_id、jumper_uid（null清除） | 7.11 response后更新已应用映射 |
| SYNC_ALL_MAPPING | all；mappings数组 | 7.11 response；范围为整个DTU |
| REBOOT | dtu | 7.11 response |
| APPLY_DTU_CONFIG | dtu；config_version、force_apply、items | Validator/通用发布可达；专用测试页排除，定位待裁决 |
| OTA_UPGRADE | dtu；firmware_url、firmware_version、file_size、checksum_type、checksum、可选force_upgrade | 多阶段response/status，最终目标版本REGISTER确认 |

正式测试入口支持其中除OTA/APPLY的8种，OTA独立入口。四类查询由状态主题完成，不套用“每个命令一条response”的概括。正式response同时关联租户、DTU、命令、original_msg_id；查询、映射及OTA有准备/超时状态，通用run例外见上文。

发现广播以request_id关联REGISTER的discovery_request_id，可用空租户发现全部；配置广播要求明确已注册租户、config_version/items，按BROADCAST_CONFIG response统计目标快照内结果。发布、响应、完成及失败分别保留，不把发布成功当设备执行成功。

默认QoS=1；panel status/env订阅QoS=0，其余用配置值；下发retained=false。入站独立收件箱、未知DTU重放与错误持久化见[架构](ARCHITECTURE.md)。

原始协议[源文件](线架系统功能需求与MQTT协议设计.md)与[帮助页副本](../frontend/public/docs/mqtt-protocol.md)当前仅差APPLY_DTU_CONFIG命令行（C01/C02），panel_id生成方仍有文字冲突（C10）。本次没有任选一份覆盖另一份；协议变更需同步源、副本、校验/处理器和测试，并明确设备兼容影响。

证据：[MqttStatusCommandTracker.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttStatusCommandTracker.java)、[MqttCommandTimeoutService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttCommandTimeoutService.java)、[MqttBroadcastService.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java)、[NmsMappingSyncService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsMappingSyncService.java)、[MqttMessageProcessor.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)。

<a id="rs485"></a>
## RS485与外部设备责任

设备协议为9600/8N1 Modbus-RTU：0x03读保持寄存器，0x06写单寄存器，0x40～0x44发现/分配/确认地址。LED寄存器0x0001值为(port_id << 8) | color_mode，模式0/1/2/3对应灭/红闪/绿闪/蓝闪；端口n卡号起始为0x0002+(n−1)×4，占4寄存器，CRC低字节在前。

具体帧和时序仅引用[设备协议第6章](线架系统功能需求与MQTT协议设计.md#6-dtu-与配线架间协议modbus-rtu)，平台无固件或串口执行实现，不能把文档示例及128节点上限称作现场实测。

<a id="switch"></a>
## SNMP、SSH与VCT

SNMP4J Collector只接受v1/v2c，从已配置IP/版本/团体字目标读系统、接口和MAC；OID、端口命名/物理识别及绑定规则以[Snmp4jNmsSwitchCollector.java](../backend/src/main/java/com/smartpatch/panel/service/snmp/Snmp4jNmsSwitchCollector.java)、[NmsSnmpPollingService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)及其调用适配器为准。扫描不做Ping/ARP全网资产发现，SNMPv3/所有MIB/LLDP覆盖未获实现证明。

VCT只使用固定Huawei VRP/H3C Comware/Cisco IOS适配器；接口名严格校验，不接受任意CLI。SSHJ连接固定SHA-256主机指纹，密码经部署密钥AES-GCM加密，探测只提供待核对候选值；不自动enable提权。[VctVendorProfile.java](../backend/src/main/java/com/smartpatch/panel/service/vct/VctVendorProfile.java)、[SshjSwitchCliClient.java](../backend/src/main/java/com/smartpatch/panel/service/vct/SshjSwitchCliClient.java)、[VctCredentialCipher.java](../backend/src/main/java/com/smartpatch/panel/service/vct/VctCredentialCipher.java)。

任务状态PENDING/RUNNING/COMPLETED/FAILED/UNSUPPORTED；检测结果NORMAL/FAULT/FAILED/UNSUPPORTED/UNKNOWN。每交换机同一时刻最多一个等待/执行任务，保存四线对、长度、故障距离和受限原始回显；结果由[VctResultParser.java](../backend/src/main/java/com/smartpatch/panel/service/vct/VctResultParser.java)解析。impactConfirmed是实际影响确认；任务受理不等于完成，实机兼容性未验收。

OTA ZIP要求单manifest.yml/.yaml和单bin，校验大小及MD5/SHA256实际值；返回可访问HTTP(S)地址，不能给DTU浏览器blob地址。平台做URL结构校验，授权域名、下载安装和回退属于设备侧责任。[NmsDtuPortalController.java](../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java)。

<a id="import"></a>
## 数据导入与导出

### Excel

GET `/api/information-points/import/template`和`/api/rack/static-links/import/template`返回现行空XLSX。对应POST validate接受multipart字段file（xlsx/xls），返回importId、total、validCount、invalidCount、rows[{rowIndex,valid,data,errors}]；POST commit JSON引用importId，onlyValid默认true，信息点duplicateStrategy为overwrite/skip/error（默认overwrite，未知值也回落overwrite）。成功/失败行数以返回结果为准，不能按HTTP200宣称整批成功。

- 信息点Sheet匹配“信息点”，15列顺序：楼栋名称、楼层名称、楼层号、房间名称、房间号、房间类型、信息点ID、信息点IP、信息点MAC、信息点主机名称、部门、联系人、电话、类型、重要程度。
- 静态链路Sheet匹配“静态链路信息”，18列顺序分三组：交换机7列（楼栋名称、楼层名称、房间名称、房间类型、交换机ID、交换机端口ID、交换机端口名）；配线架6列（楼栋名称、楼层名称、房间名称、房间类型、配线架ID、配线架端口）；信息点5列（楼栋名称、楼层名称、房间名称、房间类型、信息点ID）。全部必填，不创建缺失位置。
- 表头数量/顺序严格；静态附件旧4列及IODemo/demo不是当前模板。信息点导出同15列，可重新导入。端口ID含义见[领域标识](DOMAIN_MODEL.md#ports)，不能传数据库主键代替模板中的业务端口编号。
- 预览为进程内ConcurrentHashMap，提交后删除；每行独立事务，整批可能部分成功；不具备重启恢复或跨实例共享。

字段格式、位置/枚举、重复策略及响应计数的唯一实现来源：[TemplateExcelImportService.java](../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)。报表GET `/api/reports/{type}`及/export/drilldown，日期参数目前未进SQL；静态/信息点/指令正式导出见[ImportExportController.java](../backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java)，不拿历史XLS报表样例当导入契约。

### CAD

POST /api/cad/imports上传已有buildingId及multipart file（ASCII DXF），GET列表/详情只读；POST /{id}/parse重解析；PUT /{id}/review保存reviewVersion及sheets/floors/rooms/points；POST candidates/registration/regions携带reviewVersion；POST publish把reviewVersion放query。候选confirmed、coordinateSheetId、xPercent/yPercent、mergedIntoId等按[CadImportController.java](../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java)与[CadImportService.java](../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)解析。

CAD详情增加 existingFloors、existingRooms（仅目标楼栋，房间含 candidateRoomType）和 floorCapacity {configured,existing,creating,required}。候选下拉不再依赖全库分页截断的资源列表。

POST /{id}/assistance 为管理员只读辅助预览：{reviewVersion,draft,operation,floorCandidateId?,pointIds?,roomCandidateId?}。draft沿用review的sheets/floors/rooms/points；只接受本任务候选ID的可编辑字段，归属及原始来源由服务端读取。operation支持MATCH_FLOORS、MATCH_ROOMS、ASSIGN_ROOM、CONFIRM_ROOMS、CONFIRM_POINTS、CONFIRM_ALL。房间匹配/本层确认/分配需要floorCandidateId；点位确认和分配需要本层显式pointIds；分配另需有效roomCandidateId。返回{reviewVersion,operation,changes,skipped,unchanged}，changes每项含kind/id/label/reason/values，skipped含kind/id/label/reason。只生成建议、不落库；应用后仍通过review保存版本，发布不接受辅助预览代替复核。

POST /{id}/floor-capacity 为管理员写操作：{reviewVersion,expectedFloorCount,floorCount}。锁定任务与楼栋，拒绝旧复核版本、旧楼栋层数、非整数及小于发布所需数量的新层数；立即更新楼栋设置、递增reviewVersion、重新计算阻断并写审计，返回任务详情。不创建楼层。发布前再次校验容量，不再自动扩大floor_count；旧客户端发布超容量任务同样会被阻止。无需Schema迁移，需前后端一起更新。

旧版本/已发布任务/未解决阻断拒绝写入，队列满503。三点配准、主图、位置和房间归属必须满足发布规则；仅复核通过的保存版本一次SQL事务发布，原文件/预览不随SQL回滚。单位未知确认门与项目符号映射编辑链未完整实现。

Backend→converter：POST /convert/building-dxf，JSON {sourcePath,outputDir,regions}及Content-Length；是共享路径参数，不是DXF文件体。返回dxfVersion/units/layers/sheets/symbolMappings/summary；rooms和points在各sheet内部，后端再生成楼层等候选，最终以[CadImportWorker.java](../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)和[app.py](../cad-converter/app.py)为准。转换器GET /health，embedded等价执行--parse-file；HTTP转换路径受CAD_UPLOAD_ROOT限制。

<a id="config"></a>
## 运行配置契约

以下是版本化默认值，未读取实际部署.env；完整变量声明只引用[application.yml](../backend/src/main/resources/application.yml)、[docker-compose.yml](../docker-compose.yml)、[.env.example](../.env.example)，不复制凭据默认字面量。

| 边界 | 当前默认/行为 |
|---|---|
| HTTP入口 | 本地Vite5173→Backend8080；Compose宿主8088→Nginx80，Backend8080亦映射；converter8090仅容器网络 |
| 数据/缓存 | PostgreSQL16、Redis7；宿主端口在Compose映射，非全部内网隔离；Flyway只扫描final-schema |
| MQTT | APP_MQTT_*启动同步默认配置；最多一条活动连接；可选mqtt-broker profile或外部Broker；根默认为线架系统，重试与重载由Gateway承担 |
| 身份/时效 | JWT_SECRET至少32字节；用户缓存默认15s；首次改密默认启用；APP_CORS_ALLOWED_ORIGINS按来源配置 |
| 观测 | SNMP周期默认关闭、120s间隔；核验RFID/SNMP与端口概览新鲜度分别默认5m；DTU心跳超时180s、指标历史7天 |
| VCT | APP_NMS_VCT_CREDENTIAL_KEY默认空，max-output-chars默认50000；存在代码不等于凭据已配置 |
| 文件/CAD | 普通上传20MiB；CAD256MiB；Spring文件256MB/请求260MB，Nginx260m；转换参数64KiB、结果32MiB、执行600s、HTTP槽2 |
| CAD运行 | 本地CAD_CONVERTER_URL=embedded，脚本依赖python3；Compose为HTTP共享卷，转换器默认2GiB/2CPU |
| 日志/时间 | 业务包默认DEBUG会记MQTT完整Payload；BACKEND_LOG_LEVEL可调整；Compose默认Asia/Shanghai，协议时间戳仍Unix毫秒 |

这些约束不是整栈验收结果；已知配置/治理缺口和外部环境验证见[TASK_BOARD](TASK_BOARD.md)。
