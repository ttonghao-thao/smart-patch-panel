# DOC-02 项目文档、生产基线与上下文治理

## 执行检查点

| 阶段 | 本次交付 |
|---|---|
| 1 基线取证 | 已完成。比对工作区、远端、共同祖先、回退和 DOC-01 之后的增量 |
| 2 分专题校准 | 已完成。对照当前源码、迁移、契约、有效决定和范围验证 |
| 3 台账与入口收敛 | 已完成。更新任务、生产证据口径和跨会话恢复信息 |
| 4 验证与交接 | 已完成工作区交付验证，保留独立提交边界 |

## 整理前的问题

DOC-01 已完成归档、24 项台账和 CAD 原矩阵索引。本次沿用其有效证据与文档分工。其后机柜宽度及 H3C 采集诊断已经提交，恢复检查点仍指向 `5170bac`。原台账混用了旧样张症状、不同浏览器矩阵和最新提交状态，且未记录可核实的生产版本。核心文档中用户缓存位置、运行 Schema 版本及历史 V17 的表述互相冲突。主线机柜改版回退及未合并的历史告警 PR 也缺少当前入口。 [DOC-01](2026-12-09-document-governance.md)

## 基线与分支

| 基线 | 已核实结果 |
|---|---|
| 开发 | 初始工作区干净。`fix/cad-recognition-audit` 的 HEAD、上游和 GitHub ref 均为 `c709e5dbb16c41c027ea1e94c28c5f3695ff2d5e`，ahead/behind 为 0/0 |
| 共同基线 | 本机 `main` 及共同祖先为 `1896776b8f602e05871a7417d4fa2a2ffa820168`。首次上架、DTU 状态刷新、CAD 旧引擎超时整改等已在共同历史。开发分支多 29 个提交，其中 `61c4395` 合入资源隔离与心跳修复，相关支线已在开发分支历史 |
| 远端 main | `c4dcf270f0da39e2a10f35fbadd506b1c0a79408`，本机 main 落后两提交。主线独有 `766dfdb` 引入二维机柜，随后的 `c4dcf27` 整体回退，最终树与共同祖先相同，运行迁移仅 V1。开发分支 `3cace42` 含同主题改版及分支适配，后续双面、尺寸、样张修复继续演进 |
| 未合并及合并风险 | 开发分支独有 CAD V2 和修复、RFID 台账、机柜、资料/DTU、SPP 运维、V2–V10 及 DOC-01 后续增量。与远端 main 的对称差 2/29。只读工作区模拟 `git merge-tree --write-tree --name-only origin/main HEAD` 退出 0，结果树等于 HEAD。候选会重新带入 main 已回退的机柜能力，需核对回退原因与发布范围 |
| 历史告警分支 | PR #14 的 `9530e00` 仍开放且未进入两条基线。开发分支合并模拟有 20 个冲突路径，包括 MQTT、告警、工单、测试和前端。PR 的独立 V8 文件同时会与现行 DTU 参数 V8 重号，并重复定义现行 V1 已有的部分告警对象。按 OPS-01 / DEP-02 比较独有需求和替代行为。 [PR #14](https://github.com/ttonghao-thao/smart-patch-panel/pull/14) |
| DOC-01 增量 | `77978ab` 已发布治理，`fc39040` 记录发布检查点。`dff5fe2` 更新机柜与 8 张内置图，`8258ea2` 更新 SNMP 兼容及诊断，`c709e5d` 补现场超时和验收记录。最后一提交未改业务文件 |
| 最近业务验证 | `8258ea2` 对应 12-11 记录，隔离 PostgreSQL 16.9 新库 Flyway V1–V10 与 Backend 启动、20 项定向验证和 SNMP4J UDP 回环通过。全量后端 512 项中 507 通过、4 跳过、1 失败。后端 JAR、前端生产构建及 153 项前端单测通过。 [验证记录](2026-12-11-snmp-collection-diagnostics.md#验证) |
| 机柜与早期隔离证据 | `dff5fe2` 的专项宽度与端点精度通过；组合矩阵 12 通过、9 失败、3 跳过，三类失败在 `fc39040` 复现。SPP 四页 15 项、V8→V10 升级和 CAD 实图均有各自较早基线。 [机柜](2026-12-10-rack-panel-width.md#验证) · [SPP](2026-12-09-spp-network-operations.md#验收证据) · [CAD](2026-12-01-cad-v2-remediation.md) |
| GitHub CI | `dff5fe2`、`8258ea2`、`c709e5d` 的运行均返回 failure 和空 jobs；最新失败日志不可取。静态确认 CAD 依赖安装的未引用 `--only-binary=:all:` 使 YAML 扫描失败，当前第 211 行第 71 列，最早在 `ce0798f` 的 CAD V2 工作流可复现。`origin/main` 可解析。内存中将命令改为块标量即可解析。当前声明只触发 main 的 push/PR，而远端记录含开发分支 push，仍需后续运行证据归因。 [缺陷位置](../../.github/workflows/ci.yml#L211) [机柜运行](https://github.com/ttonghao-thao/smart-patch-panel/actions/runs/48456487306) · [SNMP 运行](https://github.com/ttonghao-thao/smart-patch-panel/actions/runs/48718903791) · [HEAD 运行](https://github.com/ttonghao-thao/smart-patch-panel/actions/runs/48718950931) |
| 生产 | 用户确认系统已运行一段时间；本次没有可归属的已授权目标实例地址或只读入口。GitHub Deployments 与 Environments 结果均为空。现场 SNMP 诊断可追溯到容器网络和设备响应，无法据此确定部署版本。生产提交、镜像 ID/标签、数据库 Flyway、容器状态、关键配置版本及该候选的现场验收均未知。 [只读取证](../DEPLOYMENT.md#生产基线只读取证) |

## 源码、设计及验收对照

以下能力按上述开发基线核对。历史测试和现场证据分别绑定原范围，待办统一以 [TASK_BOARD](../TASK_BOARD.md) 为准。

| 专题及原要求 | 当前实现与有效决定 | 差异及后续验收 |
|---|---|---|
| 架构、权限、日志 | Compose 按单 Backend 拓扑交付，Redis 为 Spring 业务缓存，`CustomUserDetailsService` 的鉴权缓存为进程内。JWT、短票据、Principal 审计与协议原文依据 ADR-006/030；`SecurityConfig`、`WorkOrderActionService`、`V7__system_config.sql` 分别佐证。 [架构](../ARCHITECTURE.md) · [认证](../INTERFACES.md#auth) | 纠正 Redis 误述。Excel 预览与短票据沿用进程内有效边界。真实角色、实时通道、日志与通知按 DEP-01 / OPS-01 核对 |
| Schema、升级与备份 | ADR-011/033、`application.yml` 与运行目录表明合并 V1 后追加，V7 扩展原角色约束，V8 为 DTU，V9 为采集事实，V10 为角色。Compose 和构建脚本核对 Backend/Frontend 版本，备份需关联运行版本及上传目录。 [Schema](../DOMAIN_MODEL.md#schema) · [部署](../DEPLOYMENT.md) | 修正运行文档截断到 V8 及旧 V17 表述。旧链直接接管和生产同点恢复无已确认通用证据，DEP-01/02 |
| CAD 图纸与发布 | ADR-028 与 V2 整改要求单引擎、候选后复核、正式发布保留来源。`CadImportService`、`CadPlanPublication`、`cad-converter/app.py` 支持队列、选区、版本保护及事务发布。老引擎留历史离线对照，生产回退依赖升级前同点备份。 [现行契约](../INTERFACES.md#cad) · [原矩阵](../archive/reference/2026-12-01-cad-v2-independent-acceptance.md#9-需求追溯矩阵) | 栅格瓦片降级及底图换版须核对 B 级约定。D02/D03/D07/D09/D10/T27 的跨图、指标、压力与恢复缺口仍在 CAD-01～07；候选数量及隔离恢复证据限原范围 |
| 机柜、U 位与样张 | 当前按尺寸定义安装区。RackCanvas 共用布局和全柜视图，RackDeviceItem 对齐样张与热区；型号背面以 V5 字段为准，背面只读。保留样张和当前规划端口身份。 [设计与验收](../rack-visualization-redesign.md) · [宽度验证](2026-12-10-rack-panel-width.md#验证) | 最新 DTU 样张 18→16 与先前 AUX1→25 / 2U 三候选是不同基线症状。现场比例及既有浏览器失败由 RACK-01～03 核对 |
| 资料、配置与 DTU 任务 | V6 资料分类，V7 审计，V8 固化参数版本、任务、设备和尝试。现行 `DtuConfigTaskService` 与入站处理以回包确认，按指定目标重试。 [T01–T09 追溯](2026-12-09-basic-data-system-config.md) | 资料历史编码、邮件和固件实际配置版本缺现场核验，ASSET-01 / DTU-01 |
| SNMP、MAC 与 SSH VCT | ADR-025/027。真实 v1/v2c 采集复用 `NmsSnmpPollingService`；明确绑定配置端口；`NmsMacMonitoringService` 与 VCT worker 分别处理快照、MAC 策略及真实 CLI。V9 保存扫描与执行事实。 `8258ea2` 容忍两列 FDB 乱序并记录失败阶段。 [原方案](../archive/plans/2026-12-09-spp-network-operations-original.md) · [现行回归](../regression/spp-network-operations.md) | 最近从容器读 `sysName.0` 仍超时，现场连通、机型指纹、实际线对和失败重试仍由 SPP-01/02 验收 |
| MQTT、RS485、RFID 与规划 | ADR-004/023/034。活动 Broker、收件箱及关联入口见 `PahoMqttGateway`、`MqttMessageProcessor`；协议身份维持 DTU+地址。V4 和规划核验服务保存预期 UID 与实测差异；交换机观测独立。 [设备协议](../线架系统功能需求与MQTT协议设计.md) · [RFID 变更](2026-12-03-panel-rfid-ledger.md) | 实机重注册、心跳、LED、OTA、真实 UID 与链路联动由 LINK-01 / DTU-02 验收。历史精确实际跳线推断按 ADR-034 的替代范围处理 |
| 告警、工单、大屏 | 现行 V1 收录时间线/事件事实和一告警一工单唯一约束，`WorkOrderActionService` 按告警行锁防重，`AlertCenterController` 管处置，`ScreenController` 提供资源及指标大屏。告警证据功能沿用后续实现，历史 PR 的 P1-1～P1-6 逐条对应 OPS-01 / LINK-01 / DTU-01。 [告警证据](2026-08-14-alert-evidence-timeline.md) · [大屏回归](../regression/operations-screen-digital-twin.md) | 旧证据中的 V11 是折叠前迁移号，PR 的 V8 同样只作历史候选。目标告警、邮件、角色和大屏联动由 OPS-01 / SCREEN-01 验收 |
| 历史工作簿与 UI | 本轮保留两份原始功能工作簿、原 CAD 交付说明、验收矩阵、协议和回归记录。五页原型已有隔离验证，推广边界按现行 UI 规范。 [档案索引](../archive/README.md) · [UI 规范](../FRONTEND_UI.md) | UI-01/02 待目标验收与推广；工作簿历史需求适用性及两份表第 6、8 行差异由 REQ-01 确认 |

## 文件与任务交付

- 新增本记录；`docs/changes/README.md` 收录 DOC-02 和 DOC-01 后的机柜、SNMP 专项记录。
- 修改 AGENTS、README、CONTRIBUTING 和 PROJECT_CORE，收敛默认入口、职责和交付规则。技术栈明细转由 ARCHITECTURE 管理，运行 Schema 版本清单归 DOMAIN_MODEL，其他文档以链接引用。
- 修改 ARCHITECTURE、DOMAIN_MODEL、INTERFACES、DEPLOYMENT、FRONTEND_UI、DECISIONS 和 LESSONS_LEARNED，校准实际缓存位置、迁移链、CAD 发布回退、取证、机柜及历史决策边界。
- TASK_BOARD 将 DOC-01 移入历史结项，将 P01 放入延期，保留 CAD、RACK、ASSET、SPP、DTU、LINK、DEP、CI、UI、SCREEN、REQ 原编号。新增 OPS-01、DEP-02 和 DOC-02，补 C 系列待验收的现行映射。其他历史仍按原路径查阅。文件合并、移动和删除均为 0。
- 27 项编号中，活跃 24 项，包括阻塞 7、验证通过待更高范围验收 7、待实施 5、待确认 3、编码完成待验证 2。另有延期 1、文档结项 2。实施中及取消均为 0。历史 CAD 280 项和 C/O 系列索引独立于当期执行单元。
- 修复历史一致性报告中指向当前 README 和旧转换器行号的 6 处引用，改为原审计提交的不可变链接；同步现有归档清单的归档副本摘要，保留原文摘要。
- 当前 Git 范围为 14 份 Markdown 修改、1 份新增 Markdown 和归档清单摘要更新。本轮按用户授权，以独立提交 `docs: 校准项目知识与生产证据基线` 交付到 `fix/cad-recognition-audit`。提交身份以本记录所在提交为准。

## 默认上下文大小

前后均取 AGENTS、PROJECT_CORE 和 TASK_BOARD 从恢复标题到下一二级标题之前的内容（含 Markdown 和末尾空行）。旧版以 `c709e5d` 为准，README 和任务详细章节均按需。字符为 Unicode 码点（含换行），行使用 `splitlines()`，估算 Token 采用每个非 ASCII 字符 1、每 4 个 ASCII 字符 1，每段向上取整后相加。

| 默认入口 | 字符 整理前 → 后 | 行数 整理前 → 后 | 估算 Token 整理前 → 后 |
|---|---:|---:|---:|
| AGENTS | 1,597 → 1,658 | 34 → 34 | 903 → 928 |
| PROJECT_CORE | 1,439 → 1,080 | 38 → 19 | 755 → 510 |
| 恢复检查点 | 696 → 557 | 8 → 8 | 431 → 278 |
| 总计 | 3,732 → 3,295 | 80 → 61 | 2,089 → 1,716 |

同口径减少 437 字符（11.7%）、19 行（23.8%）、估算 373 Token（17.9%）。AGENTS 增量来自阶段更新和生产升级后的治理规则。

## 验证结果

- 执行原仓库治理脚本，使用发布包 SHA-256 验证后的临时 PowerShell 7.7.1。脚本通过，覆盖 872 个跟踪文件及 10 个 Flyway 版本。另核对协议源与发布副本原始字节、运行迁移链及 52 个归档摘要。
- 全库扫描 255 份 Markdown、1,651 个本地引用，其中 174 个行号定位，修复历史报告的 6 个越界链接后无失效链接。替换目标的原审计提交及对应行号由 Git 对象核对。27 个台账编号唯一、任务依赖无环；CAD 矩阵 280 个原编号及对应状态保留。
- 模拟新会话仅读 AGENTS、PROJECT_CORE 和恢复检查点，找到了开发 HEAD、范围测试基线、未知生产状态和当前工作。按编号打开 RACK-03、CAD-03、DEP-01、CI-01，可以定位最新样张失败、旧矩阵与标注门槛、只读取证入口和 YAML 缺陷位置。模拟依赖仓库文档与工作区补丁。
- Git 差异仅文档和归档摘要，`git diff --check` 通过。Compose 和应用配置可解析，现行 CI YAML 确认有解析缺陷。业务构建、设备动作、生产连接与部署此次均未执行，本文的既有测试结果仍绑定各自基线。

## 后续顺序与未知项

1. 优先取得 DEP-01 的已授权只读版本证据。CI-01 先修复 YAML，再复验远端作业及启动诊断。RACK-03 的可复现样例和 CAD-03 的独立标注可并行准备。
2. 按 DEP-02 明确发布候选、主线回退范围及历史告警 PR 的处置，再核对备份恢复、迁移和候选整栈结果。
3. 在对应窗口完成 DTU-02、SPP-02、LINK-01 与 OPS-01；在这些平台和设备验收基础上确认 CAD-04/05 和大屏。CAD-01/02/07 的设计质量工作按标注条件推进。
4. 现场证据齐备后再安排 UI-02，并由原需求责任方确认 REQ-01。P01 保持延期。

未知项包括生产发布身份及配置、主线回退的现场责任方结论、GitHub 无作业运行记录的最终归因、实际设备及图纸验收、历史现场记录中未进入仓库的原件。SPP 的 12 对隔离截图本机仍可按 `build/spp-network-operations/screenshots.md` 查阅，该目录由 Git 忽略，跨终端仅能自动恢复仓库内的验收摘要。需从相应责任方或已授权证据入口确认。该次对照仅文档治理。
