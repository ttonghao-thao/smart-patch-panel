# ARCHITECTURE

本文记录当前组件职责、运行拓扑和事务边界。对象语义见 [DOMAIN_MODEL](DOMAIN_MODEL.md)，接口见 [INTERFACES](INTERFACES.md)，版本演进见 [历史基线](archive/baseline-2026-09-12/reports/CURRENT_STATE.md)。

## 园区总图

独立 GIS园区地图菜单 → CampusController → CampusImport 调用共享目录的转换器。总图只占用一次转换器互斥锁，忙时返回 503，不写楼层队列。Python 复用现有校验、DXF 审计和 Drawing；园区 DWG 在独立 Node 进程内展开为普通模型数据。总图进程组受内存、磁盘和最多 90 秒超时约束。解析完成后由 CampusService 事务写入图纸及首版草稿。失败清理上传文件，已提交原图按版本保留。CampusRouting 在后端生成候选，保存和发布按服务端图元重新验证。读取版本时返回持久化折线，浏览器不自行推算连接。见[实施与验收](changes/2026-12-27-gis01.md)。

## 运行模块

```mermaid
flowchart LR
    Browser[Vue浏览器] <--> Proxy[Nginx / Vite代理]
    Proxy <--> Backend[Spring Boot单体]
    Backend <--> DB[(PostgreSQL)]
    Backend <--> Redis[(Redis缓存)]
    Backend --> CAD[Python转换器]
    Backend <--> Files[(上传目录)]
    CAD <--> Files
    Backend <--> MQTT[MQTT Broker]
    MQTT <--> DTU[外部DTU]
    DTU <--> Panel[RS485配线架]
    Backend <-->|SNMP / SSH / Telnet| Switch[外部交换机]
```

| 模块 | 职责与代码入口 |
|---|---|
| Frontend | 页面、权限可见性、型号几何/机柜/楼层视图、异步任务反馈；业务页面按路由懒加载，ECharts、Three.js、OpenLayers只随对应页面进入；[AdminLayout.vue](../frontend/src/layout/AdminLayout.vue)、[index.ts](../frontend/src/router/index.ts) |
| Backend | API、身份校验、业务事务、MQTT/SNMP/SSH/Telnet适配、任务与审计；[pom.xml](../backend/pom.xml) |
| cad-converter | CPU 单任务进程组执行格式标准化、矢量优先识别和 SVG 渲染；业务权限、复核与发布由 Backend 执行；[app.py](../cad-converter/app.py) |
| PostgreSQL | 配置、设备投影、观测、任务和业务记录；Flyway 执行 final-schema V1 和后续增量迁移 |
| Redis | Spring 业务缓存，例如 Dashboard 摘要；鉴权用户短缓存、Excel 预览及实时票据由 Backend 进程持有 |
| 文件目录 | LocalStorageService承接上传与公开下载；HTTP转换模式与Backend共享同一路径 |
| Compose | [主栈](../docker-compose.yml)包含 frontend、backend、postgres、redis、cad-converter。自建 [Mosquitto](../mosquitto/compose.yml) 独立部署 |

浏览器使用 Vue 3、TypeScript、Vite、Element Plus、Pinia、Vue Router 和 Axios，专题视图使用 ECharts、OpenLayers 和 Three.js。Backend 以 Java 17 为编译目标，使用 Spring Boot 3.3.5、MyBatis-Plus/JdbcTemplate、Spring Security/JWT、Paho、SNMP4J 和 SSHJ。CAD 使用 Python 3.12、FastAPI、ezdxf、LibreDWG、Shapely、NumPy、SciPy、OpenCV Headless 和 NetworkX。服务镜像与基础设施版本见 [Compose](../docker-compose.yml)。

## 源码职责

| 位置 | 负责内容 |
|---|---|
| frontend/src/pages、components | 业务页面与交互；api/types/utils负责请求、类型声明及视图转换 |
| backend/.../controller、common | REST处理器、公共CRUD基类；专用动作与继承方法同时决定可用接口 |
| backend/.../service、rack | 资源、导入、扫描、机柜上架、端口读模型、规划核验等业务 |
| backend/.../mqtt | Gateway、活动连接、入站收件箱、协议校验、消息投影、查询/response关联和超时；JumperUid统一卡号有效性、录入归一化和按硬件卡号比对 |
| backend/.../security、config | JWT、用户详情缓存、首次改密、角色、CORS和实时连接配置 |
| backend/.../service/snmp、service/vct | SNMP采集、固定厂商CLI适配、凭据加密、SSH/Telnet执行和结果解析 |
| backend/.../resource、phase2、nms | 通用资源注册表、告警/通知及遗留底层服务；仍在同一应用中 |
| backend/src/main/resources/db/final-schema | 运行迁移见 [Schema 基线](DOMAIN_MODEL.md#schema) |

`phase2/phase3`是保留的实现/URL命名，不是独立服务。后台worker及定时任务仍在Backend进程，数据库任务表不代表独立调度集群。

## 数据流与事务

1. 人工资源：Vue → Axios → 专用Controller/Service或受限通用CRUD → PostgreSQL。通用资源按phase分组，观测/协议事实与任务记录只读，敏感字段由服务端移除；业务校验不由前端独占。
2. MQTT观测：Paho按当前活动配置订阅 → 独立事务收件箱 → 按当前完整根Topic路由 → 协议/身份校验 → 业务投影和事实记录。根Topic可为多层，连接重载会重新订阅，路由器处理每条消息时读取当前根；未知DTU消息等待REGISTER重放，错误保留。面板状态主题上`type=RESPONSE`的报文是READ_PANEL_STATUS回包，只写命令日志，不进入业务投影。[PahoMqttGateway.java](../backend/src/main/java/com/smartpatch/panel/mqtt/PahoMqttGateway.java)、[MqttMessageProcessor.java](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)。
3. 正式控制：业务服务 → 命令/等待集合/映射目标准备 → Gateway → 协议完成主题 → 状态或超时。旧通用commands/run、cancel已返回410，不能作为控制入口。[NmsCommandDispatchService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsCommandDispatchService.java)、[CommandActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java)。
4. SNMP：已配置资产 → 采集接口/MAC → 唯一物理绑定 → MAC分析和交换机端口变化诊断。VCT另走 CLI worker，不用SNMP模拟检测。[NmsSnmpPollingService.java](../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)、[NmsVctWorker.java](../backend/src/main/java/com/smartpatch/panel/service/vct/NmsVctWorker.java)。
5. 规划：保存规划及PENDING → 提交后读取在线配线架观测 → 比对实测与期望 UID → 保存核验 → 推送变化。采集失败不回滚已保存的规划。[PlannedLinkVerificationWorker.java](../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationWorker.java)。
6. Excel：预校验保存为有TTL和容量上限的进程内预览；提交先原子占用importId，再按行事务执行，整批可部分成功。CAD：Backend 在 PostgreSQL 事务内保存任务和规则快照，按 FIFO 原子领取一个执行记录。FastAPI 以共享目录文件锁约束单任务进程组，并通过执行令牌隔离进度、心跳、原图和派生文件。识别只生成候选。复核保存按最终楼层更新自动编号。发布事务只写入所选楼层的已确认房间和点位，允许只更新底图。同一任务按楼层范围处理图框，转换器按源文件和处理版本复用展开索引及已完成图框。图框预览只读。首次多层识别可按已配准的完整楼层分批入库和复核，最终汇总只追加未入库图框。已有工作区重新识别走差异采纳。楼层匹配、点位归属、编号和分级确认在 Backend 的同一版本草稿中预演。管理员在 Spring 复核事务中按任务锁和版本删除单项、清理依赖并审计，保留原始识别批次。正式发布另行校验并在一个数据库事务中完成。[候选生命周期](decisions/ADR-035-cad-candidate-lifecycle.md)。[TemplateExcelImportService.java](../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)、[CadImportService.java](../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)。
7. 报表：ReportController区分当前存量或期间事件语义；页面冻结最近成功请求的类型与筛选供展示、XLSX导出和分页下钻复用，并拒绝用已变更的输入解释旧结果。当前存量不接受日期；命令和端口告警使用各自事件时间。[ReportController.java](../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)、[ReportCenterPage.vue](../frontend/src/pages/ReportCenterPage.vue)。

工单分配、处理、关闭及告警转工单由WorkOrderActionService在事务内更新状态与日志；告警转工单锁定告警行以避免并发重复。MQTT/CLI外部副作用不能靠数据库回滚撤回；正式控制入口分别定义失败与超时边界。完整缺口与处置入口见[TASK_BOARD](TASK_BOARD.md)。

DTU 参数下发只按租户广播（v3没有对单台DTU下发配置的指令），统一使用独立任务事务。先提交任务、目标、尝试及底层广播操作，再由 Backend 调用 MQTT Gateway。入站处理在同一事务记录报文及关联结果，BROADCAST_CONFIG回包由V8触发器投影到尝试，`success=true`且`error_code=1011`的幂等跳过记为未知并保留错误码。后台依据持久化截止时间处理等待和重启遗留，不重放不确定发布。任务创建使用租户级事务锁，设备并发由数据库唯一索引保护；现行任务只允许租户广播。定向重试路由保留并返回 409。 [接口与执行判据](INTERFACES.md#dtu-config-tasks)

<a id="mqtt-v3"></a>
## MQTT 协议 v3 适配

协议源为v3。方案取舍见[适配方案](SPP-mqtt-v3-design.md)，主题、载荷和命令契约见[INTERFACES](INTERFACES.md#mqtt)，身份与状态含义见[DOMAIN_MODEL](DOMAIN_MODEL.md#edge)，决定见[ADR-036](decisions/ADR-036-mqtt-protocol-v3.md)。

| 组件 | v3下的职责 |
|---|---|
| [MqttProtocolValidator](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java) | 校验信封、主题和载荷分支。`network_type`含cellular并兼容旧固件的4g/5g；错误码白名单含1008；失败回包允许空对象result和缺省error_code，以`success`为准；BROADCAST_CONFIG的`success=true`+`1011`是幂等跳过；面板状态主题上的RESPONSE必须是READ_PANEL_STATUS；address、position和数量上限为247；panel_id只校验非空、长度不超过128、不含`/`、`+`、`#`和空白 |
| [JumperUid](../backend/src/main/java/com/smartpatch/panel/mqtt/JumperUid.java) | 12位卡号或16位UID的有效性、录入归一化（去空白、转大写）和按后12位硬件卡号的等价比较，供规划核验、机柜RFID、映射同步和入站处理共用 |
| [MqttMessageProcessor](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java) | 入站投影。端口快照按单口隔离：`ILLEGAL`带UID判已连接并保留卡号，空UID判物理断开并作为可信采样；`UNKNOWN`、`DISCONNECTED`带UID或`CONNECTED`缺UID判未知，不覆盖为拔出或空闲。READ_PANEL_STATUS回包按original_msg_id、租户、DTU关联查询命令并写command_logs。告警解除按实测卡号等于已应用期望，无卡只在无已应用期望时解除 |
| [MqttStatusCommandTracker](../backend/src/main/java/com/smartpatch/panel/mqtt/MqttStatusCommandTracker.java) | 四类查询仍由各自状态主题的STATUS采样完成，同一DTU同种查询只允许一个在途；READ_PANEL_STATUS回包不进入等待集合，不提前完成查询 |
| [DtuConfigTaskService](../backend/src/main/java/com/smartpatch/panel/service/DtuConfigTaskService.java) | 只创建按租户广播的任务。`scope=SELECTED`返回400，重试预览和重试返回409；历史任务、尝试记录和定向实现保留 |
| [DtuFirmwarePackageService](../backend/src/main/java/com/smartpatch/panel/service/DtuFirmwarePackageService.java) | 只接受`.tar.gz`。流式落盘并计算整包SHA-256，读取包内`firmware/firmware.json`的版本；扫描受累计字节数、条目数和清单大小限制，被拒或解析失败时删除已落盘文件 |

资产身份仍由DTU + address决定，panel_id只用于通信。同一DTU上panel_id与address的对应关系和建档值不一致时，该条观测不更新状态，原报文留在收件箱。READ_PANEL_STATUS回包只作证据而不完成查询，是因为映射预览要求查询发布之后的新鲜STATUS采样，回包提前完成会让随后的周期上报被当成旧回包。事务边界不变：入站在收件箱事务内完成校验和投影；配置任务先提交任务再发布；固件包是文件系统副作用，发生在数据库事务之外，由服务在失败时自行清理。

## 页面与实时读取

菜单与浏览器交互见 [FRONTEND_UI](FRONTEND_UI.md)，路由以 [index.ts](../frontend/src/router/index.ts) 和 AdminLayout 为准。

全局主题在 [theme.css](../frontend/src/styles/theme.css) 定义。侧栏和工作台按账号与页面记忆浏览器内的布局。机柜、端口与楼层页面复用 [WorkbenchLayout](../frontend/src/components/WorkbenchLayout.vue) 分配导航、画布及详情空间。实施阶段、组件约定与浏览器回归入口统一见[前端 UI 设计与实施](FRONTEND_UI.md)。

端口概览以认证SSE接收失效通知再重读REST；机柜/告警WebSocket先通过认证REST取得30秒一次性票据，再在握手时消费票据并建立用户Principal。每条连接独立申请，前端 POST 防重仅对一次性票据申请例外。票据存于Backend进程内，因此当前单实例拓扑下有效；若Backend改为多实例，必须先改为共享或可验证票据。DTU/CAD/扫描/VCT仍使用轮询。具体契约见[INTERFACES认证](INTERFACES.md#auth)。Three.js 运营场景按层叠放正式底图，层距和各层缩放仅用于展示。2D 视图与楼栋工作台共享百分比坐标、配准和标记组件。[大屏设计](changes/2026-11-30-operations-screen.md)

## 部署拓扑

云端 Compose 由 Frontend/Nginx 提供同站页面、API、上传和实时通道。Backend 仅等待 PostgreSQL 和 Redis。SPP 与 DTU 独立接入 Broker，Mosquitto 有独立的 Compose 项目。CAD converter 独立启动和恢复，Backend 可先提供业务 API 并接收 MQTT。Nginx 等待 Backend 完成应用初始化，并在 Compose 更新 Backend 时重新启动以解析新实例。开发时 Vite 代理到 Backend，同时运行相同的 CAD HTTP 服务。[部署步骤](DEPLOYMENT.md) · [运行配置](INTERFACES.md#config)

[LocalStorageService.java](../backend/src/main/java/com/smartpatch/panel/service/impl/LocalStorageService.java)是唯一实际文件实现，Compose挂载Backend与转换器共享的上传目录。V1 起始迁移包含旧 NMS 关系与推断实际链路表的退役处理，增量按运行目录执行。SNMP 采集独立更新交换机观测与变化记录。真实部署、备份恢复和设备验收边界见[TASK_BOARD](TASK_BOARD.md#blocked)。

### SPP 运维执行边界

定时轮询、立即采集和扫描继续使用同一个 SNMP 适配与绑定服务。PostgreSQL 事务锁阻止同一交换机并发采集。扫描结果、MAC 快照及目标成功状态在一次事务提交，避免扫描与监控各写一套观测事实。批次汇总按持久化目标更新；服务重启将未完成状态转为可人工重试的未知结果。

VCT 继续使用独立 CLI 队列和厂商适配器。数据库防止同一交换机并发检测；执行前复查目标身份、接口、地址、协议、端口和 SSH 指纹。后台不重复执行结果不确定的任务。客户端串行轮询只负责读取状态，不影响后台执行。

## 设备通信与主动运维

归属丢失的根因在 REGISTER 写入链。旧实现先停用该 DTU 的全部映射，再启用本次返回的设备。离线设备漏报后，端口导航按 active 过滤，已登记设备就被列入未归属。管理端迁移另有使用已撤销冲突键的问题。现行处理器只更新实际收到且身份一致的记录。管理端显式迁移沿用原设备主键，清空待重新确认的管理口和位置，冲突整体回滚。历史停用行需要结合原报文和迁移记录核实。

[PanelMonitoring](../backend/src/main/java/com/smartpatch/panel/service/PanelMonitoring.java) 同时供 DTU 监控、端口管理和级联分析读取。每个 DTU 的单管理口共用告警键 BUS:{id}:1。旧分口记录保留，新监控按控制器汇总。上级离线时停止产生下级新通知，上级证据记录下挂设备。已有下级异常等待有效观测，再判断恢复。设备处于未知或不可达时不自动恢复。已确认全在线、全离线、部分在线、存在未知、无关联分别显示。未登记管理口的设备同样按实测通信统计。大屏批量按控制器读取，按 position 排序，CascadeMonitor 以 CASCADE 加控制器主键核对数量、位置缺报、重复和越界，故障边界在同一条总线上判断。REGISTER 提交后复核控制器。出现离线汇总或活跃告警时，DTU_STATUS、PANEL_STATUS 提交后也复核。两种路径与定时检查复用相同判断。配线架资产删除在事务中检查余下设备并解除已消失的故障。DTU 在线且下联全部离线时，DTU_PORT_OFFLINE 按总线发严重告警。包含仅一台下联、全部注册缺报和已确认的运行离线。无法确认完整物理顺序时不指定首台资产。有效的 RS-485 状态只参与排查建议。配线架全在线时，新的 error 触发 RS485_STATUS_ERROR 警告，样本过期不作为恢复证据。当前总线故障使用相同的合并键，范围及级别随证据更新。

先对完整位置序列分析级联中断。末端连续至少两台离线且前段全部在线时，CASCADE_INTERRUPTED 严重告警按总线合并，涵盖注册缺报与运行离线。相同缺报不再另发数量告警，独立的超量上报仍需核对。剩余一台末端离线时原告警降为 PANEL_OFFLINE，全部恢复后解除。若下游重新在线而中间位置仍注册缺报，则转由级联核对跟踪。注册在线证据沿用五分钟窗口，位置映射可靠时，缺失位置按离线提示，直至新观测接替。物理定位采用 REGISTER 和配线架 STATUS 上报的 position。数量匹配时，仅编号跳号或重复给出页面提示，不触发 DTU_PANEL_MISMATCH。仅位置从 1 连续、唯一、与已知配置数量一致且有正常前缀和多个离线尾端时给出疑似边界。中间单点、非连续或顺序未知分别降级。运行缺报按实际成员、汇总与逐台状态核对。通信地址不参与位置判断。旧地址告警在控制器在线、数量和位置核实且无未知状态时随复核恢复。拓扑变化保留给人工确认，频繁通信变化在稳定五分钟且有新心跳后恢复。

交换机沿用同一个 SNMP4J 采集器。周期与 Trap 复查共用队列，两个工作线程、32 个等待位，队满后下次调度重读到期目标。出队后在 PostgreSQL 事务锁内再次检查到期条件，手工扫描共用设备锁。采集与 MAC 分析使用独立调度线程，提交后合并触发分析，原周期作为补偿。手工入口沿用原权限和审计。SNMP4J 解码后由 TrapDecoder 提取标准语义和有序变量，SwitchTrapReceiver 通过 512 位队列异步校验来源。未通过校验只计数，受管来源的汇总、逐包明细与复查安排同事务写入，未知通知仅归档。已知事件保留整机复查。带正 ifIndex 的 LINK_UP/DOWN 额外通过同一采集队列与设备锁发起单端口 GET，仅记入 Trap，不更新整机、端口快照或 FDB 新鲜度。

LinkEventCorrelationService 在事务提交后合并变更，2 秒调度受影响规划及交换机，30 秒全量补偿，使用 PostgreSQL 事务锁互斥。LinkHealthService 根据当前版本、RFID 有效期、panel_runtime、完整 SNMP 快照、MAC 事件和 VCT 计算只读状态。LinkAlarmCorrelationService 调用 MonitorAlerts 和原生命周期，主告警按类型、规划与版本去重。不存在自动端口禁用、MAC 策略下发或自动 VCT。

[SwitchDiagnostics](../backend/src/main/java/com/smartpatch/panel/service/SwitchDiagnostics.java) 按新鲜完整观测分析端口，接入口按显式策略和规划基线判断。普通终端、打印机、摄像头和门禁的变化与超限要求前一次有效样本也支持判断。上联、AP、合法级联电话、下级交换机和虚拟化场景不套用单终端规则。未设策略按观察处理。预留端口有终端单独提示。漂移和震荡区分客户与已知 VLAN，同时多点可形成漂移，不能按端口编号排序推断迁移次数。未观测到基线 MAC 只登记观察事件，可能是表老化。LLDP 桥接能力、唯一接口名和已登记名称比对仅提供线索，无法凭 MAC 数量判定私接或检测隐藏在 NAT 后的终端。

统一使用 NmsAlertLifecycleService 保存事件、合并、通知和恢复。对当前规划端口提取机柜、配线架端口、信息点及房间，关联同一物理端口和观测附近的 RFID 跳线事实。缺失事件不能证明跳线未动。VCT 入口仍需原有权限、端口核对和人工风险确认。见[部署与准入](DEPLOYMENT.md#monitoring)。

## 网络拓扑

`TopologyQueryService` 使用 PostgreSQL 只读可重复读事务组合 V21 资产、link_endpoints、link_port_observations、同版诊断和 panel_runtime。拓扑无独立布线台账。LLDP 邻居随现有 switch_metrics 快照保存，按本地端口 ID 唯一匹配接口名或描述，不能用 LLDP 本地编号直接代替 ifIndex。交换机合并需要同客户、双向名称和端口相符。AP 仅用 MAC 类型 chassis 与 AC 的 WTP 标识精确比对，多个候选不指定上联。

`CapwapAssociationProvider` 在 switchScheduler 周期读取单个 AC，轮次完成后延迟 60 秒，快照自轮次开始有效 120 秒，采集失败清空。图查询只读进程内快照。多实例各自采集，重启不保留关联历史。详见[接口](INTERFACES.md#网络拓扑)。

## 接入采集与展示

AccessController 在写事务内检查关系、版本和循环，历史由数据库触发器记录。AccessPolling 通过独立 accessScheduler 调度，只读网络请求在事务外执行。持久化阶段按来源版本复核，同事务更新样本和变化事件。重点标识经 MonitorAlerts 接入原告警及工单流程。TopologyQueryService 按需融合登记、交换机、AC 和 FDB 快照。读取拓扑不触发现场采集。

## 多机柜读写路径

[归属模型](DOMAIN_MODEL.md#多机柜归属与规划)由 PostgreSQL 视图统一派生。RackDomainController 在机柜行锁内批量校验、变更、审计并安排提交后通知。现有账号按角色及一级菜单授权，机柜表无独立客户列。rack_customers 汇总 MQTT 资产、NMS 客户编码和人工关联作为冲突证据。空柜可配置，客户冲突拒绝。人工配置要求 DTU 已上架，与目标柜同楼栋。

RackController 按一次可重复读事务组装多个 RackVisualizationService 快照。PortTopologyService 锁定活动规划、按端口主键顺序校验双方设备、物理位置和占用，并锁定所选信息点。端点变更取新旧两端机柜并集，由 RackEventPublisher 在提交后通知。DeviceController 统一处理两个位置更新入口。RackDeletionGuard 覆盖机柜及上级空间删除。

普通架（含符合[端口规则](DOMAIN_MODEL.md#运行-schema)的自定义架）通过 PortTopologyService 共用手工及静态规划校验，人工确认在事务内保存、审计，提交后通知涉及机柜。普通架不参加设备核验和映射，同一规划从电子架移到普通架时移除旧核验记录，不操作设备侧映射。电子架实控核验沿用 PlannedLinkVerificationService 和 Worker，映射沿用 NmsMappingSyncService。全量按真实 DTU 活动面板映射统计，包括未上架目标。管理域无下发语义。交换机采集、Trap、MAC、VCT 独立运行。link_endpoints 生成新事件定位，按原有事件键去重。页面按链路 ID 联动核验与健康详情。

## MIB-01 采集边界

Snmp4jNmsSwitchCollector 继续拥有 transport、凭据和 WALK 游标。MibTables 按整段索引组合列。IF、FDB、VLAN、LLDP、ENTITY、IP 各自保留可用性。v1/v2c 沿用 GETNEXT、每列 32768 行上限、总时限和重复游标保护。附加域按列检查时间预算，单列仍受总时限限制。SwitchPollScheduler 及 AccessPolling 各自复用原有队列。MibEvidence 在来源校验通过的采样事务内批量写邻居，旧记录按 app.nms.mac-days 清理。

设备每轮用当前接口重建绑定，默认逻辑实例的 ENTITY 端口引用只接受指向 ifIndex 的 RowPointer。名称候选冲突或多个接口争用同一配置端口时不绑定。监控复用原有角色、事件和宽限期，补相邻完整轮次、覆盖范围、agent 时钟及邻居角色校验。[模型](DOMAIN_MODEL.md#标准-mib-证据) · [实施证据](changes/2026-12-21-mib.md)

## 机柜动态更新与采集

PortOverviewRealtimeService 在提交后按活动面板实际位置通知机柜。心跳只更新摘要。单柜 rackVisualization 和多柜 RackCollaboration 合并观测事件后读取 port-statuses、planned-links，按标识更新对象。结构变化和重连重新校准快照，失败保留已有画布。多柜按可见柜订阅并按链路 ID 去重。

NmsMappingSyncService 通过原命令服务和 MqttStatusCommandTracker 发起查询。服务端在预览和确认时都检查最新面板上报与已采纳物理观测。设备控制行锁、预览消费记录和映射版本用于并发检查。MQTT 在数据库事务期间发布，事务无法撤回已发指令。失联时先查命令与设备结果，不自动重发。
