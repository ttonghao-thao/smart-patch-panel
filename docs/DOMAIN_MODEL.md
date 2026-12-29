# DOMAIN_MODEL

本文集中维护对象身份、关系、状态含义；接口序列化见[INTERFACES](INTERFACES.md)。依据是 [最终 Schema 目录](../backend/src/main/resources/db/final-schema) 和业务服务。

<a id="schema"></a>
V26 在 dtu_controllers 增加 monitor_hidden，默认 false。仅影响监控列表，可由同一 customer_id、code 的 REGISTER 或生效的在线 STATUS 重置。保留设备、配线架与原有归属。

## 运行 Schema

[V44](../backend/src/main/resources/db/final-schema/V44__direct_route_device.sql) 增加 planned_port_links.route_device_id，引用 devices.id。手工直连可经一台同柜无端口设备，多条规划可共用。rack_route_devices 只接受在架启用、型号端口数为零且无任何端口记录的设备，排除交换机、DTU 和内置配线架。设备编号和 U 位随台账读取。活动引用须先解除再移柜、下架、换型号或删除途经设备，交换机跨柜前也须先解除。无中间端口占用、读卡或接线确认。历史链路不自动补录，删除设备时已停用链路的引用置空。

[V43](../backend/src/main/resources/db/final-schema/V43__passive_link_endpoints.sql) 统一普通配线架端口角色。沿用原规划识别范围，类型编码含 PATCH、PANEL 或配线，排除 SWITCH、交换机、DTU 和 ELECTRONIC_PATCH_PANEL。is_passive_panel_type、is_passive_panel 与 rack_link_locations 对内置普通架和此范围内的自定义架采用相同接线规则。保留资产编码、型号、端口、已有规划与历史证据。仅有上架能力或端口不能判定为配线架。

[V42](../backend/src/main/resources/db/final-schema/V42__panel_medium.sql) 为 device_models 增加 panel_medium。仅 ELECTRONIC_PATCH_PANEL 和 PASSIVE_PATCH_PANEL 使用 COPPER 或 FIBER，已有两类均回填 COPPER。其他类型含自定义 PANEL 保持 NULL。RFID 由这两个类型编码区分，不重复存储。devices、dtu_controllers 默认型号、nms_patch_panels 的引用禁止绑定 FIBER，已引用型号不能改变配线架类型和介质。型号端口是物理接口，不推算芯位、读卡通道或实际接线。

[V41](../backend/src/main/resources/db/final-schema/V41__passive_patch_panel.sql) 新增内置 PASSIVE_PATCH_PANEL，允许安装和配置端口，无管理 IP。planned_port_links 的 wiring_confirmed_by 与 wiring_confirmed_at 成对保存现场确认人和时间。rack_link_locations 增加 panel_type，普通架没有控制 DTU。历史数据不推断转换。

[V40](../backend/src/main/resources/db/final-schema/V40__cad_record_delete.sql) 仅为 cad_import_jobs 增加 deleted_at。逻辑删除限制任务访问，保留原图、复核历史与已发布台账。阻断条件见[接口](INTERFACES.md#cad)。

[V39](../backend/src/main/resources/db/final-schema/V39__campus.sql) 追加 campus_plans、campus_drawings、campus_revisions、campus_building_refs。园区独立维护最新版本和发布版指针。每次写入增加版本，保存快照、整缆折线、操作人及时间。草稿与发布版楼栋引用取并集，按 buildings.id 限制删除，历史快照不阻止删除但恢复时重新校验。楼栋顺序号、管段序号只在对应快照内有效。光缆以园区内不重复编号区分，芯号为 1～12，UNKNOWN、USED、RESERVED、FREE 分别为未登记、在用、备用、空闲，端接为人工文字。不得推导实际通断。

[V38](../backend/src/main/resources/db/final-schema/V38__floor_drawing_scale.sql) 为 map_assets 增加 scale_json。按来源任务和图框同时匹配回填声明单位、布局和已有校准。创建正式底图时冻结同样的快照，后续调整只改变该版本的校准记录与 revision。沿用原底图时保留原比例。手动上传的图片默认无比例。图纸与底图均使用整图百分比坐标，校准不改变点位。

[V37](../backend/src/main/resources/db/final-schema/V37__account_menus.sql) 在 app_user 增加非空 menu_paths。已有 OPERATOR 转为 ADMIN，已有非超级管理员初始获得当前 16 个业务菜单。数据库约束固定 admin 为唯一且启用的 SUPER_ADMIN。新建非超级管理员必须通过用户管理显式分配菜单。

V31 在 dtu_controllers 保存与 register_addresses 同序的 register_positions，历史快照按同一 DTU 的有效资产回填。删除资产后按快照排除对应位置，无法确定已删除位置时等待重新注册。registered_monitor_panels 按 1～panel_count 核对物理位置。有效正数快照只展示本次成员、更新的逐台观测及可信缺报位置，历史资产仍保留。位置重复、越界或未上报时不补离线行。缺报位置仅在历史资产唯一时关联其身份。dtu_monitor_panels 保留 V30 运行证据。

V30 更新 dtu_monitor_panels。panel_count 只用于核对数量，运行缺报允许 1～127 内的唯一地址；该地址条件只存在于 V30 的定义，V31 重定义视图后不再有地址上限，地址范围以协议 v3 的 1～247 为准。存在注册快照时，成员必须出现在最近注册明细中，或有更新的逐台状态。保留 V28 的汇总时效、逐台成功轮询、删除及恢复约束。不修改资产身份和历史报文。

V29 在 dtu_controllers 增加 last_online_at，REGISTER 或在线 STATUS 更新。升级时在线设备取最近心跳与注册时间的较新值，离线设备仅回填有记录的注册时间。registered_monitor_panels 将管理口统一投影为 1，保留历史原值。地址提示已由 DTU-32 取消。

V28 为 dtu_controllers 增加 panel_summary_ms（最近有效在线汇总时间）、panel_deficit_ms（离线数量变化时的观测分界）及 removed_panel_addresses（本次注册中人工删除的地址）。dtu_monitor_panels 在 V27 注册结果上比对逐台通信与 DTU 汇总，panel_asset_ownership 保留 V18 归属约束并使用运行离线结果。人工删除保留 DTU 原始配置数量，下一次 REGISTER 清除删除记录，相应配线架恢复上报也会清除该地址。panel_runtime 和端口实测证据不变。

V27 在 dtu_controllers 保存最近 REGISTER 的 register_expected、register_reported、register_addresses 和 register_sample_ms，分别对应配置数量、原始明细数、接受的地址和报文时间。升级前无快照时沿用原有状态。dtu_monitor_panels 仅供监控使用，V31 起按位置补只读行，已有资产继续使用原主键。后续配线架 STATUS 按采样时间接替注册判断。控制器中断或配置数改变后停用原注册判断。V28 扩展了资产删除可用的运行证据。

本分支从合并后的 V1 起步，V2/V3 为 CAD 与复核保护、V4 为 RFID 核验、V5 为背面样张、V6 为基础资料、V7 为系统配置审计与原 OPERATOR 约束、V8 为 DTU 参数任务、V9 为 SPP 采集事实、V10 为账号角色与 VIEWER、V11 为内置设备样张路径迁移。V12–V15 引入面板与交换机监控，V16 增加逐包 Trap 明细，V17 校正中断时钟。V18 增加资产归属视图和 MAC 位置快照。V19 增加协同诊断。当前规划版本取 `planned_port_links.updated_at`，只读取活动规划。`link_event_correlations` 按规划 ID、版本和来源键去重，保留位置与来源 ID，源记录过期或规划删除后仍保留历史。`link_health_states` 每个规划最多一条，读时校验版本和计算时间。候选端口使用 `nms_switch_ports.id`，不能作为设备端口或物理连接写回。`alerts.parent_alert_id` 记录关联，子告警保留自己的生命周期。

V22 在 ports 增加 purpose_overridden，默认 false，迁移保持既有 port_purpose。型号定义默认用途，交换机实例单独设置后标记为 true，同一型号同步仍保留有效值。恢复默认读取当前关联型号端口的用途并清除标记。更换型号解除旧模板关联时不继承旧覆盖标记，需重新核对。用途与端口接口、SNMP 接口观测、MAC 监控策略各自独立。

V21 为 CLI 增加 protocol 和任务目标端口，旧配置默认为 SSH。只有 Telnet 允许且要求指纹为空。

V20 追加 `nms_switches.last_poll_diagnostic` 和 `switch_traps.port_check_diagnostic`，保存最近整机采集及指定 Trap 端口复查的安全原因。完整采集或 SNMP 目标配置变化时清空整机原因。迁移前的记录保留原状态，诊断为空。

`panel_asset_ownership` 使用同租户、未归档控制器与配线架资产主键。活动关系优先，同一身份优先有地址行。旧 REGISTER 停用的唯一归属在离线且没有后续拓扑变更时可显示为离线。显式迁移、冲突或不唯一的关系不作历史回填。视图供台账及删除校验使用，不改变 panel_runtime、监控、下行和型号批量操作范围。

`nms_mac_events.detail_json` 新增事件时保留交换机名、端口名和可确认的信息点 ID 与编码。旧事件沿配置端口、观测接口、原规划及信息点 ID 查询。缺少端口引用时允许按客户、MAC 及快照 ID 或精确观测时间恢复唯一采样。位置变化事件的规划端口不能替代实际观测端口。

[application.yml](../backend/src/main/resources/application.yml) 启用 Flyway、扫描 `classpath:db/final-schema` 并设置 `baseline-on-migrate: false`。同链只追加迁移。历史 `db/migration` 供追溯，旧链库的接管边界见 [ADR-033](decisions/ADR-033-reset-to-single-final-schema.md)。

<a id="space"></a>
## 空间与安装

| 对象 | 表/身份 | 关系与约束 |
|---|---|---|
| Building | buildings.id；code/name等资料 | 一个楼栋包含多个Floor |
| Floor | floors.id、building_id、floor_no | 没有floors.code；一个楼层包含多个Room及版本化底图 |
| Room | rooms.id、floor_id、code | classification_code 引用房间细分类型，派生 NORMAL/WIRING 与互斥标志；两类都可包含信息点 |
| Cabinet | racks.id、room_id、capacity_u | Cabinet即Rack；专用创建只允许归属配线间；一个房间可有多个机柜 |
| U | 无独立表 | 容量为racks.capacity_u；设备区间为start_u到start_u+u_height−1，专用服务检查连续占位、越界及重叠 |
| MapAsset/Marker | map_assets、floor_plan_markers | 人工底图或CAD_SVG；一个房间至多一个房间类型标记；坐标按百分比保存 |

部分空间外键允许NULL/删除后置空，这是Schema行为；专用业务创建要求已有上级，不能用数据库可空替代业务校验。换/删底图不删除空间和信息点，也不清除人工坐标。

证据：[V1__final_schema.sql](../backend/src/main/resources/db/final-schema/V1__final_schema.sql)、[RoomController.java](../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java)、[MapController.java](../backend/src/main/java/com/smartpatch/panel/controller/MapController.java)、[DevicePlacementService.java](../backend/src/main/java/com/smartpatch/panel/rack/DevicePlacementService.java)。

<a id="device"></a>
## 型号、设备与来源

| 对象 | 配置事实 | 生命周期/关系 |
|---|---|---|
| DeviceBrand | device_brands | 品牌主数据 |
| DeviceModel | device_models | DRAFT→READY；类型、U高度、正背面样张及正面确认端口集合 |
| ModelPort | device_model_ports | 型号端口名称/顺序及像素、百分比、ratio几何；不是现场观测 |
| Device | devices | model_id引用型号，rack_id/start_u/u_height表示安装；profile_status为PENDING_MODEL/READY，与型号状态不同 |
| Port | ports | 设备实例配置端口，通过model_port_id稳定关联型号端口 |

SWITCH、DTU、ELECTRONIC_PATCH_PANEL、CABLE_MANAGER 保留专项处理。DTU 与电子铜缆配线架由 MQTT 建档。两类光纤配线架暂限型号管理。普通配线架使用通用型号流程，须配置 1～256 个端口。普通配线架、交换机、理线架与自定义资产由设备管理维护。自定义类型共用通用处理，支持按类型设置机柜安装、端口配置和管理 IP。理线架为 1U/2U/4U 无端口资产。

`device_models.panel_rear_image_url` 保存可选的背面样张，优先于按类型和高度选择的默认图。1U 理线架、DTU、24 口配线架、24 口交换机以及 2U 48 口交换机各有独立的正背面样张。V11 更新旧内置图片路径，已有上传路径继续生效。背面没有型号端口、端口识别及规划端点。上架设备按 `model_id` 使用同一型号背面。 [V11 样张迁移](../backend/src/main/resources/db/final-schema/V11__rename_default_device_panel_images.sql)

devices.id是内部主键；device_id是最长32字符、区分大小写且全平台唯一的业务标识，手工与MQTT来源、不同客户均不得重复。serial_no等保留列不构成另一套DTU身份。

内置设备类型的型号配置支持 1U/2U/4U，通用型号支持 1–42U。型号高度决定实例占位。`standard_width/standard_height` 为历史布局坐标基准，图片文件和型号端口使用实际像素及比例坐标。上架选择已有且型号完善的未上架资产；“从机柜移除”卸载并清本机柜规划，保留devices/ports。删除手工资产与卸载不同，删除机柜也不自动清设备侧RFID映射。

MQTT协议事实的通用写入已被禁止，遗留HTTP心跳动作返回410；资料维护与设备事实来源的边界见[接口约束](INTERFACES.md#exceptions)。

证据：[DeviceManagementService.java](../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java)、[DeviceModelManagementService.java](../backend/src/main/java/com/smartpatch/panel/service/DeviceModelManagementService.java)、[DevicePortProvisioningService.java](../backend/src/main/java/com/smartpatch/panel/rack/DevicePortProvisioningService.java)、[V1__final_schema.sql](../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

## 基础资料

V6 引入 `device_types`、`port_types`、`info_point_types`、`room_types`，品牌沿用 `device_brands`。资源引用稳定编码。新引用要求启用，已有引用随停用保留，引用约束阻止删除。历史端口接口与用途无法核对时保留原值及 `UNKNOWN`，已有端口、链路与观测身份不变。型号端口和实例端口分别保存物理接口及用途。

信息点用 `service_type` 作为维护及展示分类，[V25](../backend/src/main/resources/db/final-schema/V25__retire_legacy_point_types.sql) 将仅由旧字段引用、符合 V6 自动生成特征的停用用途原值从 `point_type` 归档至 `legacy_point_type` 并清理对应字典项；新登记默认 DATA。房间的机柜资格由细分类型的基础类别派生。CAD 在人工复核时可指定分类，算法仍采用原有识别规则。 [V6 迁移](../backend/src/main/resources/db/final-schema/V6__basic_data.sql)

<a id="edge"></a>
## DTU、PatchPanel与RS485

| 对象 | 当前身份与投影 | 责任边界 |
|---|---|---|
| DTU | dtu_controllers.id；customer_id+code，其中code承接dtu_id；关联devices资产 | 平台保存注册/心跳/在线/指标；正常MQTT路径按复合身份及大小写精确匹配 |
| PatchPanel | dtu_panels.identity_key以DTU数据库主键+RS485 address识别资产并关联devices；nms_patch_panels是NMS投影 | DTU或address变化创建新资产；仅devices.rack_id/start_u变化仍是同一资产。协议panel_id默认PANEL_{dtu_id}_{address}，可由DTU自定义，只用于设备通信，不决定资产身份 |
| RS485节点 | nms_dtu_rs485_nodes及dtu_panels.address/position | 每台 DTU 一个管理口，address为 1～247 的 Modbus 总线地址，position为级联物理顺序，均不是U位；平台只读上报拓扑，不执行串口轮询 |
| DTU指标 | dtu_env_readings、dtu_status_metric_readings | 环境温湿度与CPU/内存/硬件温度分表；无采样时间的环境消息不新增读数 |

同一DTU活动配线架使用组级default_panel_model_id策略，后续新同步设备继承。资产IP是资料，配线架IP不参与MQTT通信；控制DTU关系在dtu_panels，不是devices上的dtu_controller_id列。

证据：[MqttMessageProcessor.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)、[DeviceManagementService.java](../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java)、[NmsTopologyService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsTopologyService.java)。物理协议范围与字段只在[INTERFACES](INTERFACES.md#mqtt)维护。

<a id="ports"></a>
## Switch与端口事实

交换机资产为 `devices`，`nms_switches.device_id` 连接采集目标。`nms_switch_ports` 保存 SNMP 观测接口，`nms_mac_snapshots` 保存观测 MAC。资产的管理 IP、SNMP 版本和团体字分别可空。可采集的目标需同时具备管理 IP、v1/v2c 和团体字。[设备保存与采集契约](INTERFACES.md#switch)

| 标识 | 含义 |
|---|---|
| ports.id | 配置端口主键，规划端点及MAC策略引用此值 |
| ports.port_id | 设备内正整数序号；port_name是可读接口名 |
| ports.model_port_id | 型号端口/几何定义 |
| nms_switch_ports.id | 观测接口主键，可能消失或重建 |
| nms_switch_ports.if_index | SNMP索引，不能推导面板端口号 |

配置端口离线仍存在，采集接口数不是面板端口总数。仅唯一匹配的物理接口可绑定配置端口；逻辑接口、歧义、未知命名保持未绑定，不以IF_INDEX_EXACT补猜。medium_type区分COPPER/FIBER/UNKNOWN，VCT还要求真实CLI接口名和确认物理电口。

电子配线架端口的dtu_port_states与nms_patch_panel_ports保存物理状态、jumper UID、合规状态/告警；这些与规划核验独立。台账保存上报的 16 位 UID（前 4 位 DTU 前缀、后 12 位硬件卡号），期望与实测按后 12 位卡号比对。ALARM不应被解释为精确实际对端，观测UID也不会自动成为期望映射。

证据：[NmsSnmpPollingService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)、[PortOverviewService.java](../backend/src/main/java/com/smartpatch/panel/service/PortOverviewService.java)、[V1__final_schema.sql](../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

<a id="links"></a>
## Link与核验

planned_port_links表示期望关系：port_a_id为交换机ports.id，port_b_id为配线架ports.id。交换机↔配线架规划要求两端均为已确认的 RJ45 铜缆业务口。经配线架的 MANUAL 信息点可空/后补并可移动端点，STATIC 来自严格导入。V21 允许 MANUAL 与 STATIC 的 port_b_id 为空，表示直连。活动直连必须占用一个同楼栋信息点和一个 RJ45 铜缆业务交换机端口。直连无核验记录和配线架对端，link_endpoints 保留交换机侧观测。活动端口占用、资源有效性与位置关系由规划服务和数据库约束检查。

普通架的 port_b_id 仍参与端口独占，两端展示 PASSIVE。已绑定信息点的 MANUAL 或 STATIC 规划可人工确认普通跳线和固定布线。变更信息点、移动端点或移柜清除确认，静态来源保持端点只读。无 planned_link_verifications 任务，RFID 和管理通信不适用。下表核验结论适用于电子架。

static_links/static_link_nodes/static_link_segments保存导入的“交换机—配线架—信息点”基线；planned_link_verifications保存核验状态、原因、证据级别及时间，不是另一套物理跳线表。

| 状态 | 含义 |
|---|---|
| IDLE | 视图端口无活动规划 |
| PENDING | 已请求核验，等待证据 |
| CORRECT | 活动端口唯一、DTU 与面板在线、物理观测新鲜且 CONNECTED，实测与平台期望均为有效 UID 且后 12 位硬件卡号相同（协议 v3 1.2，期望可录为 12 位卡号或 16 位 UID） |
| ERROR | 在线且新鲜的观测明确断开，或有效实测 UID 与有效期望的硬件卡号不同 |
| UNKNOWN | 活动端口归属异常、端口/状态缺失、离线、过期、读数或期望无效，或人工查询超时、缺口、返回旧读数 |

UID 全零无效。快照读卡失败、上报组合冲突或编号重复时，当前物理状态为 UNKNOWN，当前 UID 为空。保留原报文与历史事实，未知采样不自动恢复告警。平台按设备物理观测时间判断新鲜度。原始 ILLEGAL 保留在设备状态中，按 v3 分两种：带 UID 为非法插入，物理已连接并保留卡号；空 UID 为读卡成功的非法拔出，物理断开并作为可信空采样。告警解除仍要求实测卡号等于已应用期望，无卡只在无已应用期望时解除。交换机端按规划展示，SNMP 诊断独立记录唯一绑定端口的管理/链路状态及最近一次已知变化。交换机侧交叉接线仍须现场确认。

期望映射、待交付值和已确认值分开，交付状态为PENDING/PUBLISHED/APPLIED/FAILED；发布不等于APPLIED。SYNC_ALL_MAPPING作用于整个DTU；移除规划可以保留设备侧映射，或先清除并等待成功响应。

单一V1基线不保留无运行权威的actual_port_links、nms_port_relations、nms_terminal_macs及旧关系状态视图/触发器。当前链路只以planned_port_links、static_links和planned_link_verifications表达，不保留另一套推断实际链路。

机柜工作台的前端契约只接受当前设备类别及`planned`链路。数据库LEFT JOIN产生的房间、楼层、楼栋、信息点、DTU和观测字段可显式为`null`；未知设备类别只以`unsupported`显示，不能据此推导平台支持新的资产类别。

证据：[PortTopologyService.java](../backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java)、[PlannedLinkVerificationService.java](../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationService.java)、[NmsMappingSyncService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsMappingSyncService.java)、[V1__final_schema.sql](../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

<a id="point"></a>
## InformationPoint与导入候选

info_points及一对一info_point_profiles为同一信息点台账；code是全局唯一信息点ID（英文字母、数字、短横线），不存在独立信息点名称业务属性。主机名称、IP、MAC、部门、联系人、电话、类型、重要程度可空，位置由已有楼栋/楼层/房间确定。

类型使用DATA/VOICE/ACCESS_CONTROL/SURVEILLANCE/AP/PRINTER/OTHER。登记MAC是人工基线，SNMP不会自动覆盖。底图不是创建台账前提；地图上的信息点标记删除会删除同一台账，不是仅清坐标。二维码详情不等于巡检。

CAD-15 继续使用 V37。cad_import_jobs、cad_import_sheets 和各候选表保留复核记录。每次更新独立写 cad_publish_batches。cad_entity_bindings 中 (job_id, FLOOR, candidate_id) 对应正式 floors.id，是单层已入账的判断依据。未完任务允许已入账层与待复核层共存，已入账层不再计入待新建数量。parseToken区分解析批次，reviewVersion控制复核并发。通过版本、确认、坐标、归属和重复校验的候选可发布为楼层、房间、底图、信息点、授权资产和规划图层。原始坐标、配准后的楼层坐标和展示百分比独立保存。

CAD-20 不新增迁移。cad_parse_runs.snapshot 的 repairSheetId 仅标识内部底图修复。成功后更新 cad_import_sheets.preview_url，原候选身份和复核状态不变。缺失的面积原文可补入 cad_candidate_evidence，不能直接作为台账面积。修复本身不创建发布批次。

CAD-18 沿用 V40。floor_key 保留识别来源，自动点位编号的楼层段随复核目标 proposed_floor_no 校正。已发布层及正式台账编号不回写。发布时未确认的房间和点位计入 PENDING，主动排除的计入 SKIP，两者均不创建正式记录。仅发布底图同样建立楼层绑定，保留既有正式房间和点位。

楼栋 floor_count 是维护楼层数量上限，填写层数不会创建 floors。CAD 发布同样要求“已有楼层数 + 本次新建数”不超过设置；管理员可通过版本校验的专用操作明确调整楼栋层数，发布不再自动扩容。楼层按同楼栋同号、房间按同楼层唯一编号或唯一名称且同类型提供关联建议；歧义与重复保留人工处理。人工批量确认通过 review 直接保存。分级建议须经采纳后保存。正式资源写入仍以发布校验为准。一键确认按证据分层：最高置信度且证据完整的候选为 `HIGH`；置信度较低但符号与编号证据齐全的候选列为“建议确认”，由运维对照原图后接受。文字类疑点、编号冲突和缺编号证据继续人工处理，并带稳定原因码。

`cad_parse_runs` 保存单次执行、顺序、进度与入队快照。`floorNumbers` 记录可选的楼层顺序，临时图框文件不构成台账。V36 在 `cad_floor_candidates` 增加可空的 `reviewed_mapping`，绑定文件名、源楼层、目标楼层号、主图、处理方式及目标 ID。冲突未确认或绑定信息变化时禁止发布。旧数据不回填。房间边界与标签独立，标签坐标不构成信息点。首次识别的无依赖空白面和同名配准重复面以诊断证据保留，默认跳过且可恢复。物理符号实例与逻辑信息点分别保存。同一符号的多个点位只有在属性、标注或已确认的模板提供端口数时才拆分，缺失编号由人工确认。房间子类型映射到现有普通房间/配线间约束。多边形、证据、资产及规划候选保存在对应 CAD 表，发布后的规划几何以图纸版本落入 `cad_floor_plan_features`。

候选身份由任务、类型和 ID 共同确定。房间与信息点可能同号。删除时只清理同类型的 cad_candidate_evidence，房间边界随候选级联删除。原图符号、批次报告和正式对象独立保留，当前候选数量与原始识别统计可不同。批量删除与单项删除共用同一套依赖规则，在一个事务内完成并只递增一次复核版本；无法删除的候选保留并说明原因。“不采用”使用既有的跳过动作，取消确认并随复核保存，可恢复为待复核的新建候选，不删除记录。

CAD 的百分比坐标用于楼层定位。声明单位保留在来源记录，校准后可计算规划长度估算。桥架连通只描述管线走向，业务规划链路需要明确两端端口，并走现有端口规划校验。运行设备身份和物理观测继续使用资产/MQTT/SNMP 的原有入口。楼栋编号规则的 `source_pattern` 仍使用一个 `#` 数字占位符，保存后在明确重新识别时生效。


证据：[InfoPointController.java](../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java)、[CadImportService.java](../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)。表头、DTO和事务结果见[导入契约](INTERFACES.md#import)。

<a id="operations"></a>
## 运维记录

commands/command_logs、查询等待集合和映射目标描述控制生命周期；广播有目标快照与逐DTU响应；OTA最终由目标版本REGISTER确认。协议判据集中在[INTERFACES](INTERFACES.md#mqtt)。

告警事实、合规状态、处置时间线与work_orders分离；通用工单资源只读；告警转工单专用入口按告警行串行化转单，数据库对非空 `work_orders.alert_id` 保证唯一。告警事实与时间线的现行 Schema 在 V1，旧变更记录中的 V11 属于折叠前版本。MAC事件使用规划与登记基线结合真实快照，不等于识别终端设备种类。VCT任务状态与检测结果分离，COMPLETED不代表NORMAL；报表/导出也不构成新的事实源。


## DTU 参数下发任务

`dtu_config_tasks` 记录不可变参数、版本、租户、范围和发起人。目标使用固定的 DTU 主键和业务编码快照。首次广播的多个尝试共享消息标识。v3 起只创建按租户广播的任务，逐台下发和重试不再创建，历史 SELECTED 范围及其独立指令、消息标识保留可查。响应按下发消息、指令类型、设备和租户匹配。

设备状态包括待发送、发布中、等待回包、成功、发布失败、执行失败及未知。任务汇总由固定目标及其尝试证据派生。同一快照的迟到成功可以完成该目标，其他任务的结果独立。原记录和每次尝试均保留。 [V8 迁移](../backend/src/main/resources/db/final-schema/V8__dtu_config_tasks.sql)

### SPP 运维任务与采集事实

- V9 为 `scan_jobs` 增加扫描方式、父任务和未知计数。新增 `scan_job_targets` 保存资产 ID、设备编码、IP 快照、真实开始/结束、MAC 数和脱敏原因。逐台状态为 `PENDING/RUNNING/SUCCESS/FAILED/UNKNOWN`。活动目标对同一资产唯一。成功采集可能返回零条 MAC。旧任务保留原批次及结果，缺少逐台历史时不能推导具体失败资产。
- `nms_switches.last_successful_poll_at` 标识同一次成功采集写入的交换机状态与 MAC 快照，最近尝试继续使用 `last_poll_time`。新版 `nms_mac_snapshots`、`scan_results`、MAC 事件和 VCT 任务保存采集或执行当时确认的 `device_port_id`。旧历史中的空端口身份保留为空。删除关联设备时扫描结果保留其存档字段。
- MAC 策略始终绑定 `ports.id`。分析以有效规划链路、信息点登记 MAC 及采集证据为依据。在线及新鲜成功快照用于判断缺失和恢复；上联多 MAC 保留观测证据，避免普通终端误报。
- VCT 任务独立记录执行状态、稳定目标、CLI 接口与指纹确认信息。断线风险确认随提交校验，工作进程执行前再验证身份。诊断结果及线对内容另行记录。任务曾运行而无法确定最终结果时记为 `UNKNOWN`。

## 设备监控增量迁移

- V12 在 dtu_panels 保存 management_port、confirmed_position、topology_updated_at 和独立的状态样本时间、接收时间、有效心跳及离线起点。dtu_management_ports 只登记实际存在的口。active 关联的确认位置在同一口内唯一。panel_state_changes 保留拓扑和通信变化。DTU-31 起 confirmed_position 仅为历史字段，不再写入或作为位置依据。dtu_panels.position 由 REGISTER 和配线架 STATUS 更新，register_positions 保留注册时的快照，设备和端口沿 panel_asset_ownership.id 读取对应关系行。
- V13 在 nms_switches 分开保存采集周期、连续可达性失败次数、采集状态、下次复查与清单时钟。switch_metrics 保存按交换机及采样时间索引的 JSONB，switch_traps 保存来源、版本、OID、脱敏变量、次数及处理状态。
- V14 增加策略速率基线、重要端口标志、switch_port_samples 性能序列和 switch_port_location 关系视图。switch_delta 遇到运行时间不递增或无法解释的清零返回空。仅高位到低位的边界变化按回绕处理。高速端口缺少可信高容量计数时宁可缺测。
- V16 的 switch_traps.binding_hash 用于去重，switch_trap_packets 以 trap_id 引用汇总，随汇总过期级联删除。每次接收的 header 与有序 bindings 保存在 detail JSONB。旧汇总无明细，无法还原被覆盖或脱敏的值。
- V17 的 panel_runtime 使用会话时区把 last_outage_at 转为时间点再比较协议毫秒值，保留原有五分钟与恢复判定条件。
- V15 允许旧 RS485 投影级联位置为空，增加 DTU 最近中断时钟。panel_runtime 优先判上级不可达，两侧样本超出五分钟、缺报或尚无中断后的新证据均为未知。最后成功时间来自有效 last_poll_time，不能用离线报文时间或当前时间填补。自动发现的身份仍为 DTU 主键与地址，V29 起上架只校验既有关系，不支持通过改绑保留原主键。

## V23 接入设备

[迁移](../backend/src/main/resources/db/final-schema/V23__access.sql) 使用 access_devices 记录身份、设备类型、模式、多个标识及当前人工关系。可关联已有资产，直挂与级联互斥。access_tree 递归关联活动规划。access_sources 存放每台设备的只读来源与最后有效样本，access_jobs 固定受理时来源版本。access_events 保存登记变更和来源观测变化。登记 MAC、规划及 RFID 仍各自独立。LEFT_SOURCE 只表示连续两批有效数据缺少该标识。

## V24 信息点用途与设备

[V24](../backend/src/main/resources/db/final-schema/V24__type_icons_access.sql) 为 info_point_types 和 device_types 增加可空 icon_key。信息点按 service_type 查用途，保留 point_type，颜色沿用 info_point_types.color。实例不存图标。设备分类 category_name 仅保留历史数据与接口兼容，不参与业务判断。supports_access、supports_downstream、supports_management 控制新增登记、下挂、管理关系。既有类型默认保留原能力，内置配线架、理线架默认关闭三项。既有引用仍可展示和解除。

access_assets 只投影资产编码、类型、品牌、型号、IP 和状态等非凭据字段。access_inventory 以 asset_id 引用的资产为准，未绑定时使用轻量资料。登记编码、名称为接入记录标识。mode 保留 V23 角色或旧模式，forwarding_mode 单独表示转发。登记事件在 context.point_id 保存当时目标根点，context.before 记录变更前路径。旧事件仅按已有记录查找，无法确认的级联旧归属不回填。

## 多机柜归属与规划

V32 的管理域主键为 dtu_controllers.id。设备物理位置由 devices.rack_id、start_u 定义，真实控制沿用注册关系及 V18 panel_asset_ownership。控制器与面板可分柜安装。自动关系来自控制器安装 HOST 和实控面板所在柜 PANEL_CONTROL。人工关联 MANUAL 仅供运维组织。dtu_rack_scope 合并同一 DTU、同柜的多种来源，离线不解除，归档退出有效域。未上架不补位置。

dtu_rack_relations 仅保存人工或显式默认配置。每对主键唯一，每柜最多一个显式默认。rack_domains 在无显式默认时取唯一候选，零候选为未关联，多候选待指定。失效默认须清理，不能转为人工关联。移除人工来源时保留自动事实。交换机和直连信息点采用安装柜默认域，经电子架的链路采用面板实际控制者，普通架无控制者。

V33 的 ACTIVE planned_port_links 一行代表一条规划。port_a_id 为交换机端，rack_id 为交换机安装柜兼容锚点。port_b_id 为空表示直连，否则通过端口和设备定位配线架柜。rack_link_locations 提供双端位置。按柜分别计入，合并按 link ID 去重。活动端口、信息点独占，静态来源保留原有编辑限制。有效移柜保留资产、端口与规划 ID，更新版本和锚点。跨柜规划须显式解除后才能卸载或删除关联资产、机柜及上级空间。单柜卸载沿用原清理规则。历史告警保留事发位置。

## 标准 MIB 证据

[V34](../backend/src/main/resources/db/final-schema/V34__mib_evidence.sql) 保留原来所有观测 ID 和扫描字段。switch_metrics.id、switch_id 和 sampled_at 标识设备采样，metrics.coverage 分域保存读到的列及缺失原因。nms_mac_snapshots 追加 network_scope、bridge_port、fdb_id、fdb_status、vlan_candidates 和 mib_context。共享 FDB 保留候选，vlan_id 为空。状态 3 为 learned，状态缺失只作待复核记录，其他状态从终端投影排除，采样诊断最多展示 256 条。历史记录无状态时不补猜。

mib_neighbors 每行引用一个交换机或接入设备，保留三层 ifIndex、IP、MAC、类型、状态、agent 时间和采集时间。mib_endpoint_evidence 按客户、明确网络域、确定 VLAN、MAC 和前后 5 分钟窗口投影最多 64 条来源证据。同一设备未分配客户时只允许同源匹配。IPv6 链路本地地址还须核对来源和接口。当前来源失效后不再提供当前 IP，超过 10 分钟的历史样本按采样窗口追溯。静态或 stale 不能证明在线。不同 MAC 在同域近期使用相同 IP 标为冲突线索。网关接口号不参与物理绑定。

物理链路继续来自 link_endpoints、rack_link_locations、link_health_states。切换规划后旧观测不归属新规划。link_port_observations 允许同轮成功 IF 独立展示，部分 FDB 禁止用作缺失或迁移依据。

## 机柜 RFID 观测与预览

面板 STATUS 的无效轮询时间不能覆盖两张端口状态表的物理状态、UID 和采样时间，也不能解除告警或完成核验。已有观测按原时间过期，真实离线仍显示未知。

PortStatusView.rfid 独立表达实测、期望、待下发、已应用、物理状态、告警、采样和显示原因。未规划插入仍是无规划，显示异常。离线或过期保留证据并显示未知。直接连接的交换机口不推断 RFID。

[V35](../backend/src/main/resources/db/final-schema/V35__rack_mapping_reviews.sql) 新增 rack_mapping_reviews。query_id 关联查询命令及操作人，target_scope 固定面板端口、规划版本和资产归属，review_id 绑定一次性 snapshot，approved_ids、consumed_at、sync_id 关联审批与下发。link_id 为空时覆盖真实 DTU 全部面板。查询发布后五分钟内有效，后续同 DTU 读面板命令或掉线会使其失效。相同物理语义的同值更新允许时间和消息 ID 前进。
