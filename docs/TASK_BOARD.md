# 项目任务台账

## 恢复检查点

- 2026-12-29 · fix/spp-v3 · [PERF-01](changes/2026-12-29-perf01.md) 本地通过。前后端同步升级后复核 Safari 图纸传输、DTU 首屏与机柜菜单跳转。
- [DEP-06](changes/2026-12-29-dep06.md) 已完成本地回归和分包脚本受控验证，待双架构实测镜像层、升级与挂载。首次更新需覆盖三个业务镜像。
- [LINK-04 无端口走线](changes/2026-12-29-route.md) 备份后同步部署前后端与 V44，复核 U15 理线架共享、走线回显及 U25 自定义架端口用途、建链与人工确认。
- [LIST-01 业务列表](changes/2026-12-29-table-layout.md) 前端本地验证，待部署后用现场名称、角色和窄屏复核。UI-02 整体验收仍按原计划执行。
- [LINK-05 型号阶段](changes/2026-12-29-panel-medium.md) 本地通过。部署前排查 PASSIVE_PATCH_PANEL 自定义同码，备份后前后端同步升级至 [V44](DOMAIN_MODEL.md#schema)。现场复核设备类型与型号引用锁定、铜缆 DTU 绑定、旧模板及跨柜确认。[第二阶段评审稿](LINK-05.md)已整理，先确认 Q1～Q4 和接线图，尚未编码。
- [CAD-20](changes/2026-12-28-cad20.md) 待同步更新 CAD 转换器并复核现场底图。接续 [CAD-17/18](changes/2026-12-27-cad18.md) 和 [GIS-02](changes/2026-12-27-gis02.md)，部署后复核现场 51 点旧任务、逐层入账、失败任务入口、删除审计与已发布资产。
- P0 先查 [DEP-01、CI-01](#platform) 与 [CAD 阻塞](#cad)。生产 SHA、镜像、迁移、备份恢复和真实设备未在本轮核实。CI 由用户按交付 SHA 离线确认。P01 继续延期。
- 接续按[模块索引](MODULE_INDEX.md)查下表与[技术债](TECH_DEBT.md)，需要此前测试或旧编号时查[近期任务记录](#近期任务记录)。工作区与交付提交以 Git 为准。

## 近期任务记录

[DOC-03 前的检查点与阶段证据](archive/checkpoints-2026-12-27.md)按原编号保留。散落在旧检查点、尚需跟进的专项归入下列入口，详细验收沿用原记录。

| 编号 | 状态与接续 |
|---|---|
| RACK-04～10、MR-01/03/04、MIB-01/02 | 已有本地证据。按[资源](#assets)复验整柜、跨柜、真实采样、映射二次确认与设备回包 |
| MR-02 | P1 待实施。交换机互联独立建模、全局端口互斥，不产生配线架和 RFID 副作用 |
| DTU-26～35、MQTT-PORT-02、SSE-01 | 本地已有实现。按[现场设备](#operations)复核新鲜上报、注册与运行缺报、断链恢复及实时重连，位置规则按 DTU-35 |
| LINK-04 | [普通配线架](changes/2026-12-28-link04.md) · [本机走查](changes/2026-12-29-link04-walk.md) · [直连场景回归](changes/2026-12-29-direct.md) · [无端口走线](changes/2026-12-29-route.md)，待现场验收 |
| LINK-05 | [LINK-05 型号阶段](changes/2026-12-29-panel-medium.md) · [第二阶段设计](LINK-05.md) · [分批确认问题](LINK-05.md#实施前集中确认)，2A～2D 均待实施 |
| LINK-02/03、VCT-02、LOG-01、SPP-TRAP | 待现场核对直连预检、实机检测、拒收与日志。LINK-01 历史重号，引用须附“协同运维”或“RFID 现场复验” |
| POINT-UI-01、ICON-01、BASIC-25 | 已有本地回归。部署后核对工具栏、图标与历史用途 |

### MON-01

监控部分完成，现场曾遇 HTTP 403。待可信管理网络验证断电、断链、换端、私接、Trap、维护窗口及回退。单接口轻量复查未完成。见[阶段记录](archive/checkpoints-2026-12-27.md#mon-01)与[现场步骤](DEPLOYMENT.md#monitoring)。

## 状态口径

| 状态 | 判定 |
|---|---|
| 待确认 | 原始范围、授权或历史证据尚需判定 |
| 待实施 | 范围已明确，尚未开始实施或补测 |
| 实施中 | 正在按任务推进 |
| 阻塞 | 缺必要环境、输入、前置任务或授权，禁止据此宣告验收 |
| 编码完成 | 实现已交付到代码，规定验证仍有失败或未完成 |
| 验证通过 | 已注明范围的验证通过，剩余现场或上线门槛见同一行 |
| 验收完成 | 规定环境、数据及责任方的验收证据都已归档 |
| 延期 | 有明确暂停决定，保留恢复条件 |
| 取消 | 有明确撤销决定，保留来源和依据 |

下面按项目执行单元计数。CAD 原报告的 280 项逐条证据通过行内原编号链接追溯，独立于本表计数。P0 为发布/验收门槛，P1 为当前质量与运行工作，P2 为后续能力或范围核查。编号分配后保持稳定。

<a id="blocked"></a>
<a id="cad"></a>
## CAD

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| GIS-02 园区菜单与识别记录删除 | 本地通过 · 待部署 | V40 | [验收](changes/2026-12-27-gis02.md) | 按 CAD-17 核对入口及历史资产保留 |
| GIS-01 园区总图 | 本地完成 · 待部署 | [方案](GIS-01.md) | [实施与验收](changes/2026-12-27-gis01.md) | 实际管线与端接、目标镜像及资源限制待核对 |
| CAD-01 重识别差异与坐标 | 待实施 · P0 · CAD-03 标注 | D02/D03，跨版本保留人工复核和正式资产位置 | V3 人工保护、房间孔洞投影、图框/楼层采纳及事务复验。 [第二轮整改](changes/2026-12-01-cad-v2-remediation.md#第二轮整改) | 补跨文件稳定匹配、资产/管线差异及未检出旧图框的显式处理；用多图改版验证候选 ID、历史坐标、主辅图切换和正式发布。 |
| CAD-02 跨图识别与版本化契约 | 待实施 · P1 · CAD-01 | D09/D11，按原设计核对跨图模板、融合和完整请求契约 | 已有选区提取、CAD 尺寸证据、嵌套验证及队列选项快照。 [约束与缺口](changes/2026-12-01-cad-v2-remediation.md#第二轮整改) | 先按原矩阵拆分实现和实图验收项。覆盖跨图批量、设计院/工程作用域、立面 U 位、跨层连接、复杂图元和 REST 配置版本，明确失败反馈与回滚。 |
| CAD-03 真实图纸质量与指标 | 阻塞 · P0 · 标注集、原设计与 E01–E13 | D07/D12 和 F113，冻结质量分母及分楼层/专业标注 | 首轮结论和 280 项矩阵已入库，第二轮保留来源证据并验证编号冲突。 [原矩阵](archive/reference/2026-12-01-cad-v2-independent-acceptance.md#9-需求追溯矩阵) · [实图对照](changes/2026-12-01-cad-v2-remediation.md#同一原图的实际候选对照) | [同图复测与开源对照](changes/2026-12-19-cad-open-source-evaluation.md)后，二层应检数、低置信文字和归属/线路仍待验。取得独立标注和原脚本后重跑，按原阈值报告精确率、召回率、F1、归属与解析覆盖率。候选数不能替代准确率。 |
| CAD-04 目标 Linux 资源与执行恢复 | 阻塞 · P0 · DEP-01 目标机及真 cgroup | D01/D10，冷构建与 4 CPU/8 GiB 实际限制 | Python 健康探针已替换旧命令，隔离运行验证单槽、取消及 CAD/Backend 重启。 [执行证据](changes/2026-12-01-cad-v2-remediation.md#linux-资源证据与外部阻塞) | 受控环境的 `CgroupDriver=none`。用独立 cgroup 跑冷构建、四格式、并行负载、OOM/重启和临时文件清理。 [部署命令](DEPLOYMENT.md#cad-v2-升级) |
| CAD-05 正式发布、退役与回滚 | 阻塞 · P0 · CAD-01、CAD-03、CAD-04、LINK-01、旧发布备份 | D08/T27，当前源码维持单引擎，生产切换须通过质量和回滚验收 | V1 可由历史提交离线对照，隔离库已验证部分发布和备份恢复。 [生产切换条件](changes/2026-12-01-cad-v2-remediation.md#生产切换待完成项) | 取得旧镜像、同点数据库和上传目录，在目标隔离环境验证正式规划 Link、真实 MQTT/SNMP 并行、恢复及业务对账，再提交准入结论。 |
| CAD-06 几何、模板、拓扑及队列整改 | 验证通过 · P1 · CAD-03、CAD-04、CAD-05 | D04/D05/D06/D13，拒绝非法边界、防误用缩放、保留真实连通、保证队列原子性 | 已有孔洞、模板尺寸、T 接入与选区裁剪、真实 PostgreSQL 入队及事务回归。 [整改与复验](changes/2026-12-01-cad-v2-remediation.md#原缺陷与复验) | 跨单位历史模板、复杂参照、跨专业/层线路与正式发布仍依赖真实样本。按回归验明失败不会写入正式对象。 |
| CAD-07 B 级交付说明与实际能力对照 | 待确认 · P1 · CAD-01、CAD-02 | 交付说明要求稳定图框、主图、房间和点位复核，并曾描述栅格瓦片降级与底图切换预览。 [B 级说明](<CAD-DXF文件交付与系统处理说明（B级）.docx>) | 当前确认以已建楼栋、候选复核、SVG 与事务发布为准。 [现行接口](INTERFACES.md#cad) | 尚无瓦片降级的代码/验收证据，底图换版全流程仍有 CAD-01 缺口。先核对 B 级条款适用范围和实际失败路径，需保留的差异进入实现排期。 |
| CAD-08 实际轮廓与多视图 | 延期 · P1 · CAD-03 | 用户要求先设计、暂不执行 | [空间识别、工作台、楼层图及大屏方案](changes/2026-12-19-cad-spatial-plan.md) | 明确启动后按 M0–M5 验证，不计入现有能力。 |
| CAD-09 候选删除 | 验证通过 · P1 | 删除误识别的房间、信息点 | [实现及验证](changes/2026-12-20-cad-candidate-deletion.md) | 云端实图验收待部署。 |
| CAD-10 复核批量操作与分级确认 | 验证通过 · P1 · CAD-09 | 非专业运维人员减少逐项操作，低置信图纸少落回人工处理 | 批量删除、不采用与恢复、按原因成组选中、按房间边界选点、建议确认与原因码。 [实现及验证](changes/2026-12-25-cad-batch-review.md) · [ADR-037](decisions/ADR-037-cad-batch-review-and-tiered-confirmation.md) | 云端实图验收待部署：图层同义词、图框偏移配准和建议确认的命中情况。准确率仍依赖 CAD-03 标注集；忽略清单、符号学习闭环未实施。 |
| CAD-20 底图与房名 | 本地通过 · 待部署 | 原图图层、标注分离、旧成果保护 | [实图与回归](changes/2026-12-28-cad20.md) | 核对目标镜像工具、旧任务修复和分层回读。 |
| CAD-19 复核入口 | 本地回归 · 现场待验 | 单图隐藏切换、编辑楼层、逐层更新 | [实施验收](changes/2026-12-28-cad19.md) | 核对旧草稿、已有底图及逐层更新结果。 |
| CAD-18 运维复核 | 本地回归 · 现场待验 | 零确认、部分入账、批选、图表联动、精简工具和楼层编号校正 | [实施验收](changes/2026-12-27-cad18.md) | 现场核对旧草稿、手工编号及发布后回读。 |
| CAD-17 复核入口与菜单 | 本地回归 · 现场待验 | 失败、已取消任务禁用复核，园区地图独立进入 | [页面规则](FRONTEND_UI.md#cad-识别记录) | 部署后核对历史任务和 GIS 导航。 |
| CAD-16 图纸比例 | 本地回归 · 现场待验 | 声明单位、两点校准与直线测距 | [实施与验证](changes/2026-12-27-cad16.md) | 核对 V38、已知尺寸、换图及恢复。 |
| CAD-15 运维复核简化 | 本地回归 · 现场待验 | [图层、分配与台账更新](SPP-cad-review-design.md) | [实施与验证](changes/2026-12-27-cad15.md) | 目标环境核对密集图纸、逐层更新及两页回读。 |
| CAD-14 房间分配楼层核对 | 本地回归 · 现场待验 | [冲突处理与分配确认](FRONTEND_UI.md#cad-复核) | 现场核实 2F.dxf 与一层图名冲突，确认归属后复查点位状态。 |
| CAD-13 运维复核 | 本地回归 · 现场待验 | 页内双页签、逐层保存和原图保护 | [实施与矩阵](changes/2026-12-26-cad13.md) | 本地队列与发布已实测，目标环境复测并核对人工耗时、误配及漏检。 |
| CAD-12 房名定位 | 本地回归 · 现场待验 | 无需重建真实范围，分开归属建议和确认 | [实施与数据](changes/2026-12-26-cad12.md) | 高可信覆盖未达标，继续跨工程盲测与人工计时。 |
| CAD-11 图纸识别与运维复核改版 | 本地验证完成 · 依赖 CAD-03、CAD-04 | 减少误识别、手工拆图与逐点复核 | [方案](changes/2026-12-26-cad-review-design.md) · [实测](changes/2026-12-26-cad11.md) | 继续核验跨工程精度、运维计时和目标环境资源峰值。 |

<a id="assets"></a>
## 资源、机柜及样张

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| RACK-01 机柜尺寸、正背面、全柜和端口刷新 | 编码完成 · P1 · RACK-03、DEP-01 | 实物尺寸图、双面和刷新反馈，保持热区、U 位和链路对齐 | 已有参数化 SVG、安装面校准、双面及全柜模式。设备样张横向统一到安装面外沿，三种视口的专项浏览器回归通过。 [设计](rack-visualization-redesign.md) · [样张宽度修复](changes/2026-12-10-rack-panel-width.md) | 现基线仍有浏览器用例失败。先处理 RACK-03，再用现场样张及安装耳复验真实比例、切柜/缩放/移动、背面只读和端点误差 ≤2 CSS px。 |
| RACK-02 交换机 SNMP 选填 | 编码完成 · P1 · RACK-03、SPP-02 | 用户确认先登记/上架、配置齐后再采集 | 前端表单和后端保存可空，采集端只纳入活动且配置完整的 v1/v2c；已复验 21 项定向后端测试。 [代码与历史证据](changes/2026-12-07-rack-dimensions-optional-snmp.md) | 设备表单既有 Playwright 用例失败。核对创建、上架、部分保存、清空停采及补齐恢复，再对真实交换机验收。 |
| RACK-03 型号样张尺寸、识别和连续补录 | 验证通过 · P0 · DEP-01 目标部署和实物样张 | 用户报告 P27 左上角、48 口坐标偏位、补录重叠，确认 1U/2U/4U 等宽、等倍高度，并要求优化内置 1U 和 2U 图 | 已修复样张加载时的坐标截断。优化正背面上传，校准内置端口并支持连续框选保存。浏览器和隔离 PostgreSQL 验证 1U/2U/4U 的实际显示及端口身份。7 张 1U 图和 2 张 2U 图通过本地专项验证。 [样张验收](changes/2026-12-12-device-panel-port-editor.md#本地验证) · [1U 素材](changes/2026-12-12-device-panel-port-editor.md#内置-1u-样张清晰度) · [2U 素材](changes/2026-12-12-device-panel-port-editor.md#内置-2u-样张清晰度) | 目标环境上传真实图片并复核识别和手工保存。旧设备移动、尺寸预设及 SNMP 表单用例的遗留回归见 RACK-01/02 与 [历史宽度回归](changes/2026-12-10-rack-panel-width.md#验证)。 |
| LINK-01 物理链路与交换机协同运维 | 本地通过 · DEP-01 | 事件关联、改线提示、统一健康和告警收敛 | [V19 与验证](changes/2026-12-13-link-health.md) | 真实插拔、换线、管理故障、VCT 与恢复待验 |
| ASSET-05 基础资料字段与设备类型说明 | 本地通过 · P1 · ASSET-01 | 设备类型、接入登记及信息点用途 | [页面规则](FRONTEND_UI.md#系统配置与基础资料) · [浏览器回归](../frontend/e2e/basic-data-fields.pw.ts) | 部署后核对类型锁定、接入选项与存量用途配色 |
| ASSET-04 离线资产与 MAC 定位 | 本地通过 · P1 · DEP-01 | 门户截图、离线删除和动态分类 | [V18 与回归](changes/2026-12-13-asset-ownership.md) | 云端核对原始事件及 DTU 归属，禁止用生产资产试删 |
| ASSET-01 基础资料与设备身份 | 验证通过 · P1 · DEP-01、RACK-03 | 基础资料 T01–T05，确认动态类型、品牌、房间/信息点、CAD 代入和资产身份 | V6/V7 与基础资料工作流已经通过隔离验证。CAD 按现有楼栋选择楼层和户型，未配置室/资料的资产保留业务边界。 [变更](changes/2026-12-09-basic-data-system-config.md) · [发布反馈整改](changes/2026-12-07-rack-fit-cad-floor-review.md) | 用生产备份隔离升级，核对既有编码和授权，再用现场图纸验证 CAD 发布到目标楼层；交换机样张单列 RACK-03。 |

<a id="operations"></a>
## 交换机、DTU、链路与现场设备

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| MQTT-V3 按 MQTT 协议 v3 适配 | 本地通过，现场待验 · P0 · DTU-02、DEP-01 | v3 为最新规范，系统按 v3 修改和适配。MQTT-V3-01 协议源切换、02 入站校验与回包形态、03 端口状态语义、04 身份放宽、05 配置任务收窄、06 OTA 固件包、07 文档与基线 | [变更记录](changes/2026-12-24-mqtt-v3.md) · [ADR-036](decisions/ADR-036-mqtt-protocol-v3.md)。无迁移 | 现场用 v3 固件核对注册、状态、READ_PANEL_STATUS 回包、1011、非法拔出与告警恢复、OTA 下载及重启后的 REGISTER。四项待设备方确认，见变更记录 |
| MQTT-PORT-01 端口快照隔离 | 已实施，现场待验 · P0 | 单口异常不阻断整架，读卡失败不推断拔出 | [改动和验证](changes/2026-12-23-port-snapshot.md)。`ILLEGAL + 空 UID` 已由 MQTT-V3 按 v3 改为可信空采样 | 现场核对读卡、拔出和告警恢复 |
| ACCESS-01 接入关系 | 本地通过，现场待验 · P0 · NET-01 | 设备身份、关系、观测和历史基础 | [实施范围](changes/2026-12-17-access.md) | 验证台账兼容、人工确认与关系失效 |
| ACCESS-02 接入识别与策略 | 本地通过，现场待验 · P0 · ACCESS-01 | 级联、电话、终端与 MAC 监控 | [实施范围](changes/2026-12-17-access.md) | 验证反查、证据不足和误报防护 |
| ACCESS-03 逐设备采集 | 本地通过，现场待验 · P1 · ACCESS-01 | 多 AC、可选 AP 及路由器适配 | [实施范围](changes/2026-12-17-access.md) | 核对兼容升级、来源冲突及实机能力 |
| ACCESS-04 拓扑与历史联动 | 本地通过，现场待验 · P1 · ACCESS-02，无线依赖 ACCESS-03 | 多级路径、漫游、告警联动 | [实施范围](changes/2026-12-17-access.md) | 核对计数、历史、权限与规模 |
| ACCESS-05 信息点与接入设备管理 | 见 ICON-01 执行记录 | 区分用途、设备身份、接入关系与观测 | [接入边界](changes/2026-12-17-access.md) | 核对信息点模板、资产复用、接入角色与转发模式 |
| PORT-02 交换机端口详情 | 本地通过 · PORT-01 | 运维与端口管理按来源区分管理、运行和配线核验 | [验证记录](changes/2026-12-22-switch-port-details.md) | 现场核对读数和权限 |
| PORT-01 交换机实例用途 | 本地通过 · LINK-03 | 型号默认与实例单独设置，SNMP 采集提示 | [验证记录](changes/2026-12-16-switch-port-purpose.md) | 现场升级与直连待验 |
| NET-01 网络拓扑 | 本地通过 · LINK-02 | 全局物理、动态接入与管理路径 | [实现与验证](changes/2026-12-15-topology.md) | 实机与大规模现场验收待补 |
| SPP-01 四页运维工作台 | 验证通过 · P1 · SPP-02 | 用户 T01–T09，真实扫描、MAC 策略、VCT 与台账联动 | V9/V10、隔离 PostgreSQL 和三分辨率 15 项浏览器验证。 [原方案](archive/plans/2026-12-09-spp-network-operations-original.md) · [交付证据](changes/2026-12-09-spp-network-operations.md#验收证据) | 继续 SPP-02 现场验收，确认运行中恢复、快照与稳定端口身份、权限、告警联动和现场截图。 |
| SPP-02 真实 SNMP、SSH 与 VCT | 阻塞 · P0 · DEP-01、现场交换机及 VCT 维护窗口 | SPP T08 与 ADR-025/027，确认目标机型的实机兼容性 | 隔离验证覆盖扫描、定向重试、权限和 V20 的交换机失败反馈。H3C 转发表乱序已修复，后续 SNMP 超时据现场反馈已消除。[SNMP 诊断](changes/2026-12-11-snmp-collection-diagnostics.md) · [运维失败反馈](changes/2026-12-14-vct-ssh-diagnostics.md) | 在目标部署复验 SNMP、SW1 指纹探测和两台交换机的只读 SSH 测试，核对真实端口绑定、MAC 流转与厂商 VCT 回包。[现行回归](regression/spp-network-operations.md) |
| DTU-01 系统配置与 DTU 下发任务 | 验证通过 · P1 · DTU-02、DEP-01 | 基础资料及系统配置 T06–T09，保留租户范围、任务及设备级结果 | V7 审计与 V8 任务闭环通过隔离验证。 [实现及验证](changes/2026-12-09-basic-data-system-config.md) | 核对实际 MQTT 租户、邮件、控制测试及真实成功/部分失败/超时；用固件原始回包验证配置版本，不能以发布成功作为设备成功。v3 起只支持按租户广播，指定下发与重试入口已关闭，现场核对页面提示、历史任务展示及 1011 跳过记录。 |
| LINK-01 RFID 台账与端口链路现场复验 | 验证通过 · P1 · DTU-02、SPP-02 | ADR-034、JUMPER_STATUS 重复登记、配线架首次上架及后台刷新 | RFID 台账独立于交换机诊断；重复登记与首次上架修复已有专项证据。 [台账](changes/2026-12-03-panel-rfid-ledger.md) · [身份](changes/2026-11-30-jumper-status-panel-identity.md) · [首次上架](changes/2026-11-30-device-panel-placement.md) | 用真实 DTU/RFID 复验同地址重注册、预期 UID 与跳线台账、端口实时刷新、独立 SNMP 变化及回滚。 |
| OPS-01 告警、工单与通知现场闭环 | 阻塞 · P1 · DEP-01、DTU-02、目标 SMTP 与真实告警 | 原 P1-1～P1-6 的告警证据、处置、幂等及通知，逐条核对仍适用范围。 [历史候选 PR](https://github.com/ttonghao-thao/smart-patch-panel/pull/14) | 当前 V1 有告警事实、规则证据、时间线及工单唯一约束，API 已覆盖转单、处置与日志。映射/下发回归分别见 LINK-01、DTU-01。 [原证据](changes/2026-08-14-alert-evidence-timeline.md) | 先区分当前实现与未合并 PR 的独有行为。现场核对真实告警证据、角色、一次转单、状态日志、邮件及失败记录。 [业务回归](regression/service-center-command-query.md) |
| DTU-02 Broker、心跳、LED 与 OTA | 阻塞 · P0 · DEP-01、现场 Broker/固件/硬件 | MQTT 协议与设备、监控回归，设备执行按真实证据确认 | 隔离验证已覆盖 DTU 心跳恢复、入站与查询，多层 Topic 和后台刷新有专项记录。 [恢复](changes/2026-12-01-cad-resource-dtu-recovery.md) · [刷新](changes/2026-11-30-device-runtime-refresh.md) · [设备验收](regression/system-device-and-ota.md) | 接入现场 Broker 与设备，验证断线重连、重注册、回包时序、LED/OTA 和异常补偿。保存原始消息、命令与实际设备结果。v3 回包形态（1008、失败 result 为空、READ_PANEL_STATUS 回包落在面板状态主题）和 .tar.gz OTA 待现场核对。 |

<a id="platform"></a>
## 部署、前端及治理

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| DOC-03 架构治理 | 文档核验完成 · DOC-02 | 分层加载与存量审计 | [报告](changes/2026-12-27-governance.md) | [风险清单](TECH_DEBT.md)分项接续 |
| DETAIL-01 详情优化任务 | 已实施 · 本地走查 | 全菜单展示 | [方案](详情优化任务.md) | [回归与现场边界](changes/2026-12-28-detail.md) |
| AUTH-02 权限复核 | 本地联调 | 菜单隔离、只读操作、共享查询与撤权 | [实施和验证](changes/2026-12-27-menu-audit.md) | 多实例跨进程撤权待单独验证 |
| AUTH-01 用户授权 | 本地联调 | 固定 admin、两类可分配角色、按菜单授权 | [实施和验证](changes/2026-12-26-account-access.md) | 云端升级前复核现有账号权限 |
| DEP-06 镜像精简与分包升级 | 本地验证 | 前后端复制权限、CAD 依赖裁剪、核心与 CAD 独立升级 | [记录](changes/2026-12-29-dep06.md) · [手册](DEPLOYMENT.md#partial-upgrade) | 待 Linux 双架构与目标机验收 |
| DEP-05 独立 Broker | 本地验证 | SPP 独立启停，30 秒最多重试 10 次，启用行测试恢复订阅 | [实施记录](changes/2026-12-20-mqtt-independent.md) | 待现场迁移与 DTU 验证 |
| DEP-04 基础镜像与按需构建 | 验证通过 · 隔离 ARM64 | 基础镜像单独导入、跳过 CAD、无缓存更新和分步启停 | [脚本与验证](changes/2026-12-20-platform-deployment-plan.md#dep04) · [分步手册](DEPLOYMENT.md#step-by-step) | 待原生 x86 及目标机复验 |
| DEP-03 Linux ARM64 支持 | 验证通过 · 本地隔离 | x86 与 ARM64 统一 JRE，保留 Compose 入口 | [实施和回归](changes/2026-12-20-platform-deployment-plan.md) | 待原生 x86 整栈、目标 ARM、设备和恢复验收。Windows 仍按 P01 延期。 |
| DEP-01 云端版本和整栈验收 | 阻塞 · P0 · 目标 Linux、访问及备份 | Linux Compose 正式交付、整栈重启、备份和恢复 | 已统一构建发布入口，V1–V10 空库、V8→V10 升级在隔离 PostgreSQL 有证据。 [部署](DEPLOYMENT.md) · [SPP 验收](changes/2026-12-09-spp-network-operations.md#验收证据) | 先只读确认提交、镜像、Flyway、容器和配置版本。再对获准目标核对 Nginx、角色、实时通道、CAD、导入/报表、Broker、重启和同点备份恢复。[取证](DEPLOYMENT.md#生产基线只读取证) |
| DEP-02 主线与发布候选选择 | 待确认 · P0 · DEP-01 生产版本、CI-01、候选发布授权 | DOC-02 当时发现主线回退、分支未合并和历史 PR 的迁移冲突，保持现有分支 | 主线和开发分支对象已核对。主线回退后自动合并模拟无文本冲突，旧告警 PR 存在内容和 V8 冲突。 [分支证据](changes/2026-12-12-document-governance.md#基线与分支) | 发布前由责任方明确目标分支/提交和机柜回退适用范围，核对证据与迁移版本。对 PR #14 单独判定保留需求，禁止复用其 V8；经对应 CI、隔离升级和验收后确认候选。 |
| CI-01 工作流解析与远端诊断 | 已拆分大屏基线 · P0 | 按[工作流](../.github/workflows/ci.yml)分支过滤触发，fix/spp-v3 直接推送不匹配 | [工作流修复和验证](changes/2026-12-13-ci.md) | 用户离线按交付 SHA 核实五项作业结论及后端全量执行数、失败、错误和跳过数 |
| SEARCH-01 后台全局搜索 | 本地通过，现场待验 | 管理菜单共用搜索，综合大屏除外，信息点直达网络拓扑 | [方案与验收](SPP-global-search-design.md) · [离线原型](spp-global-search-prototype.html) | [实施记录](changes/2026-12-26-global-search.md) · [部署回归](regression/README.md#search)。 |
| UI-01 五页 UI 原型 | 验证通过 · P1 · DEP-01 | 前端原型方案，建立统一主题、分栏和权限 | 五页原型已实现并有本地验证。 [原型记录](changes/2026-11-29-frontend-ui-prototype.md) | 云端按三种分辨率验证实际数据、角色及实时刷新，确认后解锁 UI-02。 |
| LIST-01 业务列表 | 本地回归 · 待部署 | 名称与解释分开，按内容分配列宽 | [实施与验收](changes/2026-12-29-table-layout.md) · [列表规则](FRONTEND_UI.md#业务列表) | 复核现场长名称、权限、触屏和已保存的列偏好。 |
| UI-02 UI 规范推广 | 待实施 · P2 · UI-01 云端确认 | 项目原 NEXT：将已确认规则应用到型号编辑等页面 | SPP 等专项已有独立交付，不视为所有页面已推广。 [UI 规范](FRONTEND_UI.md) | 先明确剩余页面和各页验收范围，再按影响逐页实施。复验表格、操作入口、权限与布局。 |
| PERF-01 大屏与菜单响应 | 本地通过，待部署 | CAD 底图优先、DTU 监控列表、机柜离页 | [变更与验证](changes/2026-12-29-perf01.md) | 现场复核传输压缩、首屏时间及鉴权期间菜单跳转 |
| SCREEN-01 综合运营大屏 | 验证通过 · P1 · DEP-01、现场告警 | 双主题三栏、图纸 3D/2D、告警定位及六项指标 | 本地隔离浏览器验证，生产实图待验。 [专项变更](changes/2026-11-30-operations-screen.md) | 在目标云端验证真实告警、设备定位、楼层下钻和不同角色的可见性。 [回归](regression/operations-screen-digital-twin.md) |
| REQ-01 历史需求适用性及边界 | 待确认 · P2 · 需求责任方 | 早期功能表包含 SNMP/LLDP、全网链路和跨楼宇 GIS，保留来源与现行状态映射 | 已核对功能表、旧缺口分析、PROJECT_CORE 和有效 ADR；当前 SNMP、规划链路与独立诊断已有实现。两份工作簿的第 6、8 行对楼层电子地图及弱电间描述有差异。 [历史差异](archive/reference/2026-06-09-full-requirements-gap-analysis.md) · [有效边界](PROJECT_CORE.md) | 用户明确恢复前保持当前范围。复核实际比例、放线估算、图纸导入范围、多柜跨柜连接及旧表其他条款；按原始逐行覆盖保留未确认项。 [原始覆盖表](archive/baseline-2026-09-12/reports/CODE_DOCUMENTATION_CONSISTENCY.md#82-功能工作簿逐行覆盖判定) |

## 延期

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| P01 Windows 原生生产部署 | 延期 · P2 · 用户重新授权 | 已确认暂缓，保留 Windows 开发和 Linux Compose 分工 | 原方案与暂停决定保留。 [决定](DECISIONS.md#superseded边界) · [设计归档](archive/designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md) | 仅在用户恢复需求时重核服务、数据库、Broker、升级与恢复，不影响现有 Linux 发布。 |

## 历史结项和范围边界

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| DOC-01 文档、任务与上下文治理 | 验收完成 · P1 · 无 | 首轮治理，归并入口、保留未完任务并建立检查点 | 文档归档与链接验证完成，`77978ab` 和 `fc39040` 已发布。 [治理记录](changes/2026-12-09-document-governance.md) | 当轮交付已闭合。遗留业务验收由当前条目跟踪。 |
| DOC-02 项目文档、生产基线与上下文治理 | 验收完成 · P1 · DOC-01 | 2026-12-12 用户委托，校准当前有效知识、恢复和生产证据 | 分支/源码/历史证据对照，校准唯一台账、运行基线和阅读入口，文档治理检查通过。 [本轮记录](changes/2026-12-12-document-governance.md) | 治理文档随当前分支独立提交交接。生产基线与现场由 DEP-01 等条目跟踪。 |

- C 系列保留原编号，待验收 C02 对应 DTU-01、C10 对应 LINK-01/DTU-02、C20/C21 对应 CAD-01/03/05。S04-01 对应 DEP-01 中的现场权限/实时通道验收。历史 D01–D10 保留裁决，O01–O06 已完成当期验证。 [C/D 核对](archive/baseline-2026-09-12/reports/BASELINE_REVIEW_AND_REMEDIATION.md) · [O01–O06](changes/2026-09-12-optimization-and-schema-reset.md)
- WebSocket 一次性票据和 Excel 预览仍按单 Backend 进程工作。横向扩容或跨重启持久化是需确认前置的方案，不列为已支持能力。历史时点存量报表、SNMPv3 及未经确认的历史模块范围见 [系统边界](PROJECT_CORE.md) 和 [有效决策](DECISIONS.md)。

<a id="topics"></a>
## 按专题查阅

| 主题 | 先读 | 按需证据 |
|---|---|---|
| CAD | [接口契约](INTERFACES.md#cad) · [领域模型](DOMAIN_MODEL.md#informationpoint与导入候选) | [整改](changes/2026-12-01-cad-v2-remediation.md) · [CAD 回归](regression/cad-building-import.md) |
| 机柜与资产 | [二维机柜](rack-visualization-redesign.md) · [领域模型](DOMAIN_MODEL.md) | [机柜回归](regression/rack-and-port-link.md) |
| MQTT、DTU、SPP | [MQTT 接口](INTERFACES.md#mqtt-topic与payload) · [v3 适配方案](SPP-mqtt-v3-design.md) · [SPP 接口](INTERFACES.md#spp-operations) | [架构](ARCHITECTURE.md#mqtt-v3) · [回归](regression/README.md) · [协议源](线架系统功能需求与MQTT协议设计v3.md) · [设备与 Modbus 协议](线架系统功能需求与MQTT协议设计.md) |
| 告警、工单、大屏 | [REST 目录](INTERFACES.md#rest) · [运维记录](DOMAIN_MODEL.md#operations) | [服务中心回归](regression/service-center-command-query.md) · [大屏回归](regression/operations-screen-digital-twin.md) |
| 部署与验收 | [部署](DEPLOYMENT.md) · [运行配置](INTERFACES.md#config) | [CI](../.github/workflows/ci.yml) · [回归](regression/README.md) |
| 设计分歧、提交历史或任务起因 | [决定](DECISIONS.md) · [变更索引](changes/README.md) | [归档索引](archive/README.md) |
