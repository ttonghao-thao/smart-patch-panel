# DECISIONS

## Current Decisions Summary

本文件只记录仍影响系统的决定与替代关系；字段/状态在[DOMAIN_MODEL](DOMAIN_MODEL.md)，契约在[INTERFACES](INTERFACES.md)，未解决问题在[TASK_BOARD](TASK_BOARD.md)。基于用户已确认的[CURRENT_STATE](archive/baseline-2026-09-12/reports/CURRENT_STATE.md)重建，不对既有代码缺口作“视同符合”处理。

| 决定 | 当前有效范围/原因 | 依据 |
|---|---|---|
| LINK-04 直连场景 | 设备管理将普通架并入其他设备。建链按直连信息点、电子配线架分组。直接走线、途经理线架等无端口设备、经普通架端口均属直连。[无端口设备](changes/2026-12-29-route.md)可显式登记、共享，仅表示走向。普通架端口保留占用和人工确认。 | 用户确认 · [直连场景](changes/2026-12-29-direct.md) |
| LIST-01 业务列表 | 名称不附加解释，列宽按内容和操作分配。保留区分对象所需的身份信息与异常事实。 | 用户确认 · [列表规则](FRONTEND_UI.md#业务列表) |
| GIS-01 园区总图 | 限定恢复园区本地坐标二维图和 12 芯光缆规划。继承 CAD 授权，绑定现有楼栋 ID，人工确认路径后分版发布。原 GIS 接口、巡检及通用地图仍退役。 | [实施与验收](changes/2026-12-27-gis01.md) |
| CAD-18 选择性入账 | 底图独立使用，只采纳已确认项，零确认不附带规划。替代全量确认要求及 CAD-13 新关联默认保留原图的前端选择。既有草稿决策、原图版本及定位保护继续有效。 | [实施记录](changes/2026-12-27-cad18.md) |
| CAD-16 图纸比例 | 自动使用模型空间支持的声明单位，运维可指定单位或在图上两点校准。按底图版本独立保存，未知比例允许入账。测距仅供规划参考。 | [实施与验证](changes/2026-12-27-cad16.md) |
| CAD-15 逐层更新台账 | 用户确认每层独立生效。识别完成后，每次“确认本层并更新台账”只写该层，无需等待其余层确认。人工分配一次保存归属及点位确认。沿用 CAD-13 既有图保护及 CAD-14 楼层核对，替代正常分配预览和整批等待。 | [方案](SPP-cad-review-design.md) · [验收](changes/2026-12-27-cad15.md) |
| CAD-13 运维复核 | 保留原路由和识别引擎。识别与复核在页面内切换。人工确认独立于发布校验，手动分配由房间发起。新关联的默认选项见 CAD-18，无法证明坐标兼容时保护已有定位。更新此前只读暂存和关联后自动替换底图的处理。 | 用户确认 · [实施记录](changes/2026-12-26-cad13.md) |
| AUTH-01 账号权限 | 仅 admin 管理账号。普通管理员合并运维员，按账号选择一级菜单。只读用户在获授权菜单内仅查看。全局搜索限全部业务菜单授权。 | 用户确认 · [实施记录](changes/2026-12-26-account-access.md) |
| SEARCH-01 全局搜索 | 后台顶部统一入口，综合运营大屏除外。保留各页专业筛选，信息点默认进入 SPP 运维网络拓扑，自动展开和高亮关联链路。 | 用户确认 · [实施记录](changes/2026-12-26-global-search.md) |
| CAD-12 房名定位 | 优先保留可信唯一包含。没有包含证据时允许依据房名、符号、方向、墙线及可达路径建议归属，不生成房间真实范围。歧义项人工处理，批量操作须预览。替代 CAD-11 和 ADR-037 中仅按边界归属的限制。 | [实施记录](changes/2026-12-26-cad12.md) |
| CAD-11 分层与复核 | 整图上传，按选定楼层顺序处理，任务级发布。房间采用边界和标签，点位归属条件按 CAD-12 更新。仅有编号的证据及歧义项仍需逐项核对。新建任务的无依赖无名面与已配准的高重合重复面默认不采用，保留可恢复证据。 | [实测与限制](changes/2026-12-26-cad11.md) |
| 面板采样兼容 | 只兼容读卡时间比报文时间晚 1 ms，保留设备原值。无效时间不刷新物理证据，映射复核共用判定 | [现场回放与断连验收](changes/2026-12-25-u2-sse.md) |
| CAD 复核批量操作与分级确认 | 批量删除先预览后执行，同一事务，阻断项保留并说明原因。“不采用”沿用跳过动作且可恢复。一键确认分最高置信度与“建议确认”两层，文字类、冲突和缺证据项继续人工处理并带原因码。房间归属条件见 CAD-12 | 2026-12-25 用户确认按分析建议实施 · [ADR-037](decisions/ADR-037-cad-batch-review-and-tiered-confirmation.md) · [变更记录](changes/2026-12-25-cad-batch-review.md) |
| MQTT 协议 v3 | v3 是唯一协议源，旧文档只留设备协议。address 1～247、自定义 panel_id、按后 12 位卡号比对 UID；ILLEGAL 空 UID 为可信空采样；READ_PANEL_STATUS 回包只记证据；OTA 直接上传 .tar.gz；配置仅按租户广播，指定下发与定向重试关闭 | 2026-12-24 用户确认 · [ADR-036](decisions/ADR-036-mqtt-protocol-v3.md) · [变更记录](changes/2026-12-24-mqtt-v3.md) |
| RACK-08 RFID 显示 | 新鲜物理观测和平台期望决定端口底色。规划核验、告警和映射下发各自保留。显示变化不触发 LED 操作。 | [判定与验收](changes/2026-12-22-rfid.md) |
| RACK-04 采集与确认 | 采集判定按 v3 3.5 不变。主动查询后允许最新周期采样，按各面板 last_poll_time 判断新鲜度。msg_id 只标识上报。运维逐项批准并二次确认清除，禁止缺报回填。v3 3.8 的回包继续原命令关联，面板状态主题上的 READ_PANEL_STATUS 回包只记证据。 | [确认记录与验收](changes/2026-12-21-rack-live.md) |
| CI 全量验收 | 后端执行全部测试，基线见工作流，零失败、错误、跳过。用户按交付 SHA 离线核对五项作业与报告 | [验收规则](../AGENTS.md#验证与交付) · [CI-01](changes/2026-12-13-ci.md) |
| 基线知识入口 | 新会话的三段入口、按任务读取及阶段持久化规则维护在 [AGENTS](../AGENTS.md)；核心文档职责见 [PROJECT_CORE](PROJECT_CORE.md#文档分工) | 四阶段重建及2026-09-12文档减载要求；替代ADR-002的入口/最高事实源规定 |
| 串行/并行协作 | Git承接跨终端交付；并行修改使用隔离分支，切换终端前提交推送、接手--ff-only；不丢弃未提交用户工作 | [ADR-001](decisions/ADR-001-github-multi-terminal-workflow.md) |
| 可靠MQTT入站 | 原报文先独立落库再业务处理，精确身份、等待REGISTER后重放；保留失败证据 | [ADR-004](decisions/ADR-004-mqtt-inbound-reliability-and-identity.md) |
| MQTT上行新增字段兼容 | 必须支持规范字段；非规范新增字段忽略，不校验、不写入业务字段、不处理；原始报文审计保留。v3 定义的 panel_uid 属规范字段，平台不读取、不用于身份 | 2026-11-24用户确认；[变更记录](changes/2026-11-24-mqtt-unknown-fields.md) |
| 单活动连接 | Gateway持续装配，最多一个活动Broker配置；配置重载与重试仍属于后端 | [ADR-005](decisions/ADR-005-single-active-mqtt-runtime.md) |
| 短时用户缓存 | 数据库账号状态决定鉴权，短缓存及主动失效避免长期JWT角色与账号状态漂移 | [ADR-006](decisions/ADR-006-short-lived-auth-user-cache.md) |
| 时间口径 | 容器/JVM使用配置时区；协议仍Unix毫秒，不手工加八小时 | [ADR-007](decisions/ADR-007-compose-runtime-timezone.md) |
| 容器交付与运行验收 | 生产交付使用云端 Linux Compose。GitHub CI 记录空环境启动结果，目标服务器部署后记录浏览器与现场结果 | 2026-11-29 用户确认 · [部署步骤](DEPLOYMENT.md#云端验收) |
| 型号/实例边界 | 型号与现场资产分离，确认端口原子保存并稳定绑定；具体身份与型号限制只见DOMAIN_MODEL | [ADR-008](decisions/ADR-008-device-model-rack-instance-boundary.md)、[ADR-017](decisions/ADR-017-device-model-port-atomic-configuration.md)、[ADR-026](decisions/ADR-026-device-panel-sample-height-and-operator-boundary.md) |
| 型号样张尺寸 | 新上传的正背面样张等比缩放到对应 U 高度的画布，1U、2U、4U 等宽，显示及识别共用型号图 | 2026-12-12 用户确认 · [ADR-026](decisions/ADR-026-device-panel-sample-height-and-operator-boundary.md) |
| 型号背面与机柜显示 | 背面样张按型号管理，机柜背面只读；规划操作使用正面端口和链路台账 | [机柜正背面与端口实时刷新](changes/2026-12-08-rack-rear-and-port-refresh.md) |
| DTU-34 首段故障 | DTU 在线且整链离线时按总线发严重告警。有效 rs485_status 仅决定排查顺序。位置 1 为首个受影响位置，管理口、首段线缆及首台设备均待现场验证。 | [实现与验证](changes/2026-12-19-first-hop-diagnosis.md) |
| DTU-33 级联中断 | 位置完整且在线前段之后连续至少两台离线至末端时，按总线产生一条严重告警。含注册缺报时标明证据来源。首个异常及其上联是优先排查范围，硬件损坏需要现场确认。 | [实现与验证](changes/2026-12-19-cascade-interruption.md) |
| DTU-35 级联位置 | 替代 DTU-31、32 仅取 REGISTER 的限制。有效 Panel STATUS 也更新 position。保留上报值，禁止按序号、地址补写。仅编号不连续或重复时提示运维，不阻断操作、不生成故障告警。v3 中 REGISTER 的 position 为列表顺序、Panel STATUS 默认等于 address，口径不同时维持较新样本覆盖，不换算。 | [实现与验证](changes/2026-12-19-status-position.md) |
| DTU-32 级联核对（位置来源已由 DTU-35 替代） | 替代 DTU-26、27、29、30 中按地址排序、推算缺报或提示连续配置的规则。按 REGISTER 的 position 核对 1～N，通信地址仅作协议校验、身份关联及通信定位。 | [实现与验证](changes/2026-12-19-position-inventory.md) |
| DTU-31 物理顺序（位置来源已由 DTU-35 替代） | 替代 DTU-26、DTU-29 的人工位置调整。position 由 DTU 分配并持久化，平台只读 REGISTER 中的值。address 用于通信，机柜及 U 位独立维护。失去可靠顺序时不推断上下游。 | [实现与验证](changes/2026-12-19-panel-position.md) |
| DTU-30 非连续地址 | 保留运行缺报识别。地址配置提醒已取消。 | [实施与验证](changes/2026-12-19-sparse-addresses.md) |
| DTU-29 多 DTU 级联 | 同客户同 dtu_id 一行，单管理口、地址 1～247，DTU 或地址变化新建资产。上架不迁移身份。大屏改用离线资产删除，替代 DTU-26 列表移除入口。 | [实施与验证](changes/2026-12-19-dtu-overview.md) |
| DTU-28 运行缺报 | 对照新鲜 DTU 汇总和变化后逐台成功轮询。唯一可定位的静默配线架判离线，显示最后在线，恢复或删除后复核告警。仅汇总数量不能指定地址。 | [实施与验证](changes/2026-12-19-runtime-offline.md) |
| DTU-27 注册缺报 | 替代 DTU-26 对 REGISTER 数组等长的要求。注册缺报按 DTU-32 核对位置。普通状态过期仍按未知处理。 | [验收记录](changes/2026-12-19-register-gaps.md) |
| DTU-26 级联监控 | 监控列表移除保留资产。展示及核对见 DTU-32。缺报与明确离线分别显示。 | [实施记录](changes/2026-12-19-cascade.md) |
| ASSET-04 离线资产 | 离线保留归属。设备管理允许运维人员删除已确认离线的配线架，删除离线 DTU 时清理当前归属资产。替代 ADR-010 的禁止删除和 REGISTER 缺报失效规则 | [范围与验证](changes/2026-12-13-asset-ownership.md) |
| MQTT 端口快照 | 单端口异常隔离。读卡失败或空 UID 与状态冲突时物理状态未知，不推断拔出或自动消警。v3 的 ILLEGAL 空 UID 是读卡成功的非法拔出，判物理断开；带 UID 的 ILLEGAL 是非法插入，保留卡号。告警解除规则不变。 | [MQTT-PORT-01](changes/2026-12-23-port-snapshot.md)、[ADR-036](decisions/ADR-036-mqtt-protocol-v3.md) |
| MQTT资产来源 | DTU/配线架由上报建档；资产资料与协议身份分离。通用事实写入及HTTP heartbeat旁路已按ADR-030关闭 | [ADR-010](decisions/ADR-010-mqtt-managed-device-assets.md)、[ADR-012](decisions/ADR-012-dtu-panel-model-policy-and-device-views.md) |
| 数据库迁移基线 | 最终基线采用单一运行迁移链，版本维护在 [运行 Schema](DOMAIN_MODEL.md#schema)。旧链跨基线接管无通用升级路径 | [ADR-011](decisions/ADR-011-final-schema-baseline.md)、[ADR-033](decisions/ADR-033-reset-to-single-final-schema.md) |
| 基础资料与业务身份 | 保留四种内置设备的身份及专项操作，新增通用分类。房间分类派生机柜资格，端口用途独立于接口。 | [基础资料](DOMAIN_MODEL.md#基础资料) |
| DTU 参数任务 | 先持久化快照与执行关联再发布，按设备证据确认结果。v3 没有定向下发指令，只按租户广播；指定下发返回 400，定向重试返回 409，实现与历史记录保留。 | [任务契约](INTERFACES.md#dtu-config-tasks) |
| LINK-05 型号与介质 | 型号页统一选择配线架，默认电子铜缆。保留内部类型编码，介质按型号维护。光纤先建型号，硬件与链路待确认。自定义设备不自动转换。 | [LINK-05 型号阶段](changes/2026-12-29-panel-medium.md) |
| LINK-04 普通配线架 | 手工建档，保留端口占用和固定布线。接线由运维现场确认，无 DTU 和 RFID，不将导入或交换机在线视作实测匹配。 | [实施与验收](changes/2026-12-28-link04.md) |
| LINK-02 直连 | 交换机到信息点可省略配线架，无端口理线架仅占用 U 位。直连独立计数，不推断 RFID 或实际接线。 | [接入与验收](changes/2026-12-15-direct-cli.md) |
| 规划与核验证据 | 手工与静态来源分开，配线架实测 RFID 对比平台期望，交换机 SNMP 独立诊断，不构造精确实际跳线。详细规则只见DOMAIN_MODEL | [ADR-034](decisions/ADR-034-panel-rfid-ledger.md)、[ADR-014](decisions/ADR-014-manual-planning-static-actual-boundary.md)、[ADR-016](decisions/ADR-016-rfid-snmp-planned-link-verification.md) |
| 交换机 Trap | 仅接纳唯一活动交换机与启用采集目标一致的通知。标准语义由后端解析，私有变量逐包保留并限权查看，按已核实定义扩展，不提供厂商 MIB 导入。 | [SPP-TRAP](changes/2026-12-13-trap.md) |
| SPP 运维证据和恢复 | SNMP 采集事实与逐台目标同事务。中断的扫描或 VCT 使用 UNKNOWN，由人工重新发起；配置端口身份延续 ADR-027。 | [实施与证据](changes/2026-12-09-spp-network-operations.md) |
| 只读观测与受控动作 | 实例端口概览与型号编辑分开；LED和映射操作是受控硬件动作。生产映射与协议联调保留各自入口 | [ADR-015](decisions/ADR-015-port-instance-overview-and-controlled-led.md)、[ADR-021](decisions/ADR-021-formal-mapping-sync-entry.md) |
| 产品范围收缩 | 维持当前SPP运维与服务中心；退出旧GIS/巡检/分析/集成/批量运维页面，保留正式业务导出 | [ADR-019](decisions/ADR-019-p2-scope-cleanup-and-real-snmp-mac-scan.md)、[ADR-020](decisions/ADR-020-remove-health-and-consolidate-ops-loop.md)、[ADR-022](decisions/ADR-022-remove-legacy-batch-operations.md)、[ADR-024](decisions/ADR-024-service-command-query-and-test-command-boundary.md) |
| DTU配置范围 | v3 5.2 只按已注册租户广播；指定一台或多台的 APPLY_DTU_CONFIG 已随 v3 下线，旧通用执行旁路保持关闭 | [ADR-023](decisions/ADR-023-dtu-broadcast-config-tenant-scope.md)、[ADR-036](decisions/ADR-036-mqtt-protocol-v3.md) |
| 真实VCT | 默认 SSH，可显式选择隔离管理网 Telnet，替代 ADR-025 中仅限 SSH 的约束。两者通过受控厂商适配器执行并留脱敏结果，不用模拟正常结果或任意CLI | [ADR-025](decisions/ADR-025-vct-cli-ssh-execution.md) |
| 配置端口与观测接口 | 稳定配置事实独立于SNMP接口，不用ifIndex推断物理端口；MAC策略和VCT依赖明确边界。交换机可先登记与上架，配置齐备后参与 SNMP 采集 | [ADR-027](decisions/ADR-027-switch-configured-observed-port-boundary.md)、[设备保存契约](INTERFACES.md#switch) |
| CAD 候选与引擎 | 选择已有楼栋。V2 是唯一识别引擎，PostgreSQL 单并发排队。CAD 候选与业务发布分开，保留来源、人工确认、事务和版本校验 | [ADR-035](decisions/ADR-035-cad-candidate-lifecycle.md)、[ADR-037](decisions/ADR-037-cad-batch-review-and-tiered-confirmation.md)、[V2 替换](changes/2026-12-01-cad-recognition-v2.md) |
| CAD 内部身份和编号证据 | I29 正式采用严格任务 ID、UUID 和共享目录。F113 使用属性、直连引线、块内文字、邻近关系、局部最优和人工确认的优先顺序。有效冲突保留来源并逐项确认。T27 保留 V1 离线对照与回滚资料，V2 全验收后才切换生产 | 2026-12-01 用户确认 · [整改追溯](changes/2026-12-01-cad-v2-remediation.md#第二轮整改) |
| CAD 容器资源 | 默认运行上限 4 CPU / 8 GiB，启动按需使用且无资源预留。部署设备为 4 CPU / 8 GiB 或以上，识别执行槽为 1 | 2026-12-01 用户确认 · [部署与验收](DEPLOYMENT.md#cad-v2-升级) |
| CAD 运行隔离 | Backend 只等待数据库和缓存，Broker 独立启停。CAD 独立启动，CPU 竞争采用较低权重，同一执行令牌最多启动三次 | [运行隔离](changes/2026-12-01-cad-resource-dtu-recovery.md#分支合并后的口径) |
| 无端口理线架 | 理线架作为占位资产，不伪造端口、IP或在线检测 | [ADR-029](decisions/ADR-029-cable-manager-passive-rack-asset.md) |
| 兼容入口与实时认证 | 协议事实/任务记录通用只读，旧命令与心跳旁路返回410；敏感字段不回显，动作审计取Principal，WebSocket使用短期一次性票据 | [ADR-030](decisions/ADR-030-constrain-compatibility-and-authenticate-realtime.md) |
| 已确认基线业务边界 | DTU配置自 v3 起仅全部（按租户广播），替代原单台/多台结论；device_id全局唯一；配线架以DTU+address识别；集中运维；旧关系模型删除；CAD 保留楼栋规则入口，坐标和规划长度边界见 DOMAIN_MODEL | [ADR-031](decisions/ADR-031-confirmed-baseline-domain-and-cad-rules.md)、[ADR-036](decisions/ADR-036-mqtt-protocol-v3.md) |
| 导入、报表与MQTT根 | Excel预览重启后重新校验；报表区分当前存量和期间事件；MQTT支持多层根；前端类型收敛到当前领域 | [ADR-032](decisions/ADR-032-import-report-and-mqtt-root-contracts.md) |

## Superseded边界

旧ADR正文不重写；这里按条目声明有效范围，旧标题“已接受”不等于全文仍有效。不能把部分替代扩大为整篇失效。

| 历史结论 | 当前状态 | 替代依据/处理 |
|---|---|---|
| ADR-002协议文档最高及旧入口结构 | Superseded（部分） | 本文件基线知识入口；features/changes/decisions/regression的专题资料价值保留 |
| ADR-003手工DTU与CUSTOM/DISCOVERED生命周期 | Superseded | [ADR-010](decisions/ADR-010-mqtt-managed-device-assets.md)；历史原文保留 |
| ADR-008设备实例名称+编号 | Superseded（部分） | [ADR-009](decisions/ADR-009-unified-device-port-identity-and-rack-planning.md)统一业务ID；型号/实例分离仍有效 |
| ADR-009手工规划必须绑定信息点/楼层必选 | Superseded（部分） | [ADR-014](decisions/ADR-014-manual-planning-static-actual-boundary.md)；当前关系见DOMAIN_MODEL |
| ADR-009“所有devices.device_id全局唯一” | Confirmed | [ADR-031](decisions/ADR-031-confirmed-baseline-domain-and-cad-rules.md)；现行约束见 [设备身份](DOMAIN_MODEL.md#device) |
| ADR-013两个配线架RFID构造actual_port_links | Superseded（部分） | [ADR-016](decisions/ADR-016-rfid-snmp-planned-link-verification.md)；四类查询完成主题仍有效 |
| ADR-014精确静态/实际端口对比 | Superseded（部分） | [ADR-016](decisions/ADR-016-rfid-snmp-planned-link-verification.md)；MANUAL/STATIC业务边界保留 |
| ADR-015规划/实际与旧四态聚合 | Superseded（部分） | [ADR-016](decisions/ADR-016-rfid-snmp-planned-link-verification.md)；通用端口写入仍禁用，保留受控 LED，新增 [PORT-01 交换机实例用途](changes/2026-12-16-switch-port-purpose.md) 专用写入 |
| ADR-018“聚合但保留全部历史模块” | Superseded（部分） | [ADR-019](decisions/ADR-019-p2-scope-cleanup-and-real-snmp-mac-scan.md)、[ADR-020](decisions/ADR-020-remove-health-and-consolidate-ops-loop.md)、[ADR-022](decisions/ADR-022-remove-legacy-batch-operations.md)、[ADR-024](decisions/ADR-024-service-command-query-and-test-command-boundary.md)；业务主入口+页内导航保留 |
| ADR-028 首期文件格式与识别执行 | 已替代。支持 DWG、ASCII/Binary DXF 和持久化单并发，保留楼栋、复核、事务发布 | [V2 替换](changes/2026-12-01-cad-recognition-v2.md) |
| 旧机柜主线改版 `766dfdb` | 在 main 被 `c4dcf27` 回退 | 当前开发分支保留后续演进，使用 [机柜设计入口](rack-visualization-redesign.md)；分支及候选证据见 [DOC-02](changes/2026-12-12-document-governance.md#基线与分支) |
| ADR-011当前V1不含演进语句、运行V1后追加V2～V17 | Superseded（部分） | [ADR-033](decisions/ADR-033-reset-to-single-final-schema.md)将原V1～V17折叠为单一V1；空库基线和历史链隔离仍有效 |
| ADR-031“选择一台或多台 DTU 逐台下发 APPLY_DTU_CONFIG”及 panel_id 等于 `PANEL_{dtu_id}_{address}` 的统一说明 | Superseded（部分） | [ADR-036](decisions/ADR-036-mqtt-protocol-v3.md)：v3 无 APPLY_DTU_CONFIG，panel_id 可自定义；DTU+address 决定资产身份继续有效 |

D01～D07由ADR-031确认，D08～D10由ADR-032确认。十项业务裁决均已完成，不再作为BLOCKED事项。

P01 Windows原生生产部署按2026-09-12用户要求暂缓；不因此删除Windows本地开发说明或改变Linux Compose交付。

历史原始摘要及引用位置保留在[归档索引](archive/README.md)；只有当前说明不足以解释决定时才查旧材料。

## ACCESS-01～04 接入边界

SPP 围绕综合布线和网络接入开展运维。接入设备轻量登记，已有机柜资产通过主键关联。保留待确认组，FDB 不推断设备类型、实际跳线或无线关联。管理关系独立于业务路径。具体边界见[实施记录](changes/2026-12-17-access.md)。

## ACCESS-05 与 ICON-01

信息点代表固定布线位置，service_type 表示规划用途。台账 IP/MAC 保留原导入、导出及核验语义，新增点位在接入登记维护当前设备地址，既有台账可继续维护。禁止从旧台账、图标或观测自动创建资产、推断跳线或无线关联。设备资产与轻量登记共用设备类型，已有资产资料单源读取。更换设备先解除旧关系，再登记新关系，不重建信息点或配线。

## MR-01 多机柜边界

2026-12-20 起采用[四类关系及单一规划锚点](DOMAIN_MODEL.md#多机柜归属与规划)。保留单柜入口、实际协议身份与旧模板，静态模板列数以[接口文档](INTERFACES.md#多机柜-rest)为准，覆盖 ADR-014 和 ADR-019 中固定 18 列的旧描述。选择批量管理接口、复用级联及核验服务。原型和一次性方案仅用作设计输入。交换机互联规划另列 MR-02。[验收](changes/2026-12-20-multi-rack.md)

## MIB-01 网络证据边界

标准 MIB 只读。交换机与网关复用既有采集源及权限。客户、明确网络域、VLAN 与观测时间共同限定关联。管理归属、PVID、接口名称里的数字或单个 MAC 均不足以确认跨域接入。LLDP 双向核对只确认网络邻接，CAPWAP 关联只覆盖报告的无线关系。物理验线继续按实际证据覆盖的区段判断。详见[模型](DOMAIN_MODEL.md#标准-mib-证据)。

## MR-03 机柜识别与协同尺度

同名机柜按名称与机柜编码共同展示，业务操作仍按 ID 定位。协同只显示真实全柜，便于比较设备高度和跨柜连线。单柜保留紧凑布局。级联按上报位置组织，管辖范围只保留操作入口。[复审](changes/2026-12-21-mib-rack-audit.md)
