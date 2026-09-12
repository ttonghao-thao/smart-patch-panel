# CURRENT_STATE — 当前系统基线

> 第三阶段交付，待用户确认。快照日期：2026-09-09（Asia/Shanghai）。
> 本地 HEAD：`f8779a648d71729bcb0912f283b622b2bf5239f4`；与已确认的第一、二阶段一致，未查询远端或生产环境。

本文只陈述当前仓库可证实的系统行为、限制及未完成部分。事实顺序为源码/Schema/迁移/接口/运行配置 → 测试 → 经核实的有效设计。**平台实现存在不代表数据库迁移、部署或现场设备已经验收。本文已同步至2026-09-12完成的A、B及D01～D07本地实现。**

依据：[系统盘点](SYSTEM_INVENTORY.md)、[一致性报告](CODE_DOCUMENTATION_CONSISTENCY.md)。两份报告保留原阶段快照；本文件采用第二阶段对第一阶段的细化结论。未来事项单列于[Planned](../../../TASK_BOARD.md)，不作为本文的当前能力。

本阶段工作：复核快照及当前调用链 → 提炼现状与责任边界 → 核对24个主题、28项差异及引用。业务代码、旧文档、Schema、协议和附件均未修改；第四阶段核心文档集尚未重建。

## 1. 项目目标

smart-patch-panel 是面向智能配线架及楼宇布线运维的浏览器平台。它把空间位置、设备型号和实例、配置端口、信息点及规划链路组织为可查询台账，接收 DTU 的配线架 RFID/环境观测，并结合交换机 SNMP 观测进行规划核验、MAC 异常分析和故障处置。

当前业务闭环为：建立空间和型号 → 接入/登记设备 → 上架与信息点登记 → 规划交换机到配线架的端口关系 → 查看现场证据 → 下发受控操作或建立工单 → 查询响应与处理结果。资产管理范围是这些设备和布线资源，不含采购、折旧等财务生命周期。

## 2. 系统边界

| 范围 | 当前责任 |
|---|---|
| 本仓库 | Vue 浏览器应用、Spring Boot 后端、Python CAD 转换器、PostgreSQL 迁移、运行配置、部署脚本与测试 |
| 平台管理 | 楼栋/楼层/房间/机柜、设备/型号/端口、信息点、静态与手工规划、观测和核验、指令/告警/工单、有限报表和邮件通知 |
| DTU与配线架 | 平台通过 MQTT 对接；设备端负责串口轮询、RFID、LED、地址配置及 OTA 安装。本仓库无固件工程，实际硬件行为未验证 |
| 交换机 | 外部 SNMP 与 SSH/CLI 服务；平台有真实采集和 VCT 执行代码，机型/固件兼容范围取决于适配器和现场环境 |
| 当前范围外 | 精确实际跳线对推断、独立巡检、园区 GIS/跨楼光缆、通用 DWG/GeoJSON 管线、桌面客户端、完整企业资产管理 |

产品页面退出不等于底层接口全部消失：通用 phase2/phase3 CRUD、部分 NMS 关联/健康服务仍存在。它们的实际限制在第5、15、23节说明，不能从旧目录名或路由重定向推断代码已删除。

## 3. 总体架构

```mermaid
flowchart LR
    Browser[浏览器 Vue] <--> Proxy[Nginx / 开发代理]
    Proxy <--> Backend[Spring Boot 单体]
    Backend <--> DB[(PostgreSQL)]
    Backend <--> Redis[(Redis 缓存)]
    Backend --> Converter[Python CAD 转换器]
    Backend <--> Files[(本地上传目录)]
    Converter <--> Files
    Backend <--> Broker[MQTT Broker]
    Broker <--> DTU[外部 DTU]
    DTU <--> Panel[RS485 配线架节点]
    Backend <-->|SNMP / SSH| Switch[外部交换机]
```

- 人工资源：页面 → REST → 专用业务服务或通用 CRUD → 数据库。
- 设备观测：Broker → Paho → 独立入站收件箱 → 校验/业务事务 → 台账、端口、指标与事实记录 → 页面读取或实时通知。
- 规划核验：规划端口 + 配线架 RFID + 唯一绑定的交换机 SNMP → 核验证据 → 机柜、信息点和端口视图。
- 控制：业务入口 → 命令准备/记录 → 发布或 SSH 执行 → 匹配响应/状态、错误或超时。通用命令运行存在准备流程缺口，见第7、23节。
- CAD：文件 → 异步解析候选/SVG → 人工复核 → 按保存版本事务发布；转换器不直接写业务数据库。

代码组织：`frontend/src/pages` 为页面，`components` 为视图，`api/types/utils` 为调用及转换；后端 `controller/service/rack/mqtt/security/resource/phase2/nms` 都属于同一个应用；`cad-converter/app.py` 是独立转换入口。`phase2/phase3` 是保留的实现命名，不是独立部署服务。

证据：[index.ts](../../../../frontend/src/router/index.ts)、[pom.xml](../../../../backend/pom.xml)、[MqttInboundMessageService.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttInboundMessageService.java)、[CadImportWorker.java](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)、[docker-compose.yml](../../../../docker-compose.yml)。

## 4. 前端

技术栈为 Vue 3、TypeScript、Vite、Element Plus、Pinia、Vue Router、Axios；ECharts 展示统计，OpenLayers 展示 CAD 静态图，Three.js 提供运营空间视图。Three.js 场景由资源数据构造，不是实测 BIM。

当前侧栏共4组、19个主入口；子模块导航不重复计入主入口：

| 组 | 当前主入口 |
|---|---|
| 工作台 | DTU监控大屏、综合运营大屏 |
| 资源台账 | 楼栋管理、CAD图纸识别、机柜管理、设备管理、端口管理、信息点管理 |
| 运维闭环 | SPP运维、服务中心、报表中心 |
| 系统 | 系统配置、设备品牌、设备型号管理、控制接口测试、固件升级、用户管理、邮件通知、帮助文档 |

Axios 默认访问相对 `/api`，从 localStorage 取 JWT；前端包含角色可见性和重复提交拦截。端口概览使用带认证 SSE 接收失效通知后重读 REST；机柜/告警使用 WebSocket；DTU、CAD、扫描和VCT页面另有轮询。各实时通道的认证覆盖并不相同（第5节）。

页面读模型同时存在 camelCase、snake_case 和渲染层转换，不存在统一共享的前后端生成式契约。TypeScript 构建通过不能验证 Map 返回的实际 JSON；可空字段和遗留视图枚举的差异见第23节。

证据：[package.json](../../../../frontend/package.json)、[AdminLayout.vue](../../../../frontend/src/layout/AdminLayout.vue)、[http.ts](../../../../frontend/src/api/http.ts)、[portOverviewRealtime.ts](../../../../frontend/src/utils/portOverviewRealtime.ts)、[rackWorkbench.ts](../../../../frontend/src/utils/rackWorkbench.ts)。

## 5. 后端

### 5.1 应用与接口

编译目标 Java 17，Spring Boot 3.3.5 单体；持久化同时使用 MyBatis-Plus 和 JdbcTemplate。REST Controller、领域服务、定时任务、有界异步 worker 运行在同一应用中。任务记录持久化不表示 worker 已成为独立服务。

主要 REST 入口族包括：`/api/buildings`、`/api/floors`、`/api/rooms`、`/api/racks`、`/api/devices`、`/api/port-overview`、`/api/info-points`、`/api/cad/imports`、`/api/ops-monitor`、`/api/switches`、`/api/nms-vct`、`/api/service/commands`。导入入口见第20节；保留的 `/api/phase2/{resource}`、`/api/phase3/{resource}` 共用 ResourceRegistry。

MyBatis 分页返回 IPage；通用 CRUD 返回 `records/total/current/size` Map；部分专用接口返回 List 或聚合 Map。协议事实和任务资源在通用CRUD中只读，资源键受phase分组限制，凭据字段不回显；`/api/ports`写方法为`denyAll()`，专用`/api/dtus`创建/修改/删除返回冲突。

### 5.2 Authentication与权限

- Spring Security 无状态 JWT、BCrypt 密码、首次改密控制已实现；用户详情使用默认15秒的进程内缓存，并在用户变更后失效。
- 当前用户管理创建/维护 ADMIN，固定超级管理员为 SUPER_ADMIN；UserPrincipal 为 SUPER_ADMIN 补充 ADMIN/OPERATOR 权限。代码仍有 OPERATOR 兼容判断。
- 除放行项外，请求至少需要登录；大量专用写接口另有 `@PreAuthorize` 角色约束。
- 明确放行的路径为 `/api/auth/login`、`/api/health`、`/api/mobile/**`、`/uploads/**`、`/ws/**`，另放行 OPTIONS 和异步/错误分派。移动端当前实际业务入口是扫码信息点详情。
- WebSocket握手使用登录用户签发的短期一次性票据并建立认证Principal；机柜参数仍在服务端校验。命令、告警和工单动作按角色限制，审计操作人取当前Principal。
- MQTT租户命名空间和活动连接的租户过滤已实现；空间台账和所有REST资源并没有统一的用户租户授权模型。

### 5.3 服务闭环与事务边界

生产指令页只读聚合 MQTT 命令、配置广播、发现响应及交换机操作审计。告警有不可变事实、规则证据和处置时间线，支持转工单；工单提供派发、处理、关闭。SMTP 通知记录成功/失败；邮件是否真实送达没有本轮验收依据。

专用业务中的事务按操作实现：CAD发布为整次数据库事务，Excel为逐行事务；工单状态与日志在同一事务，告警转工单先锁定告警行。旧通用命令run/cancel返回410，生产控制走正式入口。数据库事务不能撤回已发布的MQTT或已执行的SSH操作。报表已区分当前存量和期间事件，汇总、导出和下钻复用筛选集合。

证据：[BaseCrudController.java](../../../../backend/src/main/java/com/smartpatch/panel/common/BaseCrudController.java)、[ResourceRegistry.java](../../../../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java)、[SecurityConfig.java](../../../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)、[CustomUserDetailsService.java](../../../../backend/src/main/java/com/smartpatch/panel/security/CustomUserDetailsService.java)、[UserPrincipal.java](../../../../backend/src/main/java/com/smartpatch/panel/security/UserPrincipal.java)、[ServiceCommandQueryService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/ServiceCommandQueryService.java)、[WorkOrderActionController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java)、[NotificationService.java](../../../../backend/src/main/java/com/smartpatch/panel/phase2/NotificationService.java)；缺口对应一致性报告C03～C08、C11、C22。

## 6. 数据库

唯一运行数据库驱动为 PostgreSQL，Compose版本为16。结构依据为 `backend/src/main/resources/db/final-schema/` 顺序应用后的结果；Flyway `baseline-on-migrate=false`。

| 当前迁移 | 结构含义 |
|---|---|
| V1 | 全新环境基础表、索引、约束、触发器及技术参考数据 |
| V2～V7 | DTU组级型号、状态查询跟踪、手工规划可选信息点、双信号核验、型号配置生命周期、物理/合规和映射交付边界 |
| V8～V11 | 旧扩展模块清理、真实扫描、命令/广播生命周期、SSH VCT、告警事实与时间线 |
| V12～V16 | 标准样张/2U、配置与观测端口边界、新楼栋CAD、理线架、CAD复核证据/版本 |
| V17 | 设备编号与配线架身份、旧关系模型退役、楼栋CAD识别规则 |

`db/migration/V1～V45` 是保留历史目录，不在运行扫描路径。V1之后存在删表与追加列，单看V1不能得到当前Schema。静态盘点得到93个最终表名候选，该数量不是已连接数据库的 introspection 结果。

数据分层为业务配置、设备协议投影、观测/命令/核验证据及导入候选。各对象表在第8～20节说明。V17已删除无当前权威的`actual_port_links`、`nms_port_relations`、`nms_terminal_macs`和旧关系视图/触发器。

初始化保留型号等技术主数据，不创建默认楼栋、机柜、现场设备、信息点或链路。环境中的默认 customer_id 是连接配置，不证明该租户已有真实设备。当前基线以新环境建库为目标，不提供已验证的历史库跨基线升级路径。

证据：[application.yml](../../../../backend/src/main/resources/application.yml)、[V1__final_schema.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)、[V8__p2_menu_cleanup_and_snmp_mac_scan.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)、[V17__confirmed_identity_legacy_cleanup_and_cad_rules.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

## 7. MQTT

### 7.1 连接与接收

Paho MQTT v3客户端始终作为后端组件加载。运行配置来自 `mqtt_client_configs`，同一时刻最多一条启用配置；启动时环境变量同步默认配置，修改可重载连接。首次连接失败有定时重试，已连接后的断线使用自动重连。

绑定 customer_id 时只允许该租户上行；NULL表示当前Broker不限制为单一租户。身份匹配区分大小写，DTU以 `customer_id + dtu_id` 识别。根Topic支持单层和多层，保存时规范尾斜杠并拒绝开头斜杠、空层级和通配符；解析器精确切除完整根前缀后再识别消息结构。

| 消息族 | Topic |
|---|---|
| DTU注册/状态/控制/响应 | `{root}/{customer_id}/dtu/{dtu_id}/{register,status,control,response}` |
| 配线架事件/告警/状态 | `{root}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/{event,alarm,status}` |
| 跳线状态汇总 | `{root}/{customer_id}/jumper/{dtu_id}/status` |
| 环境 | `{root}/{customer_id}/env/{dtu_id}/sensor` |
| 全局广播 | `{root}/broadcast/dtu/{discover,config}` |

花括号中的逗号列表表示多个固定末段，不是实际发布字符串。信封主字段为 `msg_id/timestamp/dtu_id/type/payload`；LWT允许省略msg_id/timestamp。Topic与信封/载荷身份由Validator校验；普通时间戳使用Unix毫秒。

入站先以独立事务保存原始报文和元数据，再执行业务事务。未知DTU的非REGISTER消息等待相同复合身份REGISTER后重放；失败留存原因。默认QoS为1，panel status和env订阅为0，下发retained=false；这是平台订阅/发布行为，不证明设备发布QoS或Broker部署已验收。

### 7.2 控制与完成判据

| 控制类别 | 当前完成路径 |
|---|---|
| READ_PANEL_STATUS | 对应patchpanel status；多面板查询跟踪等待集合 |
| QUERY_JUMPER_STATUS | jumper status |
| QUERY_ENV_SENSOR | env sensor |
| QUERY_DTU_STATUS | dtu status |
| SET_PORT_LED、SYNC_PORT_MAPPING、SYNC_ALL_MAPPING、REBOOT | 匹配的7.11 response；映射另更新交付状态 |
| OTA_UPGRADE | 多阶段response/status跟踪，最终以重启后REGISTER版本确认（第8节） |
| APPLY_DTU_CONFIG | 系统配置可选择一台或多台DTU，逐台走正式命令调度并返回每台发布结果；控制测试入口仍不包含 |

正式调度通过NmsCommandDispatchService进行租户检查、命令记录、状态等待/映射目标准备后发布；response关联租户、DTU、命令和original_msg_id，超时后台收口。旧`POST /api/commands/{id}/run`与`cancel`返回410，不能绕过正式入口。

控制测试支持8种命令，即上表除OTA与APPLY的命令；它调用真实设备接口。发现广播用request ID关联REGISTER，空租户可发现全部租户；配置“全部”要求明确已注册租户并记录目标快照及逐台BROADCAST_CONFIG响应，“指定DTU”校验目标归属后逐台创建APPLY命令。目标数、发布成功、响应与设备实际生效分别判断。

证据：[MqttClientConfigService.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttClientConfigService.java)、[MqttEnvironmentConfigBootstrap.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttEnvironmentConfigBootstrap.java)、[PahoMqttGateway.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/PahoMqttGateway.java)、[MqttProtocolValidator.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)、[MqttInboundMessageService.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttInboundMessageService.java)、[NmsCommandDispatchService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsCommandDispatchService.java)、[MqttStatusCommandTracker.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttStatusCommandTracker.java)、[MqttCommandTimeoutService.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttCommandTimeoutService.java)、[MqttBroadcastService.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java)。协议源与帮助页副本差异见C01/C02，不能任选旧命令表替代上述代码边界。

## 8. DTU

`dtu_controllers`保存DTU协议台账，`code`承接报文dtu_id；`devices`提供同一DTU的资产/位置投影。REGISTER建立或更新DTU及配线架归属；未知设备其他消息的等待机制见第7节。专用管理允许补型号、可选IP和位置，DTU身份不可手工重写，MQTT资产不可从该入口删除；通用CRUD例外见第23节。

在线状态由真实状态/LWT和心跳老化处理；默认180秒心跳超时离线。环境读数存 `dtu_env_readings`，CPU/内存/硬件温度存 `dtu_status_metric_readings`，历史保留7天。无sensor_update_time的环境消息只记日志、不新增读数。监控页自动轮询只读数据库，主动刷新才下发状态和环境查询。

OTA入口解析包含manifest和bin的ZIP，校验大小与MD5/SHA256，文件通过HTTP(S)提供给DTU；页面跟踪最新命令之后的状态。成功response或ota_status=SUCCESS不会单独关闭任务，REGISTER版本等于目标版本才确认最终成功。平台验证URL结构；协议域名白名单和固件下载/写入/回退属于外部设备责任，未被本仓库验证。

证据：[MqttMessageProcessor.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)、[DtuPresenceService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/DtuPresenceService.java)、[OpsMonitorController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/OpsMonitorController.java)、[NmsDtuPortalController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java)、[FirmwareUpgradePage.vue](../../../../frontend/src/pages/FirmwareUpgradePage.vue)。

## 9. 智能配线架

当前配线架类型为 `ELECTRONIC_PATCH_PANEL`。`dtu_panels`保存DTU归属、panel_id、RS485地址/顺序、活动及在线状态，关联统一devices；`nms_patch_panels/nms_patch_panel_ports`为NMS投影，`dtu_port_states`保存端口事实。

物理状态、jumper UID、合规状态、活动告警、规划期望映射、待交付值和DTU已确认值分开。EVENT/STATUS写物理观测，ALARM写合规/告警；较旧载荷不能覆盖较新端口状态。系统不会自动把观测到的UID采用为期望值。

型号由所属DTU的组级策略统一维护，后续新同步配线架可继承。平台接收上报panel_id并持久化，没有设备固件生成逻辑；协议中生成方文字矛盾保留为已知问题。单个逻辑面板协议端口范围为1～24；不能据此声明48芯硬件已验收。

证据：[MqttMessageProcessor.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)、[DeviceManagementService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java)、[NmsMappingSyncService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMappingSyncService.java)、[V7__mqtt_port_state_and_mapping_delivery.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

## 10. 交换机

交换机是管理员手工维护的 `devices` 资产，引用已完善型号，配置SNMP v1/v2c和团体字；IP可作为空资产资料保存，但可采集目标必须有有效连接参数。`nms_switches.device_id`连接资产和采集目标。

前面板配置端口来自型号生成的ports，交换机离线时仍存在；采集接口存nms_switch_ports。发现/轮询和IPv4范围扫描调用真实SNMP采集，不会通过Ping/ARP全网枚举后自动创建设备。扫描仅选择区间内已有且配置完整的活动交换机。

证据：[DeviceController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/DeviceController.java)、[SwitchSnmpBindingService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/SwitchSnmpBindingService.java)、[NmsSwitchPortalController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsSwitchPortalController.java)、[SnmpMacScanService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/SnmpMacScanService.java)。

## 11. 楼栋/楼层/房间

`buildings → floors → rooms`构成空间归属。Floor使用floor_no而不是floor.code；房间normal_room和wiring_room互斥，分别表示普通房间和配线间。专用创建流程校验已有上级归属；部分数据库外键可NULL，这两层限制不能互相替代。

`map_assets`保存楼层底图，`floor_plan_markers`保存房间类型标记；信息点坐标和台账使用同一业务记录（第16节）。人工底图为JPG/JPEG/PNG，CAD发布底图类型为CAD_SVG；标记以百分比坐标定位。同一房间最多一个房间类型标记，可有多个信息点。替换/删除底图保留业务资源及人工坐标。

证据：[BuildingController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/BuildingController.java)、[FloorController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/FloorController.java)、[RoomController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java)、[MapController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/MapController.java)、[V1__final_schema.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

## 12. 机柜/U位

Cabinet对应 `racks`，专用创建入口只允许归属配线间。U不是独立实体表：racks.capacity_u为容量，devices.rack_id/start_u/u_height为安装位置和占位；高度由型号决定，设备占用连续区间并校验越界、重叠。

上架从已有、型号完善且未上架设备中选择；机柜页不在空U位创建设备。设备布局折叠空U，显示机柜展示完整U位；两者保留真实编号，链路规划是第三种操作模式。

“从机柜移除”清除位置及本机柜规划，保留devices/ports与MQTT资产；真正删除手工资产由设备管理承担。删除机柜有影响预览，卸载设备且不自动向DTU清除设备侧映射。控制DTU关系通过dtu_panels维护，不是devices上的dtu_controller_id列。

证据：[RackController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/RackController.java)、[DevicePlacementService.java](../../../../backend/src/main/java/com/smartpatch/panel/rack/DevicePlacementService.java)、[Device.java](../../../../backend/src/main/java/com/smartpatch/panel/model/entity/Device.java)、[RackWorkbench.vue](../../../../frontend/src/components/rack/RackWorkbench.vue)。

## 13. 设备

型号与现场实例分离：device_brands、device_models、device_model_ports是主数据，devices、ports是实例。型号有DRAFT/READY配置生命周期；端口识别先预览再确认保存，布局以图像坐标和比例坐标记录。设备资料状态为PENDING_MODEL/READY，与型号配置状态不同。

| 实例类型 | 专用资产入口来源 | 特征 |
|---|---|---|
| SWITCH | MANUAL | 型号端口、可选IP、必需SNMP版本/团体字 |
| DTU | MQTT | 协议身份与可维护的型号/安装资料分离 |
| ELECTRONIC_PATCH_PANEL | MQTT | DTU归属与组级型号策略 |
| CABLE_MANAGER | MANUAL | 1U/2U、0端口、无IP/SNMP/在线检测，只占位 |

`devices.id`是内部主键；device_id是最长32字符且全局唯一的业务标识。MQTT不能用不同客户、设备类型或来源静默接管已有编号。配线架设备编号由DTU与RS485 address确定；改变任一项创建新资产，只改变机柜/U位不改变资产。型号ID、实例主键、业务ID不能互换。

证据：[DeviceModelManagementService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceModelManagementService.java)、[DevicePortProvisioningService.java](../../../../backend/src/main/java/com/smartpatch/panel/rack/DevicePortProvisioningService.java)、[DeviceManagementService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java)、[V15__cable_manager_device_type.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)；唯一性冲突见C09。

## 14. 端口

`device_model_ports`是型号端口定义，`ports`是配置端口事实。ports.id为数据库主键，port_id为设备内正整数序号，port_name为可读名称，model_port_id关联型号几何。nms_switch_ports.id、if_index是另一类标识，不能用相同数字替代配置端口ID。

SNMP绑定需要可识别的物理接口和唯一匹配；不再使用ifIndex=面板端口号的历史推断，逻辑接口或歧义保持未绑定。MAC策略绑定稳定ports.id。配置缺失不会因收到SNMP接口而自动补造面板端口。

端口概览以配置端口为起点合并位置、规划、RFID、SNMP、核验与精确关联的告警；SSE通知触发重读。LED定位通过真实DTU/配线架归属、在线状态和角色检查后下发四种LED模式，最终结果取匹配response。

证据：[PortOverviewService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/PortOverviewService.java)、[PortOverviewController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewController.java)、[NmsSnmpPollingService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)、[V13__switch_logical_and_observed_port_boundary.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

## 15. 链路

`planned_port_links`只表达交换机配置端口到配线架配置端口的期望关系。端点实际存储为port_a_id（交换机）和port_b_id（配线架），均为ports主键。MANUAL允许暂不关联信息点并可移动到同类型空闲端口；STATIC来自严格导入，业务视图不提供同样的端点拖动/信息点编辑。

`static_links/static_link_nodes/static_link_segments`同时表达导入的“交换机—配线架—信息点”基线；`planned_link_verifications`保存核验证据。创建/移动后PENDING，事务提交后触发SNMP核验；采集失败不撤销已保存的规划。

| 状态 | 当前含义 |
|---|---|
| IDLE | 端口没有活动规划，属于视图空闲状态 |
| PENDING | 规划已经请求核验，正在等待证据 |
| CORRECT | 配线架在线、RFID新鲜CONNECTED且有UID，规划交换机端口唯一绑定且新鲜SNMP operStatus=UP |
| ERROR | 按判定顺序，已取得的有效证据显示配线架物理DISCONNECTED/ILLEGAL或交换机adminStatus=DOWN |
| UNKNOWN | 离线、缺失/过期/未绑定证据、缺UID，或SNMP operStatus=DOWN等不足以确认的情况 |

判断按服务中的条件顺序执行，不能把表内条件当成相互独立的布尔公式。RFID与SNMP新鲜度默认各5分钟。**CORRECT证明两个规划端点分别满足观测条件，不证明它们之间就是同一根跳线；交叉接错可能无法识别。**

映射交付另有PENDING/PUBLISHED/APPLIED/FAILED状态，只有匹配7.11成功响应才写已应用值；SYNC_ALL_MAPPING范围是整个DTU。移除规划可选择先清除映射并等待响应，或明确保留设备侧映射。

V17已删除`actual_port_links`及旧`nms_port_relations`关系分支。当前链路事实只由静态链路、规划链路和规划核验证据表达；系统不把观测推断包装成精确实际跳线。

证据：[PortTopologyService.java](../../../../backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java)、[PlannedLinkVerificationService.java](../../../../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationService.java)、[PlannedLinkVerificationWorker.java](../../../../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationWorker.java)、[NmsMappingSyncService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMappingSyncService.java)、[InfoPointController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java)、[V17迁移](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

## 16. 信息点

`info_points`与一对一`info_point_profiles`组成信息点台账和登记资料。code是全局唯一信息点ID，只允许英文字母、数字和短横线；没有独立“信息点名称”业务属性，主机名称是可选资料。

专用流程要求关联已有楼栋/楼层/房间，IP、MAC、主机名称、部门、联系人、电话、类型及重要程度可空；类型使用DATA/VOICE/ACCESS_CONTROL/SURVEILLANCE/AP/PRINTER/OTHER稳定编码。登记MAC是人工基线，SNMP观测不自动覆盖它。

信息点可由页面、楼层落点、模板或CAD复核发布创建；底图不是创建台账的前提。删除地图上的信息点标记会删除同一台账，不能等同于只清坐标。二维码ZIP与公开移动详情已实现，扫码详情不是巡检流程。详情链路以活动静态基线与规划核验展示，无静态基线时不推测设备端口。

证据：[InfoPointController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java)、[MobileInfoPointController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/MobileInfoPointController.java)、[TemplateExcelImportService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)、[NmsMacMonitoringService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMacMonitoringService.java)。

## 17. RS485级联

平台只通过MQTT读取dtu_panels的address/position/online并投影到 `nms_dtu_rs485_nodes`，提供DTU拓扑查询。address是Modbus节点地址（1～247），position是级联物理顺序（1～128），两者都不是设备机柜U位；平台不运行串口Modbus主站。

设备协议约定9600/8N1，0x03读卡号、0x06写LED、0x40～0x44地址发现/分配/确认，0x0001为LED寄存器，端口n卡号起始地址为0x0002+(n−1)×4。这些是对接的设备侧契约，不是本仓库已实现或已实测的固件能力；实际轮询、CRC、级联数量和距离未知。

证据：[MqttProtocolValidator.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)、[MqttMessageProcessor.java](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)、[NmsTopologyService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsTopologyService.java)；设备侧定义见[核心协议第6章](../../../线架系统功能需求与MQTT协议设计.md#6-dtu-与配线架间协议modbus-rtu)。

## 18. SNMP/SSH

SNMP4J采集明确支持v1/v2c；周期采集默认关闭，可配置启用，默认间隔120秒。手动发现/采集、扫描worker与规划核验使用采集服务。配置端口与观测接口关系见第14节。

MAC分析以活动规划和登记MAC为基线，使用近30分钟真实快照，记录MAC_NEW/CHANGE/MOVED/DRIFT/FLAPPING/OVER_LIMIT/LOST等事件；丢失判定有交换机在线/轮询新鲜度条件，事件有恢复/人工关闭。没有观测不等于没有终端，MAC变化不等于已识别私接路由器种类。

SSH使用SSHJ及固定厂商CLI适配器。密码以部署密钥AES-GCM加密保存，连接校验保存的SHA-256主机指纹；查询不返回密码明文。探测指纹只提供候选值。接口名称经校验后填入固定命令，不接受任意命令；账号必须直接具备所需权限，不自动执行enable提权。执行细节见第19节。

证据：[Snmp4jNmsSwitchCollector.java](../../../../backend/src/main/java/com/smartpatch/panel/service/snmp/Snmp4jNmsSwitchCollector.java)、[NmsSnmpPollingService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)、[NmsMacMonitoringService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMacMonitoringService.java)、[SshjSwitchCliClient.java](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/SshjSwitchCliClient.java)、[VctVendorProfile.java](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/VctVendorProfile.java)。

## 19. VCT

平台有Huawei VRP、H3C Comware、Cisco IOS的固定适配器。请求必须选定已唯一绑定、确认是物理电口且有真实CLI接口名的端口，并明确impactConfirmed；缺少目标、密钥/凭据或指纹等前提时不能作为可执行能力。

手动接口优先接受devicePortId（配置端口），兼容switchPortId（观测接口），不能互换。创建返回202和异步任务；每交换机同一时间最多一个等待/执行任务，worker通过真实SSH执行，持久化状态与原始回显，超时恢复调度处理未完成任务。

任务状态PENDING/RUNNING/COMPLETED/FAILED/UNSUPPORTED与检测结果NORMAL/FAULT/FAILED/UNSUPPORTED/UNKNOWN分开。解析保存线对状态、长度、故障距离和截断原始输出；任务创建成功不等于检测完成，COMPLETED也不等于线缆正常。现场机型适配和检测质量没有本轮实机证明。

证据：[NmsVctController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java)、[NmsVctService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsVctService.java)、[NmsVctWorker.java](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/NmsVctWorker.java)、[VctResultParser.java](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/VctResultParser.java)。

## 20. 数据导入与导出

### 20.1 Excel与报表

| 数据 | 当前格式和处理 |
|---|---|
| 信息点 | XLSX/XLS；15列，Sheet匹配“信息点”，表头定义为INFO_POINT_HEADERS；位置严格校验，业务可选资料允许空 |
| 静态链路 | XLSX/XLS；18列，Sheet匹配“静态链路信息”，STATIC_LINK_HEADERS顺序固定，全部字段必填；同一行维护静态关系和STATIC规划 |
| 预校验/提交 | validate返回importId及行结果；commit按有效行独立事务提交，整批可部分成功；预览在进程内ConcurrentHashMap中，重启丢失且实例间不共享 |
| 导出 | 信息点导出与15列模板兼容；业务页面提供静态链路、指令、二维码及报表导出；报表导出与页面汇总使用相同筛选 |

现行模板从 `/api/information-points/import/template` 和 `/api/rack/static-links/import/template` 获取，validate/commit同前缀；完整列名以服务常量为准。预览仅在当前Backend进程有效，重启或切换实例后需重新上传校验，已提交数据不受影响。docs中的旧附件适用范围见[历史导入样例](../../../LEGACY_IMPORT_SAMPLES.md)。

报表中信息点、部门、配线架端口、静态链路、资产和设备表示当前存量，不接受日期筛选；命令按created_at、端口告警按first_seen_at筛选期间事件，结束日包含全天。配线架端口报表只统计ELECTRONIC_PATCH_PANEL配置端口，端口告警只统计PATCH_PANEL_PORT/DEVICE_PORT来源。当前状态不能解释为历史时点快照。

证据：[TemplateExcelImportService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)、[TemplateImportController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/TemplateImportController.java)、[ImportExportController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java)、[ReportController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)。

### 20.2 CAD与cad-converter

已有楼栋 + ASCII DXF → 保存原文件/SHA-256 → 领取parseToken异步解析 → 生成图纸/楼层/房间/点位候选与SVG → 管理员保存复核 → 指定reviewVersion发布。当前不处理DWG、二进制DXF或通用GIS导入，配置开关不等于解析器实现。

转换器是Python标准库程序，容器使用Python3.12。它递归展开块，保留来源路径及原始坐标，识别图框/标题/部分实体，按图纸输出SVG；独立文字不因距离接近就自动认定符号/房间。confidence是规则分值。复杂填充、样条等不是完整CAD渲染覆盖。

后端保有权限、任务状态、审计、候选与发布事务。当前能力包括人工图框、三点仿射配准、图上位置调整、补录、显式重复合并、确认和版本冲突检查；未确认、主图不一致、位置或房间归属冲突会阻止发布。未发布复核任务可在明确警告后按楼栋当前规则重新识别；已发布任务不能重解析，过期parseToken不能覆盖新结果。

解析有UPLOADED/PARSING/NEEDS_REVIEW/READY_TO_PUBLISH/FAILED等状态，发布成功为PUBLISHED；复核和候选保存在cad_import_jobs、cad_import_sheets及cad_*_candidates，来源关系在cad_publish_batches/cad_entity_bindings。发布一次事务创建或关联楼层/房间/底图/信息点，不创建楼栋，不静默覆盖已有人工资源/坐标；失败数据库回滚不代表磁盘原文件和预览文件消失。

本地默认embedded子进程；Compose通过HTTP POST `/convert/building-dxf`传sourcePath/outputDir/regions/recognitionRules，后端和转换器共享同一路径。参数JSON必须带Content-Length，不重复发送DXF文件体。重试UI有loading、立即刷新及轮询，失败保留进度与业务错误。输入单位未知仍可用于图内相对定位；管理员可维护楼栋级`#`数字占位识别规则，并明确触发未发布任务重新识别。

证据：[CadImportController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java)、[CadRecognitionRuleController.java](../../../../backend/src/main/java/com/smartpatch/panel/controller/CadRecognitionRuleController.java)、[CadImportService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)、[CadImportWorker.java](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)、[app.py](../../../../cad-converter/app.py)、[CadImportPage.vue](../../../../frontend/src/pages/CadImportPage.vue)、[V17迁移](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)。

## 21. 部署与配置

### 21.1 当前交付结构

Compose定义PostgreSQL16、Redis7、可选Mosquitto2、Backend、cad-converter、Frontend/Nginx共6项服务。Mosquitto受mqtt-broker profile控制；用外部Broker时需显式配置连接地址。文件存储使用共享本地目录，未使用的MinIO服务、依赖与实现已清理，历史实现仅保存在archive证据中。

浏览器默认访问宿主8088，Nginx转发/api、/uploads和/ws，SSE单独关闭缓冲；后端容器8080，转换器内部8090且无宿主端口映射。PostgreSQL/Redis等宿主端口也在Compose中映射，不能把此配置称作全部依赖仅内网可见。

本地开发Vite为5173，代理到localhost:8080；CAD embedded调用python3和配置的脚本路径。版本化构建/打包/重部署脚本存在，当前原生Windows生产安装、服务启停及恢复交付链尚不完整。仓库交付结构不等于本机或线上正运行这些服务。

### 21.2 实际配置来源与限制

| 配置/边界 | 仓库默认与含义 |
|---|---|
| SPRING_DATASOURCE_* / SPRING_REDIS_* | 本地配置指向localhost，Compose使用服务名；Redis用于Spring缓存，用户详情缓存另在进程内 |
| JWT_SECRET / 初始化管理员 | JWT密钥空或少于32字节时拒绝初始化；Compose有开发默认值，环境必须与实际部署核对。首次改密默认启用 |
| APP_MQTT_* | 环境启动同步数据库默认连接；同时只启用一条配置；默认customer_id与空租户含义见第7节 |
| APP_NMS_SNMP_ENABLED | 默认false，周期采集不会仅因服务存在就自动启用 |
| APP_NMS_VCT_CREDENTIAL_KEY | 默认空，VCT凭据加密/执行依赖部署密钥 |
| APP_UPLOAD_DIR | 实际本地文件根目录，Compose Backend/转换器共享卷；并非MinIO bucket |
| 普通上传/CAD | 普通上传默认20 MiB；CAD文件256 MiB；Spring单文件256MB/请求260MB，Nginx请求260m，最终由各层共同限制 |
| CAD内部调用 | JSON参数65536字节上限；转换600秒、结果32 MiB上限、HTTP并发槽2；这些不同于DXF文件大小限制 |
| CAD进程/容器 | 后端embedded依赖python3；HTTP模式依赖共享路径；转换器容器默认2GiB/2CPU |
| 新鲜度 | 核验RFID、核验SNMP、端口概览SNMP默认各5分钟，分别配置 |
| 日志/时间 | 业务包默认DEBUG，包含MQTT完整JSON；Compose可用BACKEND_LOG_LEVEL调整；时区默认Asia/Shanghai，协议timestamp仍Unix毫秒 |

没有读取真实.env、密钥、数据库数据或线上环境变量。本表是源码和版本化运行配置的默认行为，不声称是已部署生效值。新建环境的迁移依据见第6节；备份恢复、服务重启和跨主机浏览器验收未完成。

证据：[application.yml](../../../../backend/src/main/resources/application.yml)、[docker-compose.yml](../../../../docker-compose.yml)、[nginx.conf](../../../../frontend/nginx.conf)、[vite.config.ts](../../../../frontend/vite.config.ts)、[JwtService.java](../../../../backend/src/main/java/com/smartpatch/panel/security/JwtService.java)、[LocalStorageService.java](../../../../backend/src/main/java/com/smartpatch/panel/service/impl/LocalStorageService.java)、[MinioStorageService.java](../../baseline-2026-09-09/sources/MinioStorageService.previous.java)、[package-deployment.sh](../../../../scripts/package-deployment.sh)、[build-and-redeploy.sh](../../../../scripts/build-and-redeploy.sh)。

## 22. 测试与验证

当前测试代码包含后端JUnit/Mockito、MockMvc/安全与Schema文本测试，前端Vitest，vue-tsc/Vite构建，转换器unittest。CI运行治理脚本、Java17后端测试、Node24前端测试与构建以及converter unittest；迁移治理检查指向运行中的final-schema目录。

| 已记录检查 | 结果 | 本阶段是否重跑 |
|---|---|---|
| 当前backend `mvn -q test` | 451测试，0失败/错误/跳过 | 是 |
| 当前frontend `npm test -- --run` | 20文件、142测试通过 | 是 |
| 当前frontend `npm run build` | 类型/构建通过，有大chunk警告，单JS约3.41MB | 是 |
| 当前converter unittest | 14测试通过 | 是 |
| MQTT根Topic单元回归 | 单层/多层完整主题可解析；相似前缀、空层级及通配符被拒绝；未连接Broker | 是 |
| 第三阶段文档校验 | 核对24主题、C01～C28覆盖、证据路径与内部锚点、文件范围和冻结报告指纹 | 本阶段执行 |

历史阶段测试数只反映当时基线；本节当前数字取2026-09-12本地重跑结果。

**尚无本轮真实PostgreSQL/Flyway、后端整栈启动、浏览器E2E、Docker、SMTP、Broker故障恢复、DTU/配线架或交换机SNMP/SSH/VCT验收。**自动化成功不能替代这些结果；数据库约束及事务描述来自代码和迁移静态检查。

证据：[ci.yml](../../../../.github/workflows/ci.yml)、[package.json](../../../../frontend/package.json)、[test_app.py](../../../../cad-converter/test_app.py)、[第一阶段验证](SYSTEM_INVENTORY.md#6-本轮验证)、[第二阶段验证](CODE_DOCUMENTATION_CONSISTENCY.md#10-验证记录与仍未解决的取证边界)。

## 23. 当前已知问题

下列问题保持未修复或未裁决；优先级沿用第二阶段的处理排序，不表示已发生事故。来源及逐项代码证据集中在[一致性报告](CODE_DOCUMENTATION_CONSISTENCY.md)，本文只说明对当前基线的影响。

| 差异ID | 当前限制/影响 |
|---|---|
| C01～C08 | 已修复：协议副本、选择DTU下发、兼容命令旁路、通用资源写边界、凭据脱敏、WebSocket认证、角色/审计和工单事务已收敛 |
| C09～C11 | 已修复/确认：设备ID全局唯一；配线架DTU/address变化为新资产；系统由一个运维团队集中管理 |
| C12、C13 | C12已修复；C13历史迁移/README适用范围仍待维护，运行只使用V1～V17 final-schema |
| C14、C15、C17 | 旧功能/API/ADR状态仍混入已退役行为，不能用作当前能力承诺 |
| C16 | 已修复：V17删除旧关系和推断实际链路表，Java消费者与定时计算已移除 |
| C18、C19 | 旧XLS/XLSX附件不是当前导入格式 |
| C20、C21 | 已修复：相对定位边界明确；楼栋识别规则维护、传递和显式重新识别已实现 |
| C22～C24 | 已修复：报表口径/筛选/统计范围统一；TS null由消费点处理；退役设备和actual/dynamic类型已清理 |
| C25 | 已确认方案1：Excel预览仅进程内保存，重启/切换实例后明确要求重新校验 |
| C26 | 已修复：配置和解析支持多层根Topic并拒绝歧义输入 |
| C27 | 已修复：CI与源码变更记录检查覆盖cad-converter |
| C28 | 历史功能工作簿不是实现或有效计划清单，逐行覆盖判定保留在第二阶段附件对照 |

此外，构建大chunk警告及第22节实环境证据缺口仍存在。D01～D10均已裁决；当前没有基线待裁决项。

## 24. 未完成能力

本节仅描述已存在部分代码的缺口与证据不足，不安排未来开发。

| 能力边界 | 当前已存在 | 未完成/尚无法证明 |
|---|---|---|
| DTU配置 | 单台/多台正式APPLY及租户全部广播 | Broker、真实DTU响应与参数实际生效未验收 |
| 完整接口约束 | 通用资源只读边界、凭据脱敏、角色审计、WebSocket票据 | 真实浏览器角色矩阵、代理握手及多实例票据方案未验收 |
| CAD单位与符号规则 | 相对定位说明、楼栋规则CRUD、转换器传递、明确重新识别 | 真实项目DXF识别效果未验收；不支持一符号多点和真实尺度标定 |
| 配置到设备执行 | MQTT命令记录/匹配响应、SSH VCT worker、协议定义 | 外部固件实现、48芯硬件、OTA回退、全部交换机机型和真实故障恢复未验证 |
| 部署可靠性 | Compose、健康检查、持久化目录、构建与打包脚本 | 实际迁移、备份恢复、整栈重启/远端浏览器及现场验收未完成 |
| 报表/导入/MQTT根 | 当前存量/期间事件报表、进程内Excel预览、多层根Topic | 真实PostgreSQL报表数据、重启交互及Broker多层根尚未验收；不提供历史时点快照或预览持久化 |

不把仅在历史工作簿出现的SNMPv3、LLDP全覆盖、国产数据库适配、软件授权等自动标成NEXT；它们的实现/有效需求证据见C28。明确预留或另有设计的未来事项只进入[Planned](../../../TASK_BOARD.md)。

---

本文随已确认实现同步；旧文档和附件仍保留，默认开发入口以AGENTS及核心文档为准。
