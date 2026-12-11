# 项目任务台账

## 恢复检查点

- 更新于 2026-12-09。工作分支 `fix/cad-recognition-audit`，最近一次业务代码验证基线为 `5170bac9f4e448b29458c2eae9cbf542abd01374`，运行结构为 Flyway V1–V10。
- DOC-01 的文档整理和归档已发布至同一分支，归档提交为 `77978ab`。换会话先运行 `git status --short --branch` 和 `git log -5 --oneline`，以实际工作区状态确认是否有后续本地改动。从其他终端恢复时核对该分支的跟踪关系并按 fast-forward 同步。
- 最近一次对该代码基线的范围验证为 2026-12-09，前端生产构建和 153 项单测通过，设备保存、SNMP 采集、迁移基线后端定向 21 项通过。SPP 隔离验收、CAD 历史实图结果和机柜首轮结果各有独立基线。全量后端仍复现 RACK-03 的样张识别失败，既有设备/机柜浏览器失败也在该项跟踪。远端运行信息归 CI-01。
- 恢复顺序为确认目标发布环境和备份，并行推进 RACK-03、CI-01 与 CAD 阻塞项的输入收集，再按相关任务执行业务回归。UI 推广及历史条目确认排在现有链路风险之后。Windows P01 继续延期。
- 从 [AGENTS](../AGENTS.md) 和 [PROJECT_CORE](PROJECT_CORE.md) 确认边界，定位本页任务编号，再读 [按专题查阅](#topics) 的相关内容、源码和用例。旧记录按编号和链接检索。

## 状态口径

| 状态 | 判定 |
|---|---|
| 待确认 | 原始范围、授权或历史证据尚需判定 |
| 待实施 | 已识别需实现或补测的工作 |
| 实施中 | 正在按任务推进 |
| 阻塞 | 缺必要环境、输入、前置任务或授权，禁止据此宣告验收 |
| 编码完成 | 实现已交付到代码，规定验证仍有失败或未完成 |
| 验证通过 | 已注明范围的验证通过，剩余现场或上线门槛见同一行 |
| 验收完成 | 规定环境、数据及责任方的验收证据都已归档 |
| 延期 / 取消 | 有明确决策，保留来源和恢复条件或取消依据 |

下面按项目执行单元计数。CAD 原报告的 280 项逐条证据通过行内原编号链接追溯，独立于本表计数。P0 为发布/验收门槛，P1 为当前质量与运行工作，P2 为后续能力或范围核查。编号分配后保持稳定。

<a id="blocked"></a>
<a id="cad"></a>
## CAD

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| CAD-01 重识别差异与坐标 | 待实施 · P0 · CAD-03 标注 | D02/D03，跨版本保留人工复核和正式资产位置 | V3 人工保护、房间孔洞投影、图框/楼层采纳及事务复验。 [第二轮整改](changes/2026-12-01-cad-v2-remediation.md#第二轮整改) | 补跨文件稳定匹配、资产/管线差异及未检出旧图框的显式处理；用多图改版验证候选 ID、历史坐标、主辅图切换和正式发布。 |
| CAD-02 跨图识别与版本化契约 | 待实施 · P1 · CAD-01 | D09/D11，按原设计核对跨图模板、融合和完整请求契约 | 已有选区提取、CAD 尺寸证据、嵌套验证及队列选项快照。 [约束与缺口](changes/2026-12-01-cad-v2-remediation.md#第二轮整改) | 先按原矩阵拆分实现和实图验收项。覆盖跨图批量、设计院/工程作用域、立面 U 位、跨层连接、复杂图元和 REST 配置版本，明确失败反馈与回滚。 |
| CAD-03 真实图纸质量与指标 | 阻塞 · P0 · 标注集、原设计与 E01–E13 | D07/D12 和 F113，冻结质量分母及分楼层/专业标注 | 首轮结论和 280 项矩阵已入库，第二轮保留来源证据并验证编号冲突。 [原矩阵](archive/reference/2026-12-01-cad-v2-independent-acceptance.md#9-需求追溯矩阵) · [实图对照](changes/2026-12-01-cad-v2-remediation.md#同一原图的实际候选对照) | 二层漏检、低置信文字和归属/线路待验。取得独立标注和原脚本后重跑，按原阈值报告精确率、召回率、F1、归属与解析覆盖率。候选数不能替代准确率。 |
| CAD-04 目标 Linux 资源与执行恢复 | 阻塞 · P0 · DEP-01 目标机及真 cgroup | D01/D10，冷构建与 4 CPU/8 GiB 实际限制 | Python 健康探针已替换旧命令，隔离运行验证单槽、取消及 CAD/Backend 重启。 [执行证据](changes/2026-12-01-cad-v2-remediation.md#linux-资源证据与外部阻塞) | 受控环境的 `CgroupDriver=none`。用独立 cgroup 跑冷构建、四格式、并行负载、OOM/重启和临时文件清理。 [部署命令](DEPLOYMENT.md#cad-v2-升级) |
| CAD-05 正式发布、退役与回滚 | 阻塞 · P0 · CAD-01/03/04、LINK-01、旧发布备份 | D08/T27，当前源码维持单引擎，生产切换须通过质量和回滚验收 | V1 可由历史提交离线对照，隔离库已验证部分发布和备份恢复。 [生产切换条件](changes/2026-12-01-cad-v2-remediation.md#生产切换待完成项) | 取得旧镜像、同点数据库和上传目录，在目标隔离环境验证正式规划 Link、真实 MQTT/SNMP 并行、恢复及业务对账，再提交准入结论。 |
| CAD-06 几何、模板、拓扑及队列整改 | 验证通过 · P1 · CAD-03/04/05 | D04/D05/D06/D13，拒绝非法边界、防误用缩放、保留真实连通、保证队列原子性 | 已有孔洞、模板尺寸、T 接入与选区裁剪、真实 PostgreSQL 入队及事务回归。 [整改与复验](changes/2026-12-01-cad-v2-remediation.md#原缺陷与复验) | 跨单位历史模板、复杂参照、跨专业/层线路与正式发布仍依赖真实样本。按回归验明失败不会写入正式对象。 |
| CAD-07 B 级交付说明与实际能力对照 | 待确认 · P1 · CAD-01/02 | 交付说明要求稳定图框、主图、房间和点位复核，并曾描述栅格瓦片降级与底图切换预览。 [B 级说明](<CAD-DXF文件交付与系统处理说明（B级）.docx>) | 当前确认以已建楼栋、候选复核、SVG 与事务发布为准。 [现行接口](INTERFACES.md#cad) | 尚无瓦片降级的代码/验收证据，底图换版全流程仍有 CAD-01 缺口。先核对 B 级条款适用范围和实际失败路径，需保留的差异进入实现排期。 |

<a id="assets"></a>
## 资源、机柜及样张

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| RACK-01 机柜尺寸、正背面、全柜和端口刷新 | 编码完成 · P1 · RACK-03、DEP-01 | 实物尺寸图、双面和刷新反馈，保持热区、U 位和链路对齐 | 已有参数化 SVG、安装面校准、双面及全柜模式。设备样张横向统一到安装面外沿，三种视口的专项浏览器回归通过。 [设计](rack-visualization-redesign.md) · [样张宽度修复](changes/2026-12-10-rack-panel-width.md) | 现基线仍有浏览器用例失败。先处理 RACK-03，再用现场样张及安装耳复验真实比例、切柜/缩放/移动、背面只读和端点误差 ≤2 CSS px。 |
| RACK-02 交换机 SNMP 选填 | 编码完成 · P1 · RACK-03、SPP-02 | 用户确认先登记/上架、配置齐后再采集 | 前端表单和后端保存可空，采集端只纳入活动且配置完整的 v1/v2c；已复验 21 项定向后端测试。 [代码与历史证据](changes/2026-12-07-rack-dimensions-optional-snmp.md) | 设备表单既有 Playwright 用例失败。核对创建、上架、部分保存、清空停采及补齐恢复，再对真实交换机验收。 |
| RACK-03 样张识别和机柜浏览器基线失败 | 待实施 · P0 · 可用样张、同浏览器夹具 | 基础资料 T04 与 SPP T08 回归，修复 `AUX1` 识别及机柜/表单失败 | `AUX1` 被识别为 `25`，2U 替换样张在基础资料专项中只检出 3 个候选。设备 SNMP 表单、机柜容量/样张、链路移动三类失败已在旧基线复现。 [失败证据](changes/2026-12-09-spp-network-operations.md#验收证据) | 判定识别缺陷、素材偏差与夹具断言各自根因。复测端口类型和编号、与资产模型对应，以及 1920×1080、1440×900、1366×768 的三类浏览器用例。 |
| ASSET-01 基础资料与设备身份 | 验证通过 · P1 · DEP-01、RACK-03 | 基础资料 T01–T05，确认动态类型、品牌、房间/信息点、CAD 代入和资产身份 | V6/V7 与基础资料工作流已经通过隔离验证。CAD 按现有楼栋选择楼层和户型，未配置室/资料的资产保留业务边界。 [变更](changes/2026-12-09-basic-data-system-config.md) · [发布反馈整改](changes/2026-12-07-rack-fit-cad-floor-review.md) | 用生产备份隔离升级，核对既有编码和授权，再用现场图纸验证 CAD 发布到目标楼层；交换机样张单列 RACK-03。 |

<a id="operations"></a>
## 交换机、DTU、链路与现场设备

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| SPP-01 四页运维工作台 | 验证通过 · P1 · SPP-02 | 用户 T01–T09，真实扫描、MAC 策略、VCT 与台账联动 | V9/V10、隔离 PostgreSQL 和三分辨率 15 项浏览器验证。 [原方案](archive/plans/2026-12-09-spp-network-operations-original.md) · [交付证据](changes/2026-12-09-spp-network-operations.md#验收证据) | 继续 SPP-02 现场验收，确认运行中恢复、快照与稳定端口身份、权限、告警联动和现场截图。 |
| SPP-02 真实 SNMP、SSH 与 VCT | 阻塞 · P0 · DEP-01、现场交换机及 VCT 维护窗口 | SPP T08 与 ADR-025/027，确认目标机型的实机兼容性 | 隔离验证覆盖超时、逐台失败、定向重试和权限。现场定位 H3C 转发表乱序引起的 502，采集器支持两列 MAC 转发数据乱序并保留失败阶段。 [现行回归](regression/spp-network-operations.md) · [502 诊断记录](changes/2026-12-11-snmp-collection-diagnostics.md) | 在目标部署复验立即采集和失败目标重试，再逐机核对真实绑定、MAC 流转与厂商 VCT 回包。记录异常、耗时和未支持机型。 |
| DTU-01 系统配置与 DTU 下发任务 | 验证通过 · P1 · DTU-02、DEP-01 | 基础资料及系统配置 T06–T09，保留租户范围、任务及设备级结果 | V7 审计与 V8 任务闭环通过隔离验证。 [实现及验证](changes/2026-12-09-basic-data-system-config.md) | 核对实际 MQTT 租户、邮件、控制测试及真实成功/部分失败/超时；用固件原始回包验证配置版本，不能以发布成功作为设备成功。 |
| LINK-01 RFID 台账与端口链路现场复验 | 验证通过 · P1 · DTU-02、SPP-02 | ADR-034、JUMPER_STATUS 重复登记、配线架首次上架及后台刷新 | RFID 台账独立于交换机诊断；重复登记与首次上架修复已有专项证据。 [台账](changes/2026-12-03-panel-rfid-ledger.md) · [身份](changes/2026-11-30-jumper-status-panel-identity.md) · [首次上架](changes/2026-11-30-device-panel-placement.md) | 用真实 DTU/RFID 复验同地址重注册、预期 UID 与跳线台账、端口实时刷新、独立 SNMP 变化及回滚。 |
| DTU-02 Broker、心跳、LED 与 OTA | 阻塞 · P0 · DEP-01、现场 Broker/固件/硬件 | MQTT 协议与设备、监控回归，设备执行按真实证据确认 | 隔离验证已覆盖 DTU 心跳恢复、入站与查询，多层 Topic 和后台刷新有专项记录。 [恢复](changes/2026-12-01-cad-resource-dtu-recovery.md) · [刷新](changes/2026-11-30-device-runtime-refresh.md) · [设备验收](regression/system-device-and-ota.md) | 接入现场 Broker 与设备，验证断线重连、重注册、回包时序、LED/OTA 和异常补偿。保存原始消息、命令与实际设备结果。 |

<a id="platform"></a>
## 部署、前端及治理

| 编号及任务 | 状态 · 优先级 · 依赖 | 需求来源与目标 | 已完成与证据 | 剩余风险 · 下一步和验收 |
|---|---|---|---|---|
| DEP-01 云端版本和整栈验收 | 阻塞 · P0 · 目标 Linux、访问及备份 | Linux Compose 正式交付、整栈重启、备份和恢复 | 已统一构建发布入口，V1–V10 空库、V8→V10 升级在隔离 PostgreSQL 有证据。 [部署](DEPLOYMENT.md) · [SPP 验收](changes/2026-12-09-spp-network-operations.md#验收证据) | 记录目标分支和镜像版本，核对 Nginx、角色、实时通道、CAD、导入/报表、Broker、重启和备份恢复。验收由实际目标系统证据完成。 |
| CI-01 远端 CI 运行诊断 | 阻塞 · P0 · GitHub Actions 启动诊断 | 发布质量门槛，确认当前提交的远端检查可执行 | GitHub 为 `5170bac` 记录 failure，未返回作业、检查项或失败日志。 [运行记录](https://github.com/ttonghao-thao/smart-patch-panel/actions/runs/48339136035) | 向仓库维护者获取工作流启动诊断，再以授权的主线 PR 触发范围复验。以实际作业结果闭环，区分远端启动问题与本地 RACK-03 失败。 |
| UI-01 五页 UI 原型 | 验证通过 · P1 · DEP-01 | 前端原型方案，建立统一主题、分栏和权限 | 五页原型已实现并有本地验证。 [原型记录](changes/2026-11-29-frontend-ui-prototype.md) | 云端按三种分辨率验证实际数据、角色及实时刷新，确认后解锁 UI-02。 |
| UI-02 UI 规范推广 | 待实施 · P2 · UI-01 云端确认 | 项目原 NEXT：将已确认规则应用到型号编辑等页面 | SPP 等专项已有独立交付，不视为所有页面已推广。 [UI 规范](FRONTEND_UI.md) | 先明确剩余页面和各页验收范围，再按影响逐页实施。复验表格、操作入口、权限与布局。 |
| SCREEN-01 综合运营大屏 | 验证通过 · P1 · DEP-01、现场告警 | 深色三栏、大屏定位及六项数据指标 | 已实现并有浏览器及隔离记录。 [专项变更](changes/2026-11-30-operations-screen.md) | 在目标云端验证真实告警、设备定位、楼层下钻和不同角色的可见性。 [回归](regression/operations-screen-digital-twin.md) |
| REQ-01 历史需求适用性及边界 | 待确认 · P2 · 需求责任方 | 早期功能表包含 SNMP/LLDP、全网链路和跨楼宇 GIS，保留来源与现行状态映射 | 已核对功能表、旧缺口分析、PROJECT_CORE 和有效 ADR；当前 SNMP、规划链路与独立诊断已有实现。两份工作簿的第 6、8 行对楼层电子地图及弱电间描述有差异。 [历史差异](archive/reference/2026-06-09-full-requirements-gap-analysis.md) · [有效边界](PROJECT_CORE.md) | 用户明确恢复前保持当前范围。复核实际比例、放线估算、图纸导入范围、多柜跨柜连接及旧表其他条款；按原始逐行覆盖保留未确认项。 [原始覆盖表](archive/baseline-2026-09-12/reports/CODE_DOCUMENTATION_CONSISTENCY.md#82-功能工作簿逐行覆盖判定) |
| P01 Windows 原生生产部署 | 延期 · P2 · 用户重新授权 | 已确认暂缓，保留 Windows 开发和 Linux Compose 分工 | 原方案与暂停决定保留。 [决定](DECISIONS.md#superseded边界) · [设计归档](archive/designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md) | 仅在用户恢复需求时重核服务、数据库、Broker、升级与恢复，不影响现有 Linux 发布。 |
| DOC-01 文档、任务与上下文治理 | 验证通过 · P1 · 无 | 本次用户委托，归并入口、保留未完项并补恢复检查点 | 已核对代码基线、有效决策和历史验收，按主题整合当前文档并归档证据。 [治理记录](changes/2026-12-09-document-governance.md) | 本批 Markdown 已发布。后续任务按编号维护状态、证据和恢复检查点。 |

## 历史结项和范围边界

- C 系列及此前重建阶段保留原编号、测试范围和决定。O01–O06 已有实现及当期验证记录，历史结果不计入本页进行中的任务。 [重建基线](archive/baseline-2026-09-12/reports/BASELINE_REVIEW_AND_REMEDIATION.md) · [O01–O06](changes/2026-09-12-optimization-and-schema-reset.md)
- WebSocket 一次性票据和 Excel 预览仍按单 Backend 进程工作。横向扩容或跨重启持久化是需确认前置的方案，不列为已支持能力。历史时点存量报表、SNMPv3 及未经确认的历史模块范围见 [系统边界](PROJECT_CORE.md) 和 [有效决策](DECISIONS.md)。

<a id="topics"></a>
## 按专题查阅

| 主题 | 先读 | 按需证据 |
|---|---|---|
| CAD | [接口契约](INTERFACES.md#cad) · [领域模型](DOMAIN_MODEL.md#informationpoint与导入候选) | [整改](changes/2026-12-01-cad-v2-remediation.md) · [CAD 回归](regression/cad-building-import.md) |
| 机柜与资产 | [二维机柜](rack-visualization-redesign.md) · [领域模型](DOMAIN_MODEL.md) | [机柜回归](regression/rack-and-port-link.md) |
| MQTT、DTU、SPP | [MQTT 接口](INTERFACES.md#mqtt-topic与payload) · [SPP 接口](INTERFACES.md#spp-operations) | [回归](regression/README.md) · [协议源](线架系统功能需求与MQTT协议设计.md) |
| 部署与验收 | [部署](DEPLOYMENT.md) · [运行配置](INTERFACES.md#config) | [CI](../.github/workflows/ci.yml) · [回归](regression/README.md) |
| 设计分歧、提交历史或任务起因 | [决定](DECISIONS.md) · [变更索引](changes/README.md) | [归档索引](archive/README.md) |
