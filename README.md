# smart-patch-panel

`smart-patch-panel` 是一个面向智能电子配线架、DTU、交换机、机柜、楼层弱电资源和 NMS 运维闭环的前后端分离系统。系统以 PostgreSQL 持久化业务主数据，以 MQTT 对接现场 DTU 和配线架状态，以 Web 工作台完成资源台账、链路追踪、端口状态、告警、工单、报表和可视化运维。

核心协议与行为约束以 `docs/线架系统功能需求与MQTT协议设计.md` 为准。README 只描述当前工程实现和使用方式。

跨设备继续开发时，以 [项目核心文档](docs/PROJECT_CORE.md) 为入口，并依次核对 `AGENTS.md`、`docs/DECISIONS.md` 和 `docs/TASK_BOARD.md` 后再进入相应模块。

## 项目资料与协作入口

- [功能说明索引](docs/FEATURES.md)：当前系统行为和模块边界。
- [变更记录](docs/changes/README.md)：每次需求、修复及反复修改原因。
- [架构决策记录](docs/decisions/README.md)：长期产品、架构和协作决定。
- [回归清单](docs/regression/README.md)：高风险业务链路的发布前验收。
- [参与开发](CONTRIBUTING.md)：多人、多终端、分支、提交、Pull Request、迁移和交接规范。

多人或多终端并行修改时必须使用独立分支和 Pull Request；仅在确认同一时间只有一个终端修改主线时才可直接修改 `main`。开始工作前执行 `git pull --ff-only`，结束或换终端前提交并推送全部预期改动。

## 技术栈

- 前端：Vue 3、TypeScript、Vite、Element Plus、Pinia、Vue Router
- 可视化：ECharts、Three.js、OpenLayers
- 后端：Spring Boot 3、Java 17、MyBatis-Plus、Spring Security、JWT、Flyway
- 数据：PostgreSQL、Redis、Spring Cache
- 通信：MQTT over TCP/IP，默认集成 Mosquitto Broker
- 文件与导入：本地上传、MinIO 配置预留、CSV / XLSX 导入导出、整栋多层 DXF 候选识别与 SVG 转换
- 部署：Docker Compose、Nginx、后端非 root 运行

## 已实现功能

### 账号、安全与系统配置

- 登录认证、JWT 鉴权、当前用户查询、首次登录强制改密。
- 固定超级管理员为 `admin`，由其新建、编辑、启停和删除普通管理员；新建或重置密码后首次登录必须修改初始密码。
- JWT 请求使用默认 15 秒的短时用户详情缓存，减少轮询页面的重复用户查询；用户编辑、启停、重置密码、删除和本人改密成功后立即清除对应缓存，TTL 可通过 `APP_SECURITY_USER_CACHE_TTL` 调整。
- CORS 白名单、上传文件类型与大小限制、健康检查接口。
- 系统配置页维护 Broker URI、MQTT 客户端 ID、用户、密码、根 Topic、选填的租户 ID 和启用状态，展示真实联通状态并提供“测试”；客户端 ID 唯一且不可编辑，密码不回传明文，编辑已有密码时显示固定掩码 `********` 且不修改会保留原值，空租户表示连接不绑定单一租户。
- 后端启动时将 `APP_MQTT_*` 同步到默认数据库配置，门户编辑后重载运行连接；租户类型由数据库内部自动维护，不在门户展示。
- 【系统】菜单固定展示系统配置、设备品牌、设备型号管理、控制接口测试、固件升级、用户管理、邮件通知和帮助文档；原设备端口管理路由统一跳转到设备型号管理，帮助文档只读展示完整 MQTT 协议与接口定义。
- 后台侧栏固定为 4 个业务分组、19 个主入口；【运维闭环】下包含【SPP 运维】【服务中心】【报表中心】。服务中心依次提供【指令管理】【告警管理】【工单管理】；指令管理只读查询真实 DTU/交换机操作，控制接口测试中的“测试指令记录”仍只用于协议联调。SPP 运维保留交换机运维、真实 SNMP MAC 扫描、MAC 监控和 VCT；运维健康不再作为产品页面。链路工作台、独立空间可视化、巡检、智能分析、系统集成、核心闭环、高级台账和遗留批量运维已下线；机柜规划链路、18 列静态导入、楼栋底图定位、告警工单和报表继续保留，历史 URL 重定向正式入口。
- 【系统 > 控制接口测试】提供 7.10 下行控制指令的运维测试入口，支持除 `OTA_UPGRADE` 外的八种命令；DTU、配线架和端口全部读取真实数据库关系，后端再次校验归属并保留命令号与操作审计。
- 【资源台账 > 机柜管理 > 规划链路】提供生产期望映射入口：管理员可把当前 RFID UID 同步为单端口期望值、清除期望映射，或按 DTU 全量同步；全量下发前预检该 DTU 全部配线架端口、空期望值清除范围和当前机柜外端口，页面以 7.11 response 闭环显示 `PENDING/PUBLISHED/APPLIED/FAILED`。控制接口测试菜单继续保留，仅承担协议联调。

### 楼栋、楼层、房间与信息点

- 楼栋工作台统一维护楼栋、楼层、房间、户型图和标记。
- 楼层支持非 0 整数楼层号，房间支持普通房间、配线间或两者兼具。
- 楼层户型图支持 JPG/JPEG/PNG 人工上传；【CAD图纸识别】支持选择已有楼栋后上传整栋多层 ASCII DXF，复核楼层、房间和点位候选后一次发布版本化 SVG 底图。
- CAD 任务查看对已登录用户开放，上传、重新解析、复核和发布只允许 `SUPER_ADMIN/ADMIN`；上传和解析不会直接修改楼栋资源，未关联房间、重复楼层号或重复信息点ID会阻止发布。
- CAD 原始点位ID作为来源证据保留，系统信息点ID增加楼栋、楼层和类型前缀；已有房间、信息点和人工坐标不被静默覆盖。当前不支持 DWG 或二进制 DXF。
- 户型图标记支持信息点、普通房间、配线间，标记可持久化、删除和双击跳转；信息点在地图和图例中统一使用蓝色定位图标。
- 信息点支持台账、二维码、房间聚合详情、扫码移动端详情和扫码巡检；“模板”“导出”“导入”统一使用同一份 15 列 XLSX 字段定义，导出的信息点数据可直接重新导入预校验。
- 信息点详情弹窗展示信息点上联配线架端口、配线架到交换机端口的逻辑关系；没有数据库关系时保持配线架和交换机描述为空，不展示 DTU 图示。

### 设备型号、端口识别与前面板

- 【设备型号管理】在同一页面维护唯一设备型号、设备类型、品牌、端口数量、样张、U 高度和型号端口；设备名称不属于型号属性。新型号先进入待配置状态；理线架无需端口识别，选择或上传样张、保存空端口列表即可完成。其他设备新增时端口数量仅为识别前预设；识别只生成预览，最终保存以已确认端口数量更新型号后才可用于设备。
- 端口识别继续支持上传目录样张和内置样张的 JSON 识别链路，避免代理环境重复提交 multipart；检测覆盖面板有效全宽，保留左侧首端口及右侧 Console、RS485、SFP/SFP+ 完整热区。识别数量不受新增型号端口预设限制，可双击图片端口或表格名称编辑、调整类型与坐标，再执行“保存并完成型号”。
- 内置DTU 1U、电子配线架1U、交换机1U、`SW-2U` 交换机2U及 `CABLE-1U` 理线架1U五个默认型号，默认型号不可删除。
- 当前产品只允许1U/2U；设备模板 `rackFrontImageUrl` 标准宽度为1000像素，高度为 `120×u_height`。上传图片由后端强制拉伸为1U `1000×120`或2U `1000×240`，2U设备连续占用两个U位；数据库保留未来更高U位能力。
- 端口坐标使用 `xRatio`、`yRatio`、`widthRatio`、`heightRatio`，取值范围 `0~1`。
- 端口识别页按型号标准画布编辑并保存端口热区，图片和 overlay 同步缩放，不使用固定像素复用到机柜页面。
- 机柜页面按设备模板的 U 高度展示设备，端口 overlay 在设备图片容器内使用比例坐标渲染。
- 【资源台账 > 端口管理】使用固定高度主从视图：左侧可搜索、分类和滚动选择具体配线架/交换机，右侧只展示当前设备端口；DTU/Panel/端口和规划核验变化通过登录态 SSE 通知页面重新读取 REST 快照，无需手动刷新。

理线架使用 `CABLE_MANAGER` 类型，仅用于机柜占位，型号端口数固定为0，不参与MQTT/SNMP/链路。内置1U样张 `/device-panels/CABLE-1U.png` 为1000×120，2U理线架需上传对应样张。部署时由Flyway执行 `V15__cable_manager_device_type.sql`，只新增型号，不创建业务资产。

### DTU 固件升级

- 【系统 > 固件升级】提供独立 OTA 工作台，DTU ID 与 `customer_id` 直接复用【工作台 > DTU监控大屏】的 `/api/ops-monitor/dtus` 数据源。
- 页面支持上传含 `manifest.yml/.yaml` 与 `.bin` 的 ZIP 固件包，由后端校验文件大小和 MD5/SHA256 checksum，并生成 DTU 可访问的 HTTP/HTTPS 下载地址。
- 支持当前/目标双版本、状态统计筛选、单台/批量 `OTA_UPGRADE`、强制升级、命令号、进度、最近响应以及 `1021~1025` 错误码展示。
- 升级状态每 5 秒刷新；指令下发成功只表示任务已发送，最终成功以 status/response 及重启后的 register 新版本为准。

### 机柜可视化与链路状态

- 系统不创建默认 DTU、配线架、交换机、机柜、上架设备或信息点；这些业务台账初始均可为空，必须由用户操作或真实 MQTT REGISTER 按现场实际资源创建。内置设备型号模板属于主数据，不属于默认设备资产。
- 机柜支持 42U、37U 和自定义容量。
- 机柜可视化工作台使用动态左右布局，左侧为机柜主视图，右侧为设备详情。
- 标准 1U 设备前面板按当前视图比例展示；紧凑、标准和放大模式同步调整 U 位高度和宽度，页面不显示内部像素换算提示。
- 【设备管理】允许手工新增交换机和理线架；DTU和配线架由 MQTT 同步后补齐同类型型号。页面提供 DTU→配线架关系和按机柜位置两种视图；同一 DTU 的活动配线架由组级策略统一型号，批量更新后续 MQTT 新配线架自动继承，配线架不允许逐台改型号。DTU、配线架、交换机 IP 均为选填资产资料，配线架 IP 不参与 MQTT 通信。点击机柜空闲 U 位只选择已有且尚未上架的设备，并按型号高度连续占位，冲突时提示具体 U 位。
- 设备实例端口稳定关联型号端口；设备前面板、端口状态、端口点击区域和链路线使用型号坐标及同一当前 DOM 几何重新计算，窗口缩放、浏览器缩放、滚动和 U 位高度切换后端口不偏移或错标。
- 设备实例端口以设备内唯一正整数端口ID表示识别出的端口序号，以端口名称表示 `GE 0/0/5`、`GE5`、`P21` 等可读标识；数据库主键不作为页面或导入标识。
- 规划链路只允许交换机端口连接配线架端口；`MANUAL` 信息点可选并支持后补，`STATIC` 继续使用唯一 18 列全字段必填 XLSX。机柜内可从任一侧空闲端口快速创建，静态/手动规划统一以图片上层蓝线清晰连接端口；仅手动规划可拖动任一端到同类型空闲端口，静态规划只读。楼栋信息点详情以静态链路为基线，只有实际端口对完全匹配时显示绿色。
- 机柜工作台默认使用标准比例和“设备布局”，仅展示已上架设备及其真实 U 位编号；可切换“显示机柜”查看完整 U 位立面并从空 U 位上架设备，或进入链路规划。设备布局和显示机柜均允许管理员从“当前对象”编辑或移除选中设备；链路显示只保留全部/隐藏，当前链路仍支持高亮聚焦。端口状态、选择上下文和 WebSocket 增量推送保持实时更新。
- 端口链路状态包含 `IDLE`、`CORRECT`、`ERROR`、`UNKNOWN`。
- 支持房间 3D 机柜视图、机柜状态颜色、告警闪烁、点击详情和双击进入 2D 机柜页。

### NMS、DTU 与智能跳线

- 标准 NMS 数据模型覆盖客户、交换机、交换机端口、电子配线架、配线架端口、DTU RS-485 节点、端口关联、终端 MAC、MAC 事件、MIB 模板和 VCT 记录。
- DTU 控制器管理支持 `customer_id`、在线状态、心跳、RS-485 状态、机柜位置、U 位、环境读数、寄存器、状态记录和 RS-485 链路。
- MQTT 上行消息同步写入 DTU 表、NMS 配线架表、NMS 配线架端口表、RS-485 节点表、环境读数、命令日志和告警。
- Backend 业务代码默认 DEBUG，MQTT 主动发布与被动接收会记录 Topic、QoS、状态、消息大小和完整 JSON，处理完成后记录协议 `msgId`、类型和重复状态；第三方框架保持 INFO。
- DTU监控大屏顶部“刷新”仅向当前选中 DTU 下发 `QUERY_DTU_STATUS` 与 `QUERY_ENV_SENSOR`；旁边的“DTU发现”按当前启用的 `customer_id` 发布 `broadcast/dtu/discover`，并在发现响应窗口后自动刷新设备列表。
- DTU监控大屏每 5 秒读取一次当前 DTU 最新快照，每 60 秒读取一次历史趋势；切换 DTU、切换趋势范围和主动刷新等待上报后会立即读取对应数据，自动轮询本身不向 DTU 下发命令。
- DTU监控大屏只展示 MQTT 同步设备，不提供新增、编辑、删除、名称和数据来源；型号、可选 IP 与安装位置在【设备管理】维护。心跳180秒超时自动离线，运行时间按毫秒时长显示到秒，趋势提供固定分钟/小时桶。
- NMS 核心页支持 SNMP 全量采集、单交换机采集、关联分析、DTU 发现、DTU 配置广播、RS-485 拓扑和端口关联状态聚合。
- 端口关联导入通过信息点ID、配线架设备ID/端口ID、交换机设备ID/端口ID/端口名称建立静态关系；三段楼栋、楼层、房间和房间类型严格匹配已有位置。
- 智能跳线支持连接、断开、移动、非法连接、非法断开、静态/动态链路对比、告警和待核查指令。

### SNMP、MAC 与 VCT

- SNMP 配置管理和真实 SNMP 采集，支持交换机系统信息、端口状态、速率和 MAC 表快照。
- MAC 监控支持新增、丢失、漂移、变化、超限和震荡分析。
- VCT 通过受控 SSH CLI 适配器执行真实检测，首批支持 Huawei VRP、H3C Comware 和 Cisco IOS；交换机密码 AES-256-GCM 加密、主机 SHA-256 指纹固定校验，任务异步串行并展示四线对、长度、故障距离和原始回显。检测可能造成目标电口短暂掉线，执行前必须确认维护窗口。
- NMS 审计记录运维动作。

### CAD 与大屏

- 独立 `cad-converter` 服务递归展开 DXF 块参照，识别图框、图签、楼层、专业图、房间文字和信息点文字，并生成 SVG 预览；Spring Backend 独占任务状态、权限、审计和业务发布。
- CAD 识别页使用 OpenLayers 静态投影查看 SVG，支持缩放和平移；发布后楼栋管理可直接选择 `[CAD]` 底图并按 50%～400% 缩放。
- CAD P0/P1 升级需同时部署前后端和转换器，并执行 final-schema V16。复核及发布新增版本校验，原待发布任务需重新确认位置及房间。操作说明见 [CAD 图纸识别](docs/features/cad-building-import.md)。转换器容器默认限制 2 GiB 内存、2 CPU，可通过 `CAD_CONVERTER_MEMORY_LIMIT` / `CAD_CONVERTER_CPUS` 调整；实际大文件上限需按部署资源验收。
- 历史园区 GIS、光缆和通用 CAD/GeoJSON 模块继续保持下线，本次只恢复与楼栋资源直接相关的多层 DXF 识别。
- 【工作台】只保留 DTU监控大屏和综合运营大屏，首页工作台菜单、路由和页面已删除；所有二级页面顶部只展示当前二级菜单名。
- 综合运营大屏 `/screen` 采用左右指标面板与中部 Three.js 立体楼栋布局；资产概览展示楼栋、楼层、房间、机柜、DTU、交换机、配线架、信息点，三类设备数量来自统一设备资产，DTU 在线状态与监控大屏使用同一未归档数据范围；支持切换楼栋、选择楼层/机柜、双击进入机柜工作台，并展示端口、信息点、实时告警及链路/MAC/设备事件。

### 报表、工单、巡检与集成

- 机柜管理提供唯一的静态链路模板、预校验和提交入口；信息点导入/导出由信息点管理承接，指令导出由控制接口测试承接。服务中心指令管理只提供查询与详情。遗留批量运维页面和通用导入入口已下线。
- 报表中心支持筛选、表格、ECharts 图表、钻取明细和 XLSX 导出。
- 告警中心支持确认、忽略、处理、恢复、关闭、导出和详情定位。
- 告警转工单、手动工单、派发、处理、关闭和日志。
- 巡检任务、巡检记录、扫码巡检和异常转工单。
- Webhook、第三方告警推送记录、CMDB / ITSM / LDAP 配置预留、邮件通知配置和通知事件。

## MQTT 接口与协议实现

MQTT 是 DTU 与 NMS 的正式设备交互通道；REST 接口主要用于后台管理页面、人工触发和运维查询。Broker 只负责连接管理和消息转发，不保存业务主数据，不判断端口是否合法，不替代设备管理模块。

### 基础配置

默认环境变量：

```bash
APP_TIME_ZONE=Asia/Shanghai
APP_MQTT_BROKER_URI=tcp://mosquitto:1883
APP_MQTT_CLIENT_ID=smart-patch-panel-nms
APP_MQTT_USERNAME=
APP_MQTT_PASSWORD=
APP_MQTT_ROOT_TOPIC=线架系统
APP_MQTT_DEFAULT_CUSTOMER_ID=CUST_001
APP_MQTT_QOS=1
COMPOSE_PROFILES=mqtt-broker
MQTT_PORT=1883
```

`APP_TIME_ZONE` 统一设置 Compose 服务的 `TZ`，并显式设置 Backend JVM 的 `user.timezone`；默认 `Asia/Shanghai`。因此服务器处于中国标准时间时，容器内 `date` 和 Spring Boot 日志均按 `+08:00` 显示。容器与宿主机本来共享同一系统时钟，本配置只统一时区解释和展示，不修改系统时钟，也不改变 MQTT 协议中 Unix 毫秒时间戳的 UTC 语义。修改时必须使用 IANA 时区名称，例如 `Asia/Shanghai`。

`COMPOSE_PROFILES=mqtt-broker` 时，Docker Compose 会创建并启动内置 Mosquitto；设置 `COMPOSE_PROFILES=` 后，执行普通 `docker compose up` 不会创建该 Broker 容器，适用于连接外部 Broker。该开关只控制容器实例，Backend 中的 MQTT Gateway 始终加载，连接目标只由当前唯一启用配置的 Broker URI 决定。`MQTT_PORT` 只控制内置 Mosquitto 的宿主机映射 `${MQTT_PORT}:1883`，因此内置端口 `1883` 与外部 Broker 端口（例如 `8581`）不冲突。可选依赖使用 Compose `required: false`，部署机需要 Docker Compose 2.20 或更高版本。

后端每次启动先将 `APP_MQTT_*` 同步到 `mqtt_client_configs` 的默认记录并将其设为唯一启用配置，再由数据库配置驱动运行连接。MQTT Gateway 始终随 Backend 加载；没有启用配置时保持未连接，Broker 连接失败记录为“异常”，但不阻止门户及其他后端功能启动。启用一条配置会在同一事务内停用其他配置，数据库唯一索引同时防止并发启用多条。`mqtt://` 与 `mqtts://` 会分别规范化为 Eclipse Paho 支持的 `tcp://` 与 `ssl://`，门户编辑后会重载连接。当前启用配置可绑定一个 `customer_id`，也可保存为 `NULL` 表示接受该 Broker 下所有租户；不会再汇总其他配置的租户。DTU 业务数据仍按 `customer_id + dtu_id` 识别。若需通过环境变量保持未绑定状态，显式设置 `APP_MQTT_DEFAULT_CUSTOMER_ID=`。

修改服务器 `.env` 后至少重建后端容器，使 Compose 重新注入环境变量并触发启动同步：

```bash
docker compose --env-file .env up -d --force-recreate backend
```

### Topic 约定

后端启动 MQTT 后订阅：

```text
线架系统/+/dtu/+/register
线架系统/+/dtu/+/status
线架系统/+/dtu/+/response
线架系统/+/patchpanel/+/+/event
线架系统/+/patchpanel/+/+/alarm
线架系统/+/patchpanel/+/+/status
线架系统/+/jumper/+/status
线架系统/+/env/+/sensor
```

平台下发：

```text
线架系统/{customer_id}/dtu/{dtu_id}/control
线架系统/broadcast/dtu/discover
线架系统/broadcast/dtu/config
```

Topic 解析规则：

- `线架系统/{customer_id}/dtu/{dtu_id}/register` → DTU 注册。
- `线架系统/{customer_id}/dtu/{dtu_id}/status` → DTU 在线、网络、RS-485 或 OTA 状态。
- `线架系统/{customer_id}/dtu/{dtu_id}/response` → DTU 对控制指令的响应。
- `线架系统/{customer_id}/patchpanel/{dtu_id}/{panel_id}/event` → 配线架端口连接、断开、移动事件。
- `线架系统/{customer_id}/patchpanel/{dtu_id}/{panel_id}/alarm` → 非法连接或非法断开告警。
- `线架系统/{customer_id}/patchpanel/{dtu_id}/{panel_id}/status` → 单配线架状态快照。
- `线架系统/{customer_id}/jumper/{dtu_id}/status` → 多配线架跳线状态快照。
- `线架系统/{customer_id}/env/{dtu_id}/sensor` → DTU 环境传感器数据。

### 统一消息信封

除 DTU LWT 简化状态外，消息体使用统一 JSON 信封：

```json
{
  "msg_id": "MSG-001",
  "timestamp": 1760000000000,
  "dtu_id": "DTU-001",
  "type": "STATUS",
  "payload": {}
}
```

约束：

- `timestamp` 为 Unix 毫秒时间戳。
- `type` 必须与 Topic 类型匹配：`REGISTER`、`STATUS`、`EVENT`、`ALARM`、`CONTROL`、`RESPONSE`、`DISCOVER`、`CONFIG`。
- Topic 中的 `dtu_id` 必须等于信封中的 `dtu_id`。
- Topic 中的 `panel_id` 如与 payload 中 `panel_id` 同时出现，二者必须一致。
- `jumper_uid` 为 16 位大写十六进制，`0000000000000000` 等价于 `null`，不得用 `"UNKNOWN"` 表示 UID。
- `panel_uid` 为 24 位大写十六进制。
- `port_id` 当前协议约束为 `1~24`。

### 入站消息处理

| Topic 类型 | `type` | 关键 payload | 系统处理 |
| --- | --- | --- | --- |
| DTU 注册 | `REGISTER` | `firmware_version`、`network_type`、`panel_count`、`uptime`、`panels[]` | upsert DTU、配线架、NMS 配线架和 RS-485 节点 |
| DTU 状态 | `STATUS` | `network_status`、`panel_online`、`panel_offline`、`mqtt_connected`、`rs485_status`，或 OTA 字段 | 更新 DTU 在线、心跳、RS-485 和 OTA 状态 |
| 配线架事件 | `EVENT` | `panel_id`、`port_id`、`event_id`、`event_type`、`jumper_uid`、`previous_jumper_uid` | 更新 DTU 端口状态和 NMS 配线架端口事件 |
| 配线架告警 | `ALARM` | `panel_id`、`port_id`、`alarm_type`、`severity`、`expected_jumper_uid`、`actual_jumper_uid` | 更新端口异常状态，写入 NMS 端口告警并创建告警中心记录 |
| 配线架状态 | `STATUS` | `panel_id`、`address`、`position`、`online`、`last_poll_time`、`ports[]` | 更新配线架、RS-485 节点和端口状态快照 |
| 跳线状态 | `STATUS` | `panels[].ports[]` | 批量刷新多配线架端口状态 |
| 环境传感器 | `STATUS` | 可选的 `temperature`、`humidity`、`sensor_update_time` | `sensor_update_time` 有值时才写入 DTU 环境读数；该字段为空时仅记录 INFO 日志 |
| 指令响应 | `RESPONSE` | `original_msg_id`、`command`、`success`、`result`、`error_code`、`error_message` | 根据 `original_msg_id` 更新指令状态和指令日志 |

入站消息先以独立事务写入 `mqtt_inbound_inbox`，再执行协议校验和业务事务；成功消息继续写入 `mqtt_messages` 并通过 `msg_id` 去重。未知 DTU 消息标记为 `WAITING_DTU`，相同且大小写完全一致的 `customer_id + dtu_id` REGISTER 成功后按接收顺序重放；协议/业务失败保留原始报文和错误原因。绑定租户的 MQTT 配置拒绝非允许租户上行，未绑定租户时允许所有租户。

`dtu_id` 不强制大写，但 Topic 与信封必须大小写敏感地完全一致，REGISTER、status、env、panel、jumper 和 response 必须持续使用相同格式。

### 事件、告警和端口状态

允许的端口事件：

```text
CONNECT, DISCONNECT, MOVE
```

事件字段约束：

- `CONNECT`：必须有 `jumper_uid`，`previous_jumper_uid` 必须为 `null`。
- `DISCONNECT`：`jumper_uid` 必须为 `null`，必须有 `previous_jumper_uid`。
- `MOVE`：必须同时有 `jumper_uid` 和 `previous_jumper_uid`，且两者不同。

允许的告警类型：

```text
ILLEGAL_CONNECT, ILLEGAL_DISCONNECT
```

允许的告警级别：

```text
WARNING, CRITICAL
```

允许的端口状态：

```text
DISCONNECTED, CONNECTED, ILLEGAL, UNKNOWN
```

当端口状态为 `UNKNOWN` 时，`jumper_uid` 必须为 `null`。

### 控制指令

后台通过 `POST /api/commands/{id}/run` 将指令发布到：

```text
线架系统/{customer_id}/dtu/{dtu_id}/control
```

控制消息结构：

```json
{
  "msg_id": "CMD-001",
  "timestamp": 1760000000000,
  "dtu_id": "DTU-001",
  "type": "CONTROL",
  "payload": {
    "command": "QUERY_DTU_STATUS",
    "target": "dtu",
    "params": {}
  }
}
```

已实现命令：

| command | target | params |
| --- | --- | --- |
| `SET_PORT_LED` | `panel_id` | `port_id`、`led_mode` |
| `READ_PANEL_STATUS` | `panel_id` 或 `all` | `{}` |
| `QUERY_JUMPER_STATUS` | `all` | `{}` |
| `QUERY_ENV_SENSOR` | `all` | `{}` |
| `SYNC_PORT_MAPPING` | `panel_id` | `port_id`、`jumper_uid` |
| `SYNC_ALL_MAPPING` | `all` | `mappings[]`，每项含 `panel_id`、`port_id`、`jumper_uid` |
| `QUERY_DTU_STATUS` | `dtu` | `{}` |
| `OTA_UPGRADE` | `dtu` | `firmware_url`、`firmware_version`、`file_size`、`checksum`、`checksum_type`、可选 `force_upgrade` |
| `REBOOT` | `dtu` | `{}` |

【系统 > 控制接口测试】可直接选择上述命令中的 `SET_PORT_LED`、`READ_PANEL_STATUS`、`QUERY_JUMPER_STATUS`、`QUERY_ENV_SENSOR`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`QUERY_DTU_STATUS` 和 `REBOOT`。`OTA_UPGRADE` 继续只在【固件升级】操作。页面只提供 MQTT REGISTER 同步的 DTU/配线架及统一设备端口或已上报端口，发布后展示真实命令号和 Topic；“已发布”不等于 DTU 已执行成功。只有表中响应方式为 `response` 的命令按7.11确认，查询命令严格按7.10规定的对应 status 主题确认。

`led_mode` 取值：

```text
OFF, BLINK_RED, BLINK_GREEN, BLINK_BLUE
```

### 广播接口

REST 接口：

- `POST /api/mqtt/broadcast/discover`
- `GET /api/mqtt/broadcast/discover/{requestId}`
- `GET /api/mqtt/broadcast/config/options`
- `POST /api/mqtt/broadcast/config`
- `GET /api/mqtt/broadcast/config/{messageId}`

主动发现请求体可携带已启用的 `customerId` 或 `customer_id`；MQTT 配置未绑定租户时可省略或传空字符串，平台会按 7.14 发送 `customer_id: ""` 以发现所有租户：

```json
{
  "customer_id": "CUST_001"
}
```

平台发布到：

```text
线架系统/broadcast/dtu/discover
```

发布接口返回 `requestId` 和 5 秒查询窗口。状态接口返回 `PUBLISHED/RESPONDED/TIMED_OUT/FAILED`、响应数量和 REGISTER 响应设备；发布成功只表示 Broker 已接收，不等于 DTU 已响应。

配置广播发布到：

```text
线架系统/broadcast/dtu/config
```

配置广播 payload 必须包含：

系统配置页面的“租户ID”选项来自 DTU REGISTER 上报身份写入的未归档 MQTT DTU `customer_id`，必须选择已注册租户；空值或未注册租户会被拒绝。

```json
{
  "customer_id": "CUST_001",
  "config_version": "2026070601",
  "force_apply": false,
  "items": {
    "heartbeat_interval": 60,
    "poll_interval_ms": 1000,
    "modbus_timeout_ms": 1000,
    "mqtt_keepalive": 60,
    "event_debounce_ms": 200,
    "alarm_enabled": true
  }
}
```

配置项范围：

- `heartbeat_interval`：`10~3600`
- `poll_interval_ms`：`100~10000`
- `modbus_timeout_ms`：`200~5000`
- `mqtt_keepalive`：`10~300`
- `event_debounce_ms`：`0~5000`
- `alarm_enabled`：布尔值

### 与 MQTT 相关的 REST 管理接口

- `GET/POST/PUT/DELETE /api/phase2/mqtt-configs`：维护 MQTT 客户端配置。
- `GET /api/dtus`：读取兼容 DTU 视图；`POST/PUT/DELETE /api/dtus` 拒绝手工维护，DTU只能通过 MQTT REGISTER 同步。
- `POST /api/dtus/{id}/query-status`：生成并发布 `QUERY_DTU_STATUS`。
- `POST /api/dtus/{id}/query-env-sensor`：生成并发布 `QUERY_ENV_SENSOR`。
- `POST /api/dtus/{id}/query-jumpers`：生成并发布 `QUERY_JUMPER_STATUS`。
- `GET /api/system/control-interface-test/options`：读取当前 MQTT 根 Topic、八种非 OTA 控制命令和未归档真实 DTU。
- `GET /api/system/control-interface-test/dtus/{id}/topology`：读取该 DTU 通过 MQTT 同步的真实配线架，以及已配置或已上报的真实端口。
- `POST /api/system/control-interface-test/commands`：校验 DTU、配线架和端口归属后发布 7.10 控制指令，并返回真实命令号与 MQTT Topic；仅 `SUPER_ADMIN/ADMIN/OPERATOR` 可调用。
- `POST /api/dtus/firmware/upload`：上传 DTU 固件 ZIP；页面可下载 `manifest.yml` 模板。后端要求 ZIP 仅包含一个 `manifest.yml/.yaml` 和一个 `.bin`，限制解压后大小，校验 `force_upgrade`、文件大小及 MD5/SHA256 checksum，并返回 DTU 可下载的 `firmware_url`。
- `POST /api/dtus/{id}/ota-upgrade`：生成并发布 `OTA_UPGRADE`，参数包含 `firmware_url`、`firmware_version`、`file_size`、`checksum`、`checksum_type` 和可选 `force_upgrade`。
- `GET /api/dtus/{id}/ota-status`：查看 DTU 当前硬件版本、固件版本，以及与最新 OTA 命令号、发布时间和目标版本匹配的 status/response；`SUCCESS` 只表示固件写入完成，最终成功必须由重启后 REGISTER 上报目标版本确认。
- `POST /api/commands/{id}/run`：发布任意已入库控制指令。
- `POST /api/commands/{id}/cancel`：取消未完成指令。

## 主要 API

### 认证与用户

- `POST /api/auth/login`
- `GET /api/auth/me`
- `POST /api/auth/change-password`
- `GET/POST/PUT/DELETE /api/users`

### 基础资源

- `GET/POST/PUT/DELETE /api/buildings`
- `GET /api/buildings/{buildingId}/floors`
- `GET/POST/PUT/DELETE /api/floors`
- `GET /api/floors/options`
- `GET /api/floors/{floorId}/rooms`
- `GET /api/floors/{floorId}/markers`
- `POST /api/floors/{floorId}/markers`
- `DELETE /api/floors/{floorId}/markers/{markerId}`
- `GET/POST/PUT/DELETE /api/rooms`
- `GET/POST/PUT/DELETE /api/racks`
- `GET/PUT /api/devices`：查询并完善统一设备资产；`POST` 只允许新增交换机，`DELETE` 只允许删除手工交换机。
- `GET /api/devices/available-for-rack`：查询已完善型号且尚未上架的设备。
- `GET/POST/PUT/DELETE /api/ports`
- `GET/POST/PUT/DELETE /api/info-points`
- `GET /api/info-points/room-summary`
- `GET /api/info-points/{id}/operation-detail`
- `GET/POST/PUT/DELETE /api/links`
- `GET /api/dashboard/summary`

### 机柜与设备模板

- `GET /api/racks/{id}/visualization`
- `GET/POST /api/racks/{rackId}/planned-links`
- `POST /api/racks/{rackId}/planned-links/precheck`
- `PUT /api/racks/{rackId}/planned-links/{linkId}/info-point`
- `PATCH /api/racks/{rackId}/planned-links/{linkId}/endpoint`
- `DELETE /api/racks/{rackId}/planned-links/{linkId}`
- `GET /api/racks/{rackId}/actual-links`
- `GET /api/racks/{rackId}/port-statuses`
- `POST /api/racks/{rackId}/demo/events`
- `GET /api/device-models/{id}/visual-editor`
- `GET /api/device-models/supported-types`
- `GET/POST /api/device-model-management/models`
- `PUT /api/device-model-management/models/{id}/configuration`
- `DELETE /api/device-model-management/models/{id}`
- `POST /api/device-models/panel-image`
- `POST /api/device-models/{id}/ports/detect`
- `GET/POST/PUT/DELETE /api/system/device-brands`
- `GET/POST/PUT/DELETE /api/system/mqtt-configs`
- `GET /api/system/mqtt-configs/defaults`
- `POST /api/system/mqtt-configs/{id}/test`

### NMS 与 DTU

- `GET/POST/PUT/DELETE /api/nms/{resource}`
- `GET /api/nms-topology/overview`
- `GET /api/nms-topology/relation-status`
- `GET /api/nms-topology/rs485-topology`
- `POST /api/nms-operations/snmp/switches/{id}/poll`
- `POST /api/nms-operations/snmp/poll-all`
- `POST /api/nms-operations/correlation/evaluate-all`
- `GET /api/nms-vct/options`：VCT 交换机、端口、厂商适配器和 CLI 配置状态。
- `GET/PUT /api/nms-vct/switches/{switchId}/cli-config`：读取脱敏状态或由管理员保存加密 SSH 配置。
- `POST /api/nms-vct/switches/{switchId}/probe-host-key`：探测候选 SSH 主机指纹，仍需从控制台独立核对。
- `POST /api/nms-vct/switches/{switchId}/test-connection`：使用只读版本命令验证 SSH 登录、指纹和权限。
- `POST /api/nms-vct/manual?switchPortId=...&impactConfirmed=true`：创建真实异步 VCT 任务。
- `POST /api/nms-vct/from-alert/{alertId}?switchPortId=...&impactConfirmed=true`：创建关联指定告警的 VCT 任务。
- `GET /api/nms-vct/history`、`GET /api/nms-vct/jobs/{jobId}`：查询任务历史和最终检测证据。
- `GET /api/dtus/{id}/rs485-chain`
- `GET /api/dtus/{id}/registers`
- `GET /api/dtus/{id}/status-records`
- `GET /api/dtus/{id}/env-readings`
- `GET /api/dtus/{id}/ota-status`
- `POST /api/dtus/firmware/upload`
- `POST /api/dtus/{id}/ota-upgrade`
- `GET /api/ops-monitor/dtus`：DTU监控大屏与固件升级共用的设备身份列表，包含 `record_source`、发现请求号、最近 OTA 状态和响应。
- `POST /api/dtus/{id}/location`
- `DELETE /api/dtus/{id}/location`

常用 NMS 资源名：

```text
customers, switches, switch-ports, patch-panels, patch-panel-ports,
dtu-rs485-nodes, port-relations, mib-profiles, terminal-macs,
mac-events, vct-tests
```

### 地图与楼栋 CAD/DXF

- `POST /api/maps/upload`
- `GET /api/maps`
- `GET /api/maps/{id}`
- `DELETE /api/maps/{id}`
- `POST /api/cad/imports`：选择已有 `buildingId` 上传整栋 ASCII DXF，管理员权限。
- `GET /api/cad/imports`、`GET /api/cad/imports/{id}`：查看任务、专业图、楼层/房间/信息点候选和真实状态。
- `POST /api/cad/imports/{id}/parse`：仅对已上传或解析失败任务重新提交异步解析，管理员权限。
- `PUT /api/cad/imports/{id}/review`：保存楼层、主图、房间和信息点复核；存在阻断项时保持 `NEEDS_REVIEW`。
- `POST /api/cad/imports/{id}/publish`：在一个事务中把已复核成果发布到现有楼栋，管理员权限。

### 链路、导入导出、报表与移动端

- `GET /api/links/trace?type=INFO_POINT&id=1`
- `GET /api/static-links/{id}/trace`
- `GET /api/static-links/{id}/trace/detail`
- `GET /api/static-links/trace?infoPointId=1`
- `POST /api/dynamic-events/mock`
- `GET /api/rack/static-links/import/template`
- `POST /api/rack/static-links/import/validate`
- `POST /api/rack/static-links/import/commit`
- `GET /api/exports/info-points`
- `GET /api/exports/commands`
- `GET /api/reports/{type}`
- `GET /api/reports/{type}/export`
- `GET /api/reports/{type}/drilldown`
- `GET /api/qrcodes/info-points/{id}.png`
- `POST /api/qrcodes/batches/download`
- `GET /api/mobile/info-points/{code}`

### 告警、工单、巡检、大屏与集成

- `GET /api/alerts`
- `POST /api/alerts/{id}/ack`
- `POST /api/alerts/{id}/ignore`
- `POST /api/alerts/{id}/resolve`
- `POST /api/alerts/{id}/process`
- `POST /api/alerts/{id}/recover`
- `POST /api/alerts/{id}/close`
- `GET /api/alerts/{id}/detail`
- `GET /api/alerts/{id}/actions`
- `GET /api/alerts/summary`
- `GET /api/alerts/export`
- `POST /api/alerts/{id}/to-work-order`
- `POST /api/work-orders/{id}/assign`
- `POST /api/work-orders/{id}/process`
- `POST /api/work-orders/{id}/close`
- `GET /api/work-orders/{id}/logs`
- `GET /api/inspection/qr-lookup`
- `POST /api/inspection/exceptions/{id}/to-work-order`
- `GET /api/screen/overview`
- `GET /api/screen/config`
- `PUT /api/screen/config`
- `GET /api/analysis/overview`
- `POST /api/analysis/rebuild-snapshots`
- `POST /api/webhooks/{id}/test`
- `WebSocket /ws/alerts`
- `WebSocket /ws/racks?rackId={id}`

通用资源接口：

- `GET/POST/PUT/DELETE /api/phase2/{resource}`
- `GET/POST/PUT/DELETE /api/phase3/{resource}`

## 默认账号

- 用户名：`admin`
- Docker Compose 默认初始密码：`admin123`

后端启动且不存在 `admin` 账号时，会自动创建固定超级管理员 `admin`。该账号会被标记为首次登录必须修改密码；生产环境请通过 `APP_BOOTSTRAP_ADMIN_PASSWORD` 设置更强初始密码。

关键环境变量见 `.env.example`。最少需要关注：

```bash
JWT_SECRET=replace-with-at-least-32-byte-secret
APP_BOOTSTRAP_ADMIN_USERNAME=admin
APP_BOOTSTRAP_ADMIN_PASSWORD=replace-with-initial-admin-password
APP_BOOTSTRAP_ADMIN_PASSWORD_CHANGE_REQUIRED=true
APP_SECURITY_USER_CACHE_TTL=15s
APP_CORS_ALLOWED_ORIGINS=http://localhost:8088,http://localhost:5173,http://127.0.0.1:5173
APP_UPLOAD_DIR=/app/uploads
CAD_CONVERTER_URL=http://cad-converter:8090
CAD_IMPORT_MAX_FILE_SIZE_BYTES=268435456
CAD_IMPORT_ALLOWED_EXTENSIONS=dxf
CAD_IMPORT_ENABLE_DWG=false
APP_TIME_ZONE=Asia/Shanghai
COMPOSE_PROFILES=mqtt-broker
APP_MQTT_BROKER_URI=tcp://mosquitto:1883
APP_MQTT_CLIENT_ID=smart-patch-panel-nms
APP_MQTT_USERNAME=
APP_MQTT_PASSWORD=
APP_MQTT_ROOT_TOPIC=线架系统
APP_MQTT_DEFAULT_CUSTOMER_ID=CUST_001
APP_MQTT_QOS=1
# Base64 编码的 32 字节 VCT SSH 密码加密密钥；部署后必须稳定保管。
APP_NMS_VCT_CREDENTIAL_KEY=replace-with-output-of-openssl-rand-base64-32
APP_NMS_VCT_MAX_OUTPUT_CHARS=50000
NGINX_HTTP_PORT=8088
BACKEND_HTTP_PORT=8080
```

修改 `APP_TIME_ZONE` 后需要重建自有镜像以包含时区数据，并重新创建全部服务：

```bash
./scripts/build-and-redeploy.sh .env
docker compose --env-file .env up -d --force-recreate
docker compose --env-file .env exec backend sh -c 'date; java -XshowSettings:properties -version 2>&1 | grep user.timezone'
```

## 生成服务器源码部署包

不要直接在 Finder 或文件管理器中压缩整个仓库目录，否则会把 `.git`、`frontend/node_modules`、`.m2`、`target`、`dist` 和本地运行数据一起打包。准备部署前先提交并推送全部预期修改，确认工作区干净：

```bash
git status --short --branch
```

随后生成只包含当前 Git 提交内容的部署 ZIP：

```bash
./scripts/package-deployment.sh
```

默认输出到仓库上级目录，文件名包含当前 commit，例如 `smart-patch-panel-deploy-a1b2c3d4e5f6.zip`。也可以指定输出位置：

```bash
./scripts/package-deployment.sh ../releases/smart-patch-panel.zip
```

脚本具有以下约束：

- 工作区存在已修改或未跟踪文件时拒绝打包，避免漏掉尚未提交的实现。
- 归档来源为当前 `HEAD`，不会包含 `.git`、被忽略文件、未跟踪文件、依赖缓存、构建产物、运行数据或真实 `.env`。
- 如果 Git 中误跟踪了 `node_modules`、`.m2`、`target`、`dist`、`data`、`logs`、`uploads` 或非示例环境文件，脚本会拒绝生成部署包。
- ZIP 内包含 `.deployment-commit`，服务器解压后执行 `build-and-redeploy.sh` 时可继续生成带 commit 标识的构建版本。
- 输出文件已存在时拒绝覆盖，并在成功后打印文件大小和 SHA256。

服务器解压后，从 `.env.example` 创建并维护服务器自己的 `.env`，不要从开发电脑打包或上传真实 `.env`：

```bash
unzip smart-patch-panel-deploy-<commit>.zip
cd smart-patch-panel
cp .env.example .env
```

默认 `.env.example` 使用 `COMPOSE_PROFILES=mqtt-broker` 启动内置 Mosquitto。若服务器使用外部 MQTT Broker，将 `.env` 改为 `COMPOSE_PROFILES=`，并把 `APP_MQTT_BROKER_URI` 设置为外部地址；MQTT Gateway 始终加载，无需额外的客户端启用环境变量。

首次连接 Broker 失败不会阻止其他后端功能启动，Gateway 默认每 30 秒调度重试（Spring 属性 `app.mqtt.connect-retry-ms`，首次调度延迟同值），每次连接超时仍为 8 秒。Broker 恢复后自动连接并恢复订阅，无需重启后端；已连接后的断线由 Paho 自动重连。没有启用配置时不建立连接，配置重载关闭旧客户端并读取最新配置，Gateway 停止后不再重试。此机制不提供 DTU 离线事件缓存或历史补报保证。

如服务器不能联网构建业务镜像，使用下文的“离线迁移业务镜像”流程，不要用源码 ZIP 代替 Docker 镜像归档。

## Docker Compose 启动

推荐使用项目脚本创建宿主机目录、构建业务镜像并重建前后端：

```bash
./scripts/prepare-host-volumes.sh
./scripts/build-and-redeploy.sh .env
```

脚本会读取 `.env` 中的 `BACKEND_IMAGE`、`FRONTEND_IMAGE`、`CAD_CONVERTER_IMAGE`、`VITE_GIS_TILE_URL` 和 `NGINX_HTTP_PORT`，重新构建三个业务镜像并执行 Compose：

```bash
docker compose --env-file .env up -d --force-recreate cad-converter backend frontend
```

手动构建示例：

```bash
docker build --build-arg APP_BUILD_VERSION="$(date -u +%Y%m%d%H%M%S)" -t "${BACKEND_IMAGE:-smart-patch-panel-backend:latest}" ./backend
docker build --build-arg APP_BUILD_VERSION="$(date -u +%Y%m%d%H%M%S)" --build-arg VITE_GIS_TILE_URL="${VITE_GIS_TILE_URL:-}" -t "${FRONTEND_IMAGE:-smart-patch-panel-frontend:latest}" ./frontend
docker build -t "${CAD_CONVERTER_IMAGE:-smart-patch-panel-cad-converter:latest}" ./cad-converter
docker compose --env-file .env up -d --force-recreate cad-converter backend frontend
curl http://127.0.0.1:${NGINX_HTTP_PORT:-8088}/build-info.json
curl http://127.0.0.1:${NGINX_HTTP_PORT:-8088}/api/health
```

若后端日志出现 `exec /app/docker-entrypoint.sh: no such file or directory`，通常是离线镜像或 Windows 构建上下文把入口脚本保存为 CRLF，导致 Linux 将解释器误识别为 `/bin/sh\r`。后端 Dockerfile 会在构建镜像时强制转换为 LF；需要重新构建（或重新导出、加载）后端镜像，单纯重启旧容器不会修复旧镜像：

```bash
./scripts/build-and-redeploy.sh .env
docker compose --env-file .env logs --tail=100 backend
```

访问地址：

- 管理后台：http://localhost:8088
- 运营大屏：http://localhost:8088/screen
- 后端健康检查：http://localhost:8088/api/health
- MinIO 控制台：http://localhost:9001
- MQTT Broker：启用 `mqtt-broker` profile 时为 `tcp://localhost:1883`；禁用时使用 `APP_MQTT_BROKER_URI` 指向的外部 Broker

默认持久化目录：

- PostgreSQL：`./data/postgres`
- Redis：`./data/redis`
- MinIO：`./data/minio`
- Mosquitto：`./data/mosquitto`
- 上传文件和 CAD/DXF 源文件：`./data/uploads`
- 后端日志：`./logs/backend`
- 前端 Nginx 日志：`./logs/frontend`
- Mosquitto 日志：`./logs/mosquitto`

Backend 默认使用 `BACKEND_LOG_LEVEL=DEBUG`，Docker 控制台和 `./logs/backend/spring.log` 会包含完整 MQTT 上下行 JSON。生产环境必须在 `.env` 中改为：

```dotenv
BACKEND_LOG_LEVEL=INFO
```

修改后重新创建 Backend 容器：

```bash
docker compose --env-file .env up -d --force-recreate backend
docker compose --env-file .env logs -f --tail=200 backend
```

完整 MQTT Payload 可能包含网络配置或密码，仅适用于当前调试阶段。

生产环境建议把 `.env` 中的 `HOST_*` 路径改成服务器固定目录，例如 `/data/smart-patch-panel/postgres`、`/data/smart-patch-panel/logs/backend`。首次部署前执行：

```bash
./scripts/prepare-host-volumes.sh
```

如果上传楼层图片时报 `AccessDeniedException: /app/uploads/maps`，说明宿主机上传目录不可写。先修复目录权限，再重建后端：

```bash
./scripts/prepare-host-volumes.sh
docker compose --env-file .env up -d --force-recreate backend
```

Linux 服务器部署 Redis 前建议启用内存 overcommit：

```bash
sudo sysctl -w vm.overcommit_memory=1
echo 'vm.overcommit_memory = 1' | sudo tee /etc/sysctl.d/99-smart-patch-redis.conf
```

离线迁移业务镜像：

```bash
./scripts/export-business-images.sh .env smart-patch-panel-business-images.tar.gz

# 服务器上
gzip -dc smart-patch-panel-business-images.tar.gz | docker load
docker compose --env-file .env pull postgres redis mosquitto minio
docker compose --env-file .env up -d
```

## Windows 工具链与权限

Windows 使用 JDK 17、Maven 3 和 Node.js/npm。JDK、Maven 的安装位置、环境变量、仓库根目录以及 Codex/Windows 权限开启方式见 [Windows 本地开发与权限说明](docs/WINDOWS_SETUP.md)。本次本机环境不安装 Docker。

## 本地开发

编译和单元测试不要求 Docker。需要完整本地运行时，可连接已有 PostgreSQL、Redis、MQTT、MinIO 服务；仅在已安装 Docker 的环境中使用下面的可选命令启动基础服务：

```bash
docker compose up postgres redis mosquitto minio
```

后端：

```bash
cd backend
export JWT_SECRET=replace-with-at-least-32-byte-secret
export APP_BOOTSTRAP_ADMIN_PASSWORD=replace-with-initial-admin-password
mvn spring-boot:run
```

前端：

```bash
cd frontend
npm install
npm run dev
```

前端开发服务默认地址为 http://localhost:5173，并通过 Vite proxy 转发 `/api`、`/uploads` 和 `/ws` 到后端 `8080`。

## 数据库初始化与后续迁移

全新零数据环境由 Flyway 执行一次最终基线：

```text
backend/src/main/resources/db/final-schema/V1__final_schema.sql
```

启动配置只扫描 `classpath:db/final-schema`，不会执行 `db/migration/` 中的 V1～V44 历史演进文件。基线直接创建当前全部表、索引、触发器和视图；仅写入系统运行必需的邮件默认配置、角色权限和设备型号模板，不创建客户、楼宇、机柜、DTU、信息点、链路等业务资产。初始管理员由 `APP_BOOTSTRAP_ADMIN_PASSWORD` 启动创建，默认 MQTT 配置由 `APP_MQTT_*` 启动同步。

该交付不提供旧数据库升级或数据迁移能力。数据库已包含业务数据时不得直接指向此版本启动；应使用新建的空 PostgreSQL 数据库。完成首次发布后，任何结构变化只可在 `db/final-schema/` 追加新的递增 Flyway 脚本（V2、V3……），不得修改已发布的 V1。`db/migration/` 仅保留为历史实现参考，不参与运行。

## 验收建议

1. 登录后台，按首次登录提示修改默认密码。
2. 在楼栋工作台创建楼栋、楼层、普通房间和配线间，上传户型图并添加信息点/房间/配线间标记。
3. 在【设备型号管理】选择品牌并新增设备型号，上传样张、填写端口数量并执行识别，双击端口名称（如将 AUX1 改为 24），调整端口类型/坐标后点击“保存并完成型号”；切换型号确认状态为已完成且名称、类型、坐标均已持久化。
4. 先在设备管理新增交换机或为 MQTT 设备完善型号，再在机柜空 U 位选择已有设备上架；确认连续 U 位占用和端口 overlay 正确。
5. 维护 MQTT 客户端配置和 `customer_id`，新增 DTU 并执行主动发现、查询状态、查询环境、查询跳线状态。
6. 在【系统 > 固件升级】上传固件 ZIP，确认后端返回 HTTP/HTTPS `firmware_url`，核对 DTU ID 与 `customer_id` 和监控大屏一致，再对单台或多台 DTU 下发 `OTA_UPGRADE`，检查命令号、status 进度、response 错误码及重启后的 register 新版本。
7. 使用 Mosquitto 或真实 DTU 发布 register/status/event/alarm/status 快照消息，确认 NMS 表、机柜端口状态、告警中心和命令日志同步更新。
8. 导入 NMS 端口关联模板，执行关联分析，检查信息点 → 配线架端口 → 交换机端口拓扑。
9. 设置 `APP_NMS_VCT_CREDENTIAL_KEY` 并部署最终 Schema V10；执行 SNMP 采集后，在 VCT 页选择真实交换机/电口，探测并从控制台核对 SSH SHA-256 指纹，保存厂商适配器和加密凭据、测试连接，再于维护窗口执行 VCT。检查 `PENDING/RUNNING` 轮询、四线对/长度/故障距离、原始回显、历史和操作审计；分别验证错误指纹、错误密码、不支持端口和同交换机并发拒绝。
10. 测试链路追踪、静态/动态链路对比、告警转工单、扫码巡检和报表导出。
11. 访问 `/screen` 验证运营大屏统计和图表展示。
