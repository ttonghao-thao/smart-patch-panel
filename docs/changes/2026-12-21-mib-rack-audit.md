# MIB-02 / MR-03 审核与整改

基线 e7ce376，沿用 V34。计划先核对 T01–T15 的采集、关联、告警和查询，再检查单柜、协同与级联，最后以独立数据库全量测试、前端构建、浏览器回归和远端 SHA 收口。

## 标准 MIB 逐项复审

对照[设计及验收用例](../SPP-standard-MIB-extension-design.md)，复查[首轮实施证据](2026-12-21-mib.md)。下表区分代码保护与可执行证据。现场设备、生产副本和高负载另验。

| 用例 | 代码结论与本轮处理 | 本地验证入口 |
|---|---|---|
| T01 | BRIDGE 按桥端口映射 ifIndex，按完整后缀合并列。IF 成功后桥映射失败仍保留独立接口观测，附带失败阶段 | Snmp4jNmsSwitchCollectorTest、MibTablesTest |
| T02 | Q 表独立 FDB 只取唯一 VLAN，共享时保留候选。畸形 VLAN 索引降为不完整，避免残余单值误归属。位图高位对应首端口 | MibTablesTest |
| T03 | 最多 32 个指定上下文。100 成功、200 超时只保留成功观测，覆盖不完整，扫描目标 UNKNOWN | Snmp4jNmsSwitchCollectorTest、NmsSnmpPollingServiceTest |
| T04 | 动态记录按 learned 筛选，状态缺失仅作候选。修复动态记录端口为 0 时仍可判失、不同 VLAN 合计超限。新样本要求同域同 VLAN 连续两次超限并排除本地管理位地址，域不明的设备需要补配置才能形成该告警 | MibTablesTest、LinkHealthPostgresTest.overLimitRequiresTwoSamplesInOneConfirmedScope |
| T05 | 无授权网关时 FDB 与规划仍可读。扫描管理 IP 保留原字段，缺少终端证据显示未获取 | SppOperationsPostgresTest、verify-mib.mjs |
| T06 | 新旧表按接口和 IP 去重。缺失类型、状态或无效邻居不再作为有效条目。保留 IPv6 接口、来源及 stale 证据 | MibTablesTest、LinkHealthPostgresTest |
| T07 | 按客户、域、确定 VLAN、MAC 和时间窗关联。客户为空只允许同源。新增加失败轮次后撤下当前观测、保留历史端口与邻居行的断言 | LinkHealthPostgresTest.scopedGatewayEvidenceIsTimeBoundAndNeverRewritesLedger |
| T08 | LLDP 本地号不作 ifIndex。每轮预建本端索引，避免逐邻居扫描全部接口。按 subtype、别名、接口 MAC、名称及唯一 ENTITY 证据解析，歧义保留未定位。双向归并从设备名改为同一明确客户、双向 MAC 型 Chassis ID 和接口名型 Port ID。其他身份保留单向发现 | Snmp4jNmsSwitchCollectorTest、MibTablesTest、LinkHealthPostgresTest |
| T09 | 无名称的桥邻居同样标记上联。聚合逻辑口不绑定物理端口，互证前不合并节点。保留各位置候选，环路按路径集合处理 | NmsSwitchPortBindingServiceTest、LinkHealthPostgresTest、networkTopology.test.ts |
| T10 | 核查 AccessPolling 与 TopologyQueryService，FDB 多 MAC 只给候选，STA 要求有效无线来源。电话和 NAT 仅依登记或实际下游证据，未验证真实流量 | LinkHealthPostgresTest、networkTopology.test.ts |
| T11 | 复用跨柜实际位置、实控与直连规划。补齐远端规划端口显示和占用识别，未改 DTU 归属 | MultiRackPostgresTest、rackWorkbench.test.ts、rack-visualization.pw.ts |
| T12 | 接口完整时 FDB 超时不再丢失 IF。最近尝试不等于成功轮次时不再显示当前记录。设备身份变化或时间回退中断判失比较。绑定依本轮数据重建 | LinkHealthPostgresTest、MibTablesTest、NmsSwitchPortBindingServiceTest |
| T13 | 登记 MAC 差异、同域 IP 冲突保留来源及复核入口。采集不写规划 | LinkHealthPostgresTest、MibEvidence.vue |
| T14 | 扫描结果新增可选 endpointIp 精确过滤。CSV 保持旧 ip_address，分列导出管理地址和终端 IP。登录后验证管理 IP 不命中、终端 IP 命中及文件实际内容 | SppOperationsPostgresTest、FinalSchemaBaselineTest、verify-mib.mjs |
| T15 | 沿用全局角色、只读 SNMP、单设备锁、WALK 行数、游标及时间限制。策略 UI 增加 128 对映射上限与 VLAN 十进制校验。客户限制用于证据关联，系统没有按登录账号划分客户可见范围 | MonitoringPostgresTest、Snmp4jNmsSwitchCollectorTest、mib.test.ts |

## 机柜复审

- 沿 [RackPage](../../frontend/src/pages/RackPage.vue) → RackWorkbench → RackCanvas 核对真实 U 位、安装比例、空位、样张、正背面、拖动、滚动、连线测量和只读权限。单柜保留设备布局与显示机柜。规划对端展示业务设备编码与端口号，避免显示数据库主键。
- 协同用相同 px/U 显示完整柜体，按最大容量适配，优先纳入跨柜对端。移除紧凑和上次缩放恢复，保留图层、排序、放大、翻面和定位。多柜多于视口宽度可平移。名称、编码和位置来自快照及域目录，同名不做匹配键。
- 原有跨柜端口不在本柜设备列表时，提示可能缺失。改读规划对端字段，并在各柜共享下一端目标类型。缩窄侧栏时下拉分行。过期或权限变化关闭规划弹窗，弹窗确认后再次检查可写状态，信息点查询丢弃旧响应。
- 级联移除右侧说明区，保留管理入口。按 PanelMonitoring 返回的顺序、状态及 CascadeMonitor 边界显示。无确认顺序不画链，未上架不猜 U 位。未改 MQTT、RFID、下发流程及柜体资产。
- 后端复核 RackDomainController、RackVisualizationService、PortTopologyService、设备放置和移除保护。跨柜锚点、端口互斥、直连、权限、移柜与实际核验仍用[多柜合同](2026-12-20-multi-rack.md)。交换机互联规划 MR-02 仍独立。

## 真实设备待验

1. H3C、Huawei、Cisco 各选授权型号和固件，核对 CLI 与 IF、FDB、共享 VLAN、ARP/NDP、ENTITY 和 LLDP 的原始索引。特别检查 Cisco 指定上下文部分失败、无权限返回、设备重启及堆叠漂移。
2. 多级交换机、LAG、环路、电话串接、NAT、AP 桥接与 AC 隧道，检查候选、告警与恢复。核实大表 WALK、慢设备和定时任务并发下的耗时与覆盖。
3. 现场同名机柜、真实样张与安装耳、跨柜跳线和直连，核对实际端口。对照 DTU 上报 position、缺报、断链重连、故障边界、RFID 和 7.11 设备响应。独立复核 Trap 和 VCT。
4. 生产等效副本仍需核对 V34 升级、旧扫描导出、真实数据量与恢复。此次没有生产部署或真实设备操作。

## 本地回归与恢复

- 独立 PostgreSQL 16.9，SQL 空库顺序执行 V1–V34。每轮 SPP、RFID、CAD 分库。使用仓库 Maven 缓存离线运行 clean test，Maven 与 check-backend-tests.py --minimum 663 均为 126 套件、663 项、失败 0、错误 0、跳过 0。新增 5 项，LinkHealthPostgresTest 下限 17。
- 前端 npm test 共 28 文件 176 项通过，npm run build 通过，Rollup 有第三方注释和大分块提示。rack-visualization、link-health、device-snmp 使用 Playwright 接口夹具，三视口 27 项通过，另 3 项旧版基准截图按原条件跳过。双柜检查真实 DOM 热区与线端误差小于 2 CSS px，覆盖同名三柜切双柜、刷新失败关闭规划、级联顺序未知和疑似边界。
- [MIB 浏览器脚本](../../frontend/scripts/verify-mib.mjs) 按[隔离环境步骤](2026-12-21-mib.md)运行，同一份新空库一次导入[验收数据](../../frontend/e2e/fixtures/mib-evidence.sql)。Spring Boot 与 Vite 实际登录，1366×768、1440×900、1920×1080 逐一检查扫描结果过滤、CSV 下载、IP 反查、拓扑、信息点、端口和能力。无真实设备通信。
- 复跑中修正了新增测试缺少事务、重用 SPP 测试库导致主键冲突、邻居来源失效后错误期待即时 IP 仍可查询、隐藏复选框点击超时及双柜切换后旧数量断言。最终测试使用独立库及可见控件。PowerShell 不可用，仓库治理按脚本规则本地核对。远端 CI 由用户离线确认。
