# SPP 基于标准 MIB 的终端识别与物理/逻辑拓扑增强设计

- 目标仓库：`ttonghao-thao/smart-patch-panel`
- 基准分支：`fix/cad-recognition-audit`
- 编制日期：2026-12-21
- 用途：提交 Codex 进行代码核查、增量设计、实施、测试和验收
- 定位：智能布线与接入关系管理；不是建设完整交换机 NMS

## 1. 目标与边界

SPP 以机柜、交换机物理端口、电子/普通配线架、信息点及真实接入设备为核心对象。通过标准 SNMP MIB 获取网络观测证据，将二层 MAC 转发、三层 IP 邻居、LLDP 邻接及无线关联与已维护的物理台账关联，实现“从终端查位置、从信息点查设备、从设备查上下游、从计划链路查实际证据”。

本期建设目标：

1. 完善跨厂商交换机及接口身份，稳定映射 SNMP 接口与 SPP 实际端口。
2. 获取更完整的 MAC、VLAN、IPv4/IPv6、邻居设备与端口信息，建立可追溯的终端身份与接入位置。
3. 区分直接接入、经过 AP/电话/交换机等桥接、路由/NAT、无线隧道、未知等情况，避免将所有 FDB MAC 当作直连设备。
4. 在现有机柜、信息点、MAC 监控和网络拓扑页面呈现证据、时效、冲突和未知状态；将布线台账与动态观测分离。
5. 标准 MIB 优先，按设备探测能力；仅对访问上下文、索引等必要差异进行轻量适配，不按厂商重复建设采集器。

明确不做：交换机配置下发、VLAN 配置变更、自动启停端口、路由协议管理、全量性能容量平台、全网自动扫描、替换现有 Trap/SSH/VCT、未经确认自动改写布线台账。不要求本期实现所有私有 MIB 或所有型号兼容。既有交换机运维能力保留。

## 2. 现状及增量改造原则

以下结论来自指定分支关键 Java 文件核查，实施前以最新 HEAD、数据库迁移及实际测试为准；不是现场验证结论。

| 现有模块/对象 | 已有能力 | 增量改造 |
|---|---|---|
| `service/snmp/Snmp4jNmsSwitchCollector.java` | SNMP4J，v1/v2c，sysName/sysDescr/sysObjectID、IF-MIB、Q-BRIDGE/BRIDGE FDB、部分 VLAN/接口地址、LLDP、性能与可配置健康指标；CAPWAP STA 表方法 | 抽取可组合的标准 MIB 表采集、类型化结果、能力探测；扩展 FDB 状态、VLAN 成员、IP 邻居、LLDP 管理地址、ENTITY |
| `NmsSnmpSnapshot` / `SnmpMacEntry` / `SnmpPortSnapshot` | 基础设备、端口、MAC 数据与 metrics | 向后兼容地扩展类型化观测对象；不要把所有身份关系永久塞进 metrics JSON |
| `NmsSnmpPollingService` | 轮询、保存端口/MAC/metrics、采集诊断、Trap 复核 | 复用调度与持久化事务；按采集域独立记录完整性；修复终端 IP 语义 |
| `nms_mib_profiles` | 已有 profile 引用和健康指标能力 | 复用并扩展上下文/能力配置；自动探测结果独立于人工配置 |
| `NmsSwitchPortBindingService` | SNMP 端口与 SPP `ports` 的匹配和重建 | 加入 ENTITY 端口映射、稳定身份、冲突处理，避免 ifIndex 变化导致错误绑定 |
| `NmsMacMonitoringService` | MAC 分析、策略、端口角色、迁移/漂移事件 | 复用现有角色和事件；加入网络域、VLAN、拓扑和采集完整性约束 |
| `topology/TopologyQueryService`、`TopologySql`、`NetworkTopologyController` | 已有计划链路、LLDP、MAC、无线及接入拓扑查询 | 扩展现有图，不另建平行拓扑系统；增加 IP、VLAN、证据来源、冲突、非直连关系 |
| `topology/AccessPolling`、`CapwapAssociationProvider`、`WirelessAssociationProvider` | 接入设备配置/采集与无线关联来源 | 优先复用接入设备模型和采集任务，接入三层网关/ARP/NDP 数据；统一网络设备观测接口 |
| `planned_port_links`、`ports`、`info_points`、`info_point_profiles`、`link_health_states`、`rack_link_locations` | 计划链路与物理位置、链路健康、信息点类型 | 保持现有权威来源；关联动态证据，不反向覆盖台账 |
| `nms_switch_ports`、`nms_mac_snapshots`、`scan_results`、`switch_metrics` | 现有观测和历史记录 | 扩展或复用表，保留历史及 API 兼容性 |
| `frontend/src/pages/NetworkTopologyPage.vue`、`NmsMacMonitorPage.vue`、`NmsSwitchOpsPage.vue`、`components/topology/TopologyCanvas.vue` | 现有页面与拓扑组件 | 增量增加终端身份与证据交互，不新建同用途页面 |

已确认的重要缺口：

- `SnmpMacEntry` 当前字段为 `ifIndex/macAddress/vlanId`，没有终端 IP。采集器读到的 `ipAdEntIfIndex` 是交换机自身 IPv4 接口地址映射，不是终端 ARP 表。
- `NmsSnmpPollingService.insertMacSnapshot` 将 `switchRow.get("mgmt_ip")` 写入 `scan_results.ip_address`；历史字段是管理 IP，不得直接改名或迁移为终端 IP。
- 当前 Q-BRIDGE 路径识别 FDB ID 对应单一 VLAN 才填 VLAN；共享 FDB 时为空，不能把 FDB ID 当 VLAN ID。需保留完整候选范围并记录 FDB 状态。
- LLDP 当前已有邻居名、Chassis ID、远端端口、能力等，采用本地端口标识匹配，尚需管理地址、端口 ID subtype、双向证据及映射兜底。
- 目前整体快照 `complete/partial` 不足以描述 FDB、VLAN、IP、LLDP 各自的成功范围；需要区分，尤其不能因选读表失败产生 MAC 消失告警。

## 3. 总体架构

```text
已授权的接入交换机/汇聚交换机/三层网关/AC/AP（按角色启用）
                         │ SNMP GET / WALK / GETBULK；既有 Trap 触发复核
                         ▼
现有 SNMP4J transport + 调度 + 凭据管理 + MIB profile
                         │
                 MIB 能力探测与上下文策略
                         │
      ┌─────────┬──────────┬──────────┬───────────┐
      IF/ENTITY   BRIDGE/Q     IP-MIB     LLDP/CAPWAP
      接口身份    MAC/VLAN     IP邻居     邻接/STA
      └─────────┴──────────┴──────────┴───────────┘
                         ▼
       类型化观测 + 分域完整性 + 时间/来源/网络域
                         ▼
  端口映射 ── 终端身份关联 ── 接入路径/邻居关系解析
                         │
              现有物理台账 + RFID/DTU 证据
                         ▼
      机柜管理 / 信息点 / MAC监控 / 全局拓扑 / 告警
```

所有网络设备关系按证据归一化。设备角色与采集协议分离：同一三层交换机可以同时作为接入交换机与 ARP 数据源，不重复创建资产；独立路由器、AC/AP 使用既有接入设备模型，不强制成为 SWITCH 类型。DTU 管理范围、机柜归属是物理管理关系，不能直接作为 VLAN/VRF 网络域。

## 4. 标准 MIB 采集目录

优先级 P0 为本期核心验收，P1 为后续增强或非阻塞项。OID 均为数值根/列 OID；标量应按规则使用 `.0`，表列须按标准 INDEX 解析，不能默认末尾整数等于 ifIndex。使用当前 SNMP4J 实现，不要求引入一套大型 MIB 编译平台；可将标准对象定义为版本化代码或配置目录。

| 优先级 | MIB / 对象 | OID | 数据与用途 |
|---|---|---|---|
| P0 | SNMPv2-MIB system | `1.3.6.1.2.1.1` | sysName、sysDescr、sysObjectID、sysUpTime；识别 agent 与重启/时间变化 |
| P0 | IF-MIB ifTable / ifXTable | `1.3.6.1.2.1.2.2` / `1.3.6.1.2.1.31.1.1` | ifIndex、ifName、ifDescr、ifAlias、ifType、ifPhysAddress、admin/oper、ifHighSpeed；区分物理、逻辑及聚合接口 |
| P0 | IF-MIB ifStackTable | `1.3.6.1.2.1.31.1.2` | 接口层次关系，辅助判别逻辑接口；不可保证提供完整 LAG/VLAN 映射 |
| P0 | BRIDGE-MIB dot1dBaseBridgeAddress | `1.3.6.1.2.1.17.1.1.0` | 网桥自身 MAC，不等于每个接口 MAC |
| P0 | BRIDGE-MIB dot1dBasePortIfIndex | `1.3.6.1.2.1.17.1.4.1.2` | Bridge Port → ifIndex |
| P0 | BRIDGE-MIB dot1dTpFdbTable | `1.3.6.1.2.1.17.4.3` | MAC、Bridge Port、FDB 状态；仅代表转发/学习证据 |
| P0 | Q-BRIDGE-MIB dot1qTpFdbTable | `1.3.6.1.2.1.17.7.1.2.2` | FDB ID、MAC、Bridge Port、状态 |
| P0 | Q-BRIDGE-MIB dot1qVlanCurrentTable | `1.3.6.1.2.1.17.7.1.4.2` | VLAN 与 FDB ID、当前出端口与无标签端口 |
| P0 | Q-BRIDGE-MIB dot1qVlanStaticTable | `1.3.6.1.2.1.17.7.1.4.3` | VLAN 名称、配置端口成员；与当前状态分开 |
| P0 | Q-BRIDGE-MIB dot1qPvid | `1.3.6.1.2.1.17.7.1.4.5.1.1` | Bridge Port PVID；不能将 PVID 等同于全部允许 VLAN |
| P0 | IP-MIB ipAddressTable / ipAddrTable | `1.3.6.1.2.1.4.34` / `1.3.6.1.2.1.4.20` | 本机 IPv4/IPv6 与接口映射；新表优先、旧表兼容 |
| P0 | IP-MIB ipNetToPhysicalTable | `1.3.6.1.2.1.4.35` | IPv4/IPv6 邻居：接口、地址、物理地址、类型、状态、更新时间 |
| P0 | IP-MIB ipNetToMediaTable | `1.3.6.1.2.1.4.22` | 旧 IPv4 ARP 映射；按地址族/上下文回退并去重 |
| P0 | LLDP-MIB lldpLocPortTable | `1.0.8802.1.1.2.1.3.7` | 本地 LLDP port number、Port ID subtype/ID/描述 |
| P0 | LLDP-MIB lldpRemTable | `1.0.8802.1.1.2.1.4.1` | 远端 Chassis、Port ID、名称、系统描述、能力支持/启用 |
| P0 | LLDP-MIB lldpRemManAddrTable | `1.0.8802.1.1.2.1.4.2` | 邻居管理地址，含地址族；可能不存在或不是唯一身份 |
| P0 | ENTITY-MIB entPhysicalTable | `1.3.6.1.2.1.47.1.1.1` | chassis/module/port 层次、厂商、型号、序列号、软硬件版本 |
| P0 | ENTITY-MIB entAliasMappingTable | `1.3.6.1.2.1.47.1.3.2` | 物理实体到接口的 RowPointer，支持时用于准确映射 |
| P0（复用） | CAPWAP-BASE-MIB capwapBaseStationWtpId | `1.3.6.1.2.1.196.1.2.5.1.2` | AC 下 STA 与 WTP/AP 关联；现有实现保留并完善作用域 |
| P1 | IEEE8023-LAG-MIB | `1.2.840.10006.300.43` | 聚合逻辑端口与成员，支持时消除路径误判 |
| P1 | BRIDGE-MIB dot1dStpPortTable | `1.3.6.1.2.1.17.2.15` | STP 端口状态（不保证覆盖全部实例）；仅作为拓扑证据 |
| P1 | POWER-ETHERNET-MIB | `1.3.6.1.2.1.105` | PoE 供电状态/功率预算，辅助 AP/电话/摄像机诊断；须验证端口映射 |

注意：表名与 OID 最终由 Codex 根据官方标准/本地可用 MIB 定义逐项核验，编写索引解析单测。标准对象存在不等于设备实现，也不等于设备开放访问权限。LLDP、CAPWAP、ENTITY 等可选能力缺失不阻断基础 MAC 采集。

## 5. 采集器与厂商兼容策略

### 5.1 标准化实现

在现有 `service/snmp` 包内渐进拆分（类名为建议，不强制）：`MibObjectRegistry`、`SnmpTableReader`、`MibCapabilityProbe`、`InterfaceCollector`、`BridgeFdbCollector`、`VlanCollector`、`IpNeighborCollector`、`LldpCollector`、`EntityInventoryCollector`。保留 `NmsSnmpSwitchCollector` 的兼容接口。AP/AC 关联复用 `WirelessAssociationProvider`。

- 统一 typed varbind 解码：OctetString MAC 按字节规范化，InetAddress 按地址族/长度处理，OID RowPointer 按引用对象解析，PortList 位图按高位起始的 Bridge Port 编号解析。
- 使用同一索引键连接表列，不能按返回行顺序拼接。处理 Q-BRIDGE 的复合索引和 TimeMark；不得只取最后一个 OID 子标识作为通用解析方案。
- GETBULK 可用于 v2c（或未来 v3），v1 使用 GETNEXT；设置有界行数、超时、总预算、分页/游标检测和重复 OID 防护。
- 保留现有请求生命周期、凭据管理、调度并发控制。SNMP v3 authPriv 为安全增强项：如果现有版本未支持，单独实施，不阻断本期 v1/v2c 兼容；不得声称已支持。

### 5.2 能力探测和上下文

按设备、SNMP context、采集域维护最近探测状态、探测时间、支持的列、失败原因、采集范围、有效 profile 和固件/身份变更标记。初次绑定、凭据/profile 更新、重启或软件变化后可触发重新探测。自动探测与人工策略分离，不能将超时或空表永久标记为不支持。

每个采集域（IF/FDB/VLAN/IP/LLDP/ENTITY/STA）单独返回：`SUCCESS_DATA`、`SUCCESS_EMPTY`、`PARTIAL`、`NOT_AVAILABLE`、`AUTH_ERROR`、`TIMEOUT`、`NOT_CONFIGURED`；另记录 `coverageComplete` 和覆盖上下文/VLAN 集合。SNMP noSuchObject/noSuchInstance 可能与访问视图有关，应注明无法区分不支持与不可见的情况。表不可用时保留旧数据并标识历史，不伪造空快照。

| 适配策略 | 处理方式 |
|---|---|
| H3C / Huawei / Cisco 默认 | 首先尝试统一标准对象与索引解析，不按品牌假设支持性 |
| Q-BRIDGE 可读 | 优先采集 VLAN→FDB 映射、FDB 状态和成员关系 |
| BRIDGE 回退 | 已知上下文范围内读取 Bridge Port→ifIndex 及 FDB；VLAN 不明确则保留未知 |
| 部分 Cisco Catalyst | 可配置并探测 VLAN community indexing（v1/v2c，如 `<community>@<vlan>`）；支持 v3 时按设备配置相应 context；必须记录每个 VLAN 覆盖情况 |
| VRF/多逻辑实例 | 通过已配置/可发现的 SNMP 上下文区分网络域；不能将默认 context 的 ARP 表声称为全部 VRF |
| 标准对象不可读 | 标记缺失；允许将来按 profile 启用最小必要的私有 OID；本期不把私有 MIB 作为核心功能前置条件 |

Cisco 的 VLAN 上下文枚举应来自已知 VLAN/配置范围或可用标准表；不存在可靠标准枚举时由管理员配置范围，不暴力遍历所有 VLAN。禁止记录明文 community、口令或包含凭据的完整目标字符串。

## 6. 数据模型与身份设计

先核对所有现有 Flyway 迁移、约束和相关 API，再决定复用或增加字段/表。以下为逻辑模型，名称是建议，不要求照搬建表。

| 模型 | 核心字段及约束 |
|---|---|
| 网络域 NetworkScope | customer/tenant、站点或管理员确认的二层域、VRF/三层域、context、VLAN；二层域与三层域关联显式配置/证据，不用 DTU 或机柜直接代替 |
| 采集运行及分域状态 | run_id、source_device_id、context、domain、started_at/finished_at、状态、coverage、diagnostic、fresh_until |
| 设备身份 | 已有资产 ID、管理地址、sysObjectID、sysName、bridge MAC、chassis/entity 型号/序列号及来源；堆叠设备允许多个 chassis |
| 接口观测 | source_device/context/ifIndex、ifName/ifAlias/ifType、ifPhysAddress、entity physical index、bridge port、逻辑/物理类型、绑定方法、观测时间 |
| FDB 观测 | run_id、source、bridge_port、ifIndex、物理端口绑定、MAC、FDB ID、VLAN/候选 VLAN、FDB 状态、scope、last_seen；在共享 FDB 下 VLAN 保持未知，不拆成多个确定观测 |
| VLAN 接口与成员 | scope、VLAN、FDB ID、Bridge Port、ifIndex、PVID、tagged/untagged、配置/当前来源 |
| IP 邻居观测 | source、L3 scope、context、ifIndex、IP family/address、MAC、neighbor type/state、采集时间及 agent 更新时间；一个 MAC 对应多个 IP |
| LLDP 邻居 | source、local port number、local ifIndex（可空）、remote chassis subtype/id、remote port subtype/id、sysName、sysDescr、capabilities、management addresses、观测时间 |
| 终端身份及位置投影 | 稳定内部 ID、scope、MAC/多 IP、设备类型及证据、直接/间接/未知、候选路径、首次/最后观测、时效、冲突标记；不将 IP 当唯一主键 |
| 关系证据 | 关联对象/边、证据类型、原始观测 ID、来源设备、observed_at、expires_at、确认状态、冲突原因 |

建议新增/扩展 `scan_results.switch_mgmt_ip` 语义字段，历史 `ip_address` 保留兼容并标注为交换机管理 IP；不把历史值回填成终端 IP。终端 IP 列表通过独立 IP 观测关联投影，前端与导出明确区分。历史无 IP 证据一律 UNKNOWN。迁移需可滚动发布，禁止破坏历史扫描数据、原有外键和客户隔离。

接口 ifIndex 仅在设备/context/agent 生命周期内有意义；重启、堆叠变更和固件升级后重新校验，优先 ENTITY 映射与明确的端口命名，匹配歧义不自动绑定。MAC 可能随机化、复用、被伪造；只能代表网络观测身份，不等于人员身份或永久硬件序列号。OUI 如后续接入 IEEE 注册库，只展示厂商线索，不推断确切型号和终端类型。

## 7. 关联算法（核心）

### 7.1 MAC 与 VLAN

1. 读取并校验 Bridge Port→ifIndex，映射至现有 SPP `ports`。
2. 读取 FDB 状态，区分 `learned`、`self`、`mgmt`、`invalid`、`other`；以 learned 为主要动态终端证据，排除 self/management/invalid 对终端统计的污染，静态或未知类保留单独证据。
3. Q-BRIDGE 用 FDB ID 关联同一实例的 VLAN；共享 FDB 保留候选 VLAN，并结合端口成员、网关域等证据缩小范围，无法唯一确定则未知。
4. BRIDGE 回退保留实际采集 VLAN context；只有具备明确上下文语义时才设置 VLAN，绝不将未知填为 1。
5. VLAN 成员和 PVID 不能单独证明端口是 access/trunk；同一 MAC 在多个上联端口出现是正常转发现象，不能直接判断迁移。

### 7.2 IP 与 MAC

配置已授权的三层网关作为补充数据源，优先 `ipNetToPhysicalTable`，兼容 IPv4 旧 ARP 表。交换机自身地址由 `ipAddressTable` 识别并单独展示；网关 IP 邻居表的 ifIndex 通常是三层逻辑接口，不直接映射信息点。

关联键为规范化 MAC + 可证明兼容的二层/三层网络域（VLAN/VRF/context 作为限定条件）+ 时间重叠。三层接口与 VLAN 的映射优先使用可验证的标准对象和已维护网络域配置；接口名称中的 VLAN 数字仅作提示。不可跨客户、不可跨不确定网络域进行 MAC 全局 JOIN。多个候选 IP 或位置均保留，不能强行选最新一个。

排除无效/不完整邻居、非单播 MAC 等不能作为端点的记录；保留 stale、static、proxy 等类别与状态，不能将它们等同当前在线。IPv6 link-local 需要保留接口作用域；同地址可在不同链路重复。IP 为空时显示“未获取”，不能填网关/交换机 IP。

```text
交换机 FDB:  VLAN100 / GE1/0/8 / MAC-A
三层网关:    VLAN100 对应的已确认 L3 域 / MAC-A / 192.168.100.28
物理台账:    GE1/0/8 → PP-08 → 信息点 A-208
关联结果:    MAC-A | 192.168.100.28 | VLAN100 | A-208（接入路径证据）
```

该结果不能单独证明 MAC-A 直接连接信息点，也不能证明所有跳线真实存在；仍需下述拓扑判定与 RFID/人工证据。

### 7.3 LLDP 及上下游拓扑

- LLDP 本地端口号≠ifIndex。根据 Port ID subtype、ifName/ifAlias/ifDescr、MAC、ENTITY 映射及唯一匹配证据解析；若多候选则保留未解析，不按相同数值直接连接。
- 对端身份优先使用 Chassis ID subtype+ID、远端 Port ID subtype+ID、管理 IP（辅助）、已登记设备身份及能力；sysName 不是唯一键。对端 LLDP Chassis ID 也不一定是 MAC。
- 双向 LLDP 且两端资产与端口均唯一匹配，可确认网络邻接；仅单向则标注单向发现。邻居的 advertised/ enabled capabilities 仅辅助分类，不把所有桥设备都当交换机或所有 WTP ID 当 AP MAC。
- 对多个交换机观察到同一 MAC，沿已验证上下游邻接及同域 VLAN/FDB 缩小到最靠近终端的候选边缘端口。遇环路、LAG、阻塞、共享 FDB 或不完整拓扑时不做强制唯一归属。避免使用“MAC 最少的端口”一类无证据规则。
- 对聚合口仅能定位到 LAG 时展示逻辑口及已知成员，不随意选择一根物理线。
- 未纳管 LLDP 邻居可呈现发现节点，标记待认领；不自动新增正式资产或配置 SNMP。

### 7.4 信息点类型与终端角色

复用现有 `info_point_profiles`、`nms_mac_policies` 和端口角色，不新增另一套冲突的策略配置。人工维护的预期角色、实际观测角色分开；若两者冲突，展示差异并允许复核，不自动改写。

| 场景 | 图上表达 | 不能推断的内容 |
|---|---|---|
| 普通 PC/打印机/摄像机/门禁 | 物理路径→信息点→候选直连终端；单 MAC 是线索 | 仅一个 MAC 不足以确认直连或型号 |
| IP 电话带 PC 口 | 信息点→电话→PC；电话需 LLDP/资产等证据，PC 下挂需电话侧或可信转发证据 | 看到两个 MAC 不自动断言电话+PC |
| 胖 AP/本地桥接 AP | 信息点→AP；有真实 STA 关联才画 AP→STA | AP 上联看到多个 MAC 不等于全是无线 STA |
| 瘦 AP/集中隧道 | 信息点→AP，AC 侧关联 STA，数据转发路径单独表示 | 不能要求接入交换机 FDB 必有无线 STA MAC |
| 下级交换机 | LLDP 邻接→下级交换机→边缘端口 | 未纳管下级时不能确认最终端口/房间 |
| 路由器/NAT | 信息点→路由器；有路由器授权观测才展开下游子网 | 上游 FDB 无法看到 NAT 后客户端 MAC/私网 IP |
| 多 MAC 但类型未知 | 信息点→未知中间接入节点/候选终端组 | 不自动产生多个物理连接或违规事件 |

### 7.5 物理关系与可信度

现有计划/实物台账为物理位置来源；电子配线架 RFID/DTU 提供其实际可观测端的证据（RFID 不覆盖交换机侧的全部跳线）。SNMP 仅提供链路/转发/邻接证据。三者独立记录，组合判断：

- `PLANNED_LINK`：计划/登记布线；未确认实际连接。
- `PHYSICAL_VERIFIED`：仅适用于 RFID/人工验线等证据确实覆盖的物理段。
- `NETWORK_ADJACENCY`：LLDP 等网络邻接证据，可带单向/双向状态。
- `OBSERVED_REACHABILITY`：FDB 或 IP 邻居发现的逻辑可达关系。
- `INFERRED_PATH`：结合多来源得到的候选路径；`CONFIRMED_BY_ASSOCIATION` 可用于可信 AC STA 关联等特定关系，不表示整条物理链路已验线。
- `CONFLICT` / `UNKNOWN`：互斥证据、映射歧义或无充分证据。

每条边携带证据 ID、时间、来源、状态及原因。拓扑数据至少区分登记路径、网络观测路径和物理验证状态；禁止将 IP/MAC 命中直接标为物理链路已确认。

## 8. 采集调度、时效与告警保护

建议初始周期（可配置，实施时根据既有负载和真实规模校准）：接口状态 1–5 分钟，FDB/IP 邻居 3–5 分钟，LLDP 5 分钟，VLAN 15–30 分钟，设备/ENTITY 12–24 小时。优先复用现有轮询/扫描队列，不启用第二套并行定时任务。已知同设备同 context 任务合并；各域独立预算，限制并发、表行数和 VLAN 上下文数量。支持单设备或单信息点触发相关源复查，后端执行，不阻塞页面。

Trap linkUp/linkDown 继续走现有端口复核，必要时定向触发关联 FDB/LLDP；事件风暴合并去抖。避免因选读表（如 ENTITY、LLDP、IP）超时导致已成功 IF/FDB 失效，也避免因 FDB 不完整将终端标记消失。成功空表只对明确完整的上下文有效；覆盖范围变化不能作为 MAC 移除证据。

状态分别表达交换机可达、物理端口 UP/DOWN、终端网络最近发现、数据过期、信息点物理连接证据。FDB 学习老化、设备休眠、无线漫游及 ARP/NDP stale 都不等同离线。初始建议连续两次完整 FDB 采集且超过既有策略 grace 时间才形成“未再观测”事件，具体阈值复用现有策略。失败/部分/未配置不计入消失次数。对跨 VLAN/VRF 未确认、MAC 随机化及上联正常转发，不触发确定的 MAC 迁移或私接告警。

历史数据按现有保留策略管理；新表配置保留周期、必要索引（source/scope/mac/time、scope/ip/time、run_id）及按需分页。禁止无界全表 JOIN。保留原始证据的必要列和诊断，避免长期保存不必要的 SNMP 原始负载或秘密信息。

## 9. 页面及 API 增量设计

不增加独立“交换机网管平台”。以业务对象为导航入口，具体路由和接口以现有工程为准。

### 9.1 机柜管理/交换机端口详情

保持现有机柜图和跳线展示。点击端口打开详情抽屉：物理端口名、ifIndex、管理/运行状态、速率、PVID/成员 VLAN、已知 LLDP 邻居、信息点位置、最近 MAC 数、终端 IP（有证据时）。展示“物理台账”“网络观测”“冲突/缺失”三个区块。逻辑接口与聚合口不画成虚假的机柜物理端口。

### 9.2 信息点详情（主要用户入口）

```text
信息点 A-208 | 数据点 | 2F / 会议室
物理路径：机柜A / SW1 GE1/0/8 → PP1/08 → A-208
登记链路：已维护    RFID覆盖：配线架侧已确认    网络：端口UP
接入身份：MAC-A    IP：192.168.100.28    VLAN：100
设备类型：未知（无可靠身份依据）    接入：候选直连
证据：FDB 09:10 | 网关ARP 09:11 | LLDP 未发现
其他终端：无已验证下挂关系
[查看拓扑] [刷新观测] [查看历史] [人工确认]
```

多个 MAC 或 IP 以可展开列表展示；无数据与不支持分开。跨机柜按原有物理位置及管理归属展示，不改变 DTU 所属。禁止显示未证实的实际跳线连通、设备类型或人员姓名。

### 9.3 MAC 监控/扫描结果

保留现有操作及历史事件。列区分交换机管理 IP、终端 MAC、终端 IP 列表、VLAN/网络域、端口、信息点、直接/间接/未知、观测时间和来源。支持 MAC/IP 检索及跨页跳转。终端详情展示各来源时间线及候选接入路径；不要按 FDB 每条转发记录重复计为唯一终端。历史导出保留旧字段兼容并提供新列。

### 9.4 全局网络拓扑

复用 `NetworkTopologyPage.vue` / `TopologyCanvas.vue` 和现有 `TopologyQueryService`。提供物理布线、网络邻接、终端接入三个图层（默认可叠加，支持筛选）；物理登记线与动态/推断线使用不同线型及文本图例，冲突显式标记。不为每个 MAC 自动生成“确定直连”边。支持机柜、信息点、MAC/IP、VLAN、设备类型和证据时效筛选。节点展开显示 AP/STA、电话/PC、下级交换机；大图按区域/按需展开并避免环路无限递归。

### 9.5 设备采集配置与能力面板

在现有交换机及接入设备配置中补充网络角色、已授权网关来源、网络域/上下文和能力探测结果；提供“测试/重新探测”。显示 MIB 表支持范围、最近成功、覆盖 VLAN、缺失原因。普通运维人员不必手工输入 OID；高级配置复用 MIB profile。默认只读且按权限开放凭据配置。

API 采用现有资源路径增量扩展，建议复用端口详情、信息点详情、MAC terminal、网络拓扑与 access source API；返回 `endpointIps[]`、`switchMgmtIp`、`networkScope`、`attachmentCandidates[]`、`evidence[]`、`collectionCoverage`、`observedAt`、`freshness`。字段可选且向后兼容；先核对现有 DTO 与权限，不能仅实现新 API 而未接入现有页面。

## 10. 实施分阶段与任务约束

### 阶段 A：现状确认与基础正确性（P0）

- 读取 AGENTS.md、现有计划、DB migration、API/前端、测试与当前 Git 状态；记录 HEAD、已有能力、缺口、实施计划及受影响文件。
- 校验 MIB OID 和索引、现有 `ip_address` 使用链路；明确管理 IP/终端 IP 兼容迁移。
- 实现分域结果/能力探测、FDB 状态、VLAN 当前成员和上下文覆盖；保证旧功能与 MAC 事件兼容。

### 阶段 B：终端身份及 IP 关联（P0）

- 完善 IF/ENTITY/LLDP 设备及端口身份，增加 LLDP 管理地址。
- 复用现有接入设备来源配置三层网关，加入 IP-MIB 自身地址与 ARP/NDP 采集。
- 实现网络域限定、时间有效性、多个 IP、候选 VLAN 关联与冲突诊断；完成持久化、查询和历史兼容。

### 阶段 C：拓扑与业务页面（P0）

- 扩展现有拓扑查询，完成 LLDP 归并、边缘位置推断、无线关系复用、信息点及物理链路关联，保证未验证关系不被强制确认。
- 完成机柜/端口/信息点/MAC/全局拓扑/能力诊断的 UI 与 API 联调。
- 修订告警、数据过期、覆盖判断，验证跨机柜及无电子配线架场景。

### 阶段 D：兼容性及验收

- 使用 SNMP fixture/模拟 agent 做确定性协议回放，覆盖各类异常及厂商差异；有现场设备时进一步做真实设备比对。
- 检查迁移、权限、跨客户隔离、采集负载与 UI 回归。P1 的 LAG/PoE/STP 等在不阻断核心验收时按计划增量实施；没有可验证数据的功能不要伪装完成。

各阶段先交付最小闭环并更新实施记录（优先复用项目现有计划和验收文件）。不重复开发已有能力，不进行无关重构，不破坏现有设备接入、DTU/RS485、RFID、CAD、机柜布线、VCT、Trap 和 MAC 监控。发现已存在同等功能时复用并补测试。若未完成真实设备验证，标注阻塞和待验证条件，不以 mock 结果代替生产准入。

## 11. 验收用例（必须形成可执行测试与证据）

| 编号 | 场景 | 验收标准 |
|---|---|---|
| T01 | 标准 IF/BRIDGE | 端口映射正确，MAC 记录与 fixture 一致；无 ifIndex/Bridge Port 混用 |
| T02 | Q-BRIDGE 多 VLAN | 独立 FDB 正确归属；共享 FDB 不伪造 VLAN，保存候选；VLAN 位图解析正确 |
| T03 | Cisco VLAN context | 配置范围内分 VLAN 采集；部分 context 失败时覆盖不完整且无误消失告警 |
| T04 | FDB 状态与老化 | self/mgmt/invalid 不计入动态终端；单次消失或不完整采集不判离线 |
| T05 | 二层交换机无 ARP | MAC、信息点路径仍可用；终端 IP 未获取；管理 IP 单独显示 |
| T06 | 网关 IPv4/IPv6 | 新邻居表解析正确、旧 ARP 兼容去重；一个 MAC 多 IP；IPv6 scope 保留 |
| T07 | 多域相同 MAC/IP | 跨客户/VRF/隔离 VLAN 不误合并，未确定网络域只展示候选 |
| T08 | LLDP 本地号与 ifIndex 不同 | 唯一匹配时正确归属，歧义时未知；管理地址按地址族解析 |
| T09 | 多级交换机/LAG/环路 | 同 MAC 上联重复不制造多个直连资产；聚合口不虚构物理成员路径；环路可控 |
| T10 | AP 本地桥接/集中隧道、IP 电话、NAT | 仅在证据满足时展开下挂关系，缺失证据保留未知，不伪造 STA |
| T11 | 机柜 A/B、无电子配线架 | 保留 DTU 管理归属，物理路径可跨柜或直接到信息点，不强制配线架存在 |
| T12 | 超时、无权限、空表、部分表、重启 | 独立域状态正确，历史数据与时效保留，重新验证接口绑定，无错误告警 |
| T13 | 台账与实际证据冲突 | 展示冲突与复核入口，SNMP 不自动修改计划链路；证据可追溯 |
| T14 | API/UI/历史迁移 | 旧 API 可用，旧 `ip_address` 不被解释为终端 IP；新页面/导出正确；分页过滤及跳转正常 |
| T15 | 权限与性能 | 客户隔离、只读采集、凭据不泄漏、调度无无限循环/无界任务；回归测试全部通过 |

真实设备验收建议至少覆盖实际可获得的 H3C、Huawei、Cisco 各一个具体型号，分别记录型号/固件、SNMP 版本、已开启功能、支持/不可用 MIB、覆盖 VLAN/VRF、与设备 CLI 查询结果的对比、已知局限。没有设备时交付“代码/模拟验证通过、真实型号待验”，不能宣称三厂商全兼容。PoE/LAG 等可选能力不作为所有设备的强制通过条件。


## 附录：标准与代码依据

- IF-MIB：RFC 2863，https://www.rfc-editor.org/rfc/rfc2863.html
- SNMPv2-MIB：RFC 3418，https://www.rfc-editor.org/rfc/rfc3418.html
- BRIDGE-MIB：RFC 4188，https://www.rfc-editor.org/rfc/rfc4188.html
- Q-BRIDGE-MIB：RFC 4363，https://www.rfc-editor.org/rfc/rfc4363.html
- IP-MIB：RFC 4293，https://www.rfc-editor.org/rfc/rfc4293.html
- ENTITY-MIB：RFC 6933，https://www.rfc-editor.org/rfc/rfc6933.html
- LLDP-MIB：IEEE 802.1AB（按设备支持的 MIB 版本核对）。
- CAPWAP-BASE-MIB：RFC 5833，https://www.rfc-editor.org/rfc/rfc5833.html
- POWER-ETHERNET-MIB：RFC 3621，https://www.rfc-editor.org/rfc/rfc3621.html
- Cisco Catalyst VLAN community indexing：https://www.cisco.com/c/en/us/support/docs/ip/simple-network-management-protocol-snmp/40367-camsnmp40367.html
- 代码基准：https://github.com/ttonghao-thao/smart-patch-panel/tree/fix/cad-recognition-audit

本设计以标准 MIB 对象及指定分支部分关键代码为依据。新增逻辑模型、采集周期、优先级、UI 布局与建议类名为设计选择，不是现有功能事实；实际实现以项目现有架构和测试为准。未执行代码改造、生产迁移或真实 SNMP 设备采集。
