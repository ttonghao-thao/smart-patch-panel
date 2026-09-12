# 后续功能与文档精简计划

状态：已完成并归档。O01～O06、单一V1 Schema、文档分流/归档及核心入口同步已经实施；最终验证和提交见[变更记录](../../changes/2026-09-12-optimization-and-schema-reset.md)。本文保留实施前证据与验收设计，不再作为当前任务板。

四阶段及D01～D10已确认并完成上一轮实现。本计划不重新排期已关闭的C项；新增发现使用O编号。用户明确P01暂不实现，移出NEXT。这里的优化建议不是新增功能实施授权。

## 1. 待修复与待优化

下列为静态调用链证据，尚未在浏览器或生产数据上复现；验收步骤也是后续测试设计，不表示已经通过。

<a id="o01"></a>
### O01 报表筛选、结果与异步请求一致性（优先）

- 问题：先生成8月报表，再把日期改为9月但不点生成，图表仍为8月；导出和下钻却读取当前输入值，可能查到9月。快速切换报表时也没有请求序号/取消保护，旧请求可能晚返回并覆盖新结果。生成失败只提示错误，原结果仍显示。
- 证据：[ReportCenterPage](../../../frontend/src/pages/ReportCenterPage.vue)的`requestFilters`、`loadReport`、`exportReport`、`drilldown`均直接读取可变表单；[现有测试](../../../frontend/src/utils/reportContract.test.ts)只检查源码包含相同变量，不能验证时间先后的行为。
- 影响：用户可能把不同集合的汇总和明细当成同一张报表；这属于D09已确认口径的交互补强，不需要重新决定统计含义。
- 建议：保存最近成功生成的报表类型与筛选快照；输入变化时明确提示需重新生成或禁用关联动作；仅接受最新请求的响应，失败不得用新标题解释旧结果。
- 验收：覆盖改日期不生成、快速切换/乱序返回、请求失败、导出与下钻使用同一已生成集合。

<a id="o02"></a>
### O02 报表明细完整性与展示（优先）

- 问题：[ReportController](../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)的下钻固定`limit 100`且没有总数/翻页；页面没有截断提示。设备清单没有`count`字段，但页面仍为每行绘制`count ?? 0`柱图，显示没有业务意义的零柱。
- 影响：汇总超过100条时，用户无法从页面继续查看全部明细；设备清单的图表容易误导。
- 建议：下钻提供总数和分页，保留相同筛选；设备清单展示表格，汇总型报表才绘制统计图，并按业务含义显示列名。
- 验收：101条以上数据能查完，翻页无漏项/重复，筛选后汇总与明细总数相符；设备表无虚假零值图表。

<a id="o03"></a>
### O03 SNMP配置选项与实际采集能力一致（优先）

- 问题：[设备管理页面](../../../frontend/src/pages/DeviceManagePage.vue)仍提供v3选项，但[NmsSnmpPollingService](../../../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)及[Snmp4jNmsSwitchCollector](../../../backend/src/main/java/com/smartpatch/panel/service/snmp/Snmp4jNmsSwitchCollector.java)只接受v1/v2c。
- 影响：界面暗示可用的配置无法完成采集。当前没有完整SNMPv3用户/认证/加密配置链，不应以隐藏采集错误来“支持v3”。
- 建议：本期修正所有实际配置入口的支持列表及后端校验；旧v3记录可识别、提示并由运维纠正，不静默改为v2c。完整v3接入另作需求，不纳入本轮建议范围。
- 验收：每个可选版本有真实对应采集路径；直接API提交不支持版本被明确拒绝；既有异常记录仍可查看和修正。

<a id="o04"></a>
### O04 Excel预览的内存回收（优先）

- 问题：[TemplateExcelImportService](../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)的`previews`只在成功走完提交后删除；`storePreview/requirePreview`没有TTL或容量上限，放弃提交的预览持续留在内存。错误文案中的“已过期”不证明存在定时过期机制。
- 影响：多次上传、校验后离开页面会持续积累预览，存在内存增长风险；本轮没有做容量压测，不声称已发生内存故障。
- 建议：继续遵守D08方案1，增加可配置TTL、总量/容量限制及回收；页面显示有效期，失效后重新校验。不要扩展成数据库持久化或跨实例恢复。
- 验收：放弃的预览到期被释放、超限错误可理解、正在提交的预览不被中途回收、已提交业务数据不受影响。

<a id="o05"></a>
### O05 Excel同一预览并发提交保护（优先）

- 问题：同一服务先`previews.get`，逐行写入，最后才`remove`；两个同时到达的提交可以拿到同一预览。数据库唯一约束可能挡住部分重复行，但不能据此证明重复覆盖或返回计数正确。
- 影响：重复点击或请求重试可能重复执行逐行流程，尤其信息点默认覆盖策略需要核对。
- 建议：在当前单Backend范围原子占用预览并限制单次并发执行；保留逐行事务和部分成功反馈，明确提交中断后如何核对成功行再重新校验。
- 验收：两个并发请求只有一个执行写入；覆盖/跳过/报错三种策略计数正确；部分失败不伪装为整批回滚。本项不承诺跨重启恰好执行一次。

<a id="o06"></a>
### O06 前端首次加载性能（随后）

- 证据：[路由](../../../frontend/src/router/index.ts)静态导入大量页面，[Vite配置](../../../frontend/vite.config.ts)没有分包策略；上轮构建记录主JS约3.41 MB、gzip约1.06 MB并有大chunk提示。本轮未重建或测量实际首屏耗时。
- 建议：先量测登录页及核心业务页网络/渲染，再按页面懒加载，检查ECharts、Three.js、OpenLayers等依赖的加载时机；不以调高告警阈值作为优化。
- 验收：同环境比较首屏下载量、可交互时间和路由切换；权限导航、帮助页、CAD和机柜功能不回退。

## 2. 未实现能力与验收缺口

| 项目 | 当前判断 | 后续处理 |
|---|---|---|
| P01 Windows原生生产交付 | 未实现；用户明确暂缓 | 不排期、不安装服务、不开发部署脚本；保留设计以备以后恢复 |
| 多Backend实时票据共享 | [WebSocketTicketService](../../../backend/src/main/java/com/smartpatch/panel/security/WebSocketTicketService.java)为单进程一次性票据 | 当前单实例范围保持；只有确定横向扩容需求再设计共享/可验证票据，不能列为已支持多实例 |
| CAD一符号多点、真实尺度标定 | 当前只有相对位置和楼栋识别规则，交付目标是找房间/信息点 | 不自动扩为新需求；真实图纸定位效果仍须验收 |
| SNMPv3、额外交换机VCT适配 | v3缺完整链；[VCT](../../../backend/src/main/java/com/smartpatch/panel/service/vct/VctVendorProfile.java)提供三个厂商CLI配置，但不证明覆盖全部机型 | O03先修正入口；新增厂商/机型按明确设备清单提出 |
| Excel预览持久化、历史时点报表、用户按客户隔离 | 已确认不在当前范围 | 不进入开发待办；D08/D09及集中运维决定保持 |
| 精确实际跳线对、旧GIS/独立巡检/泛化设备类别 | 已退出范围或仅有历史需求依据 | 不恢复退役模块，不将历史工作簿转成任务板 |

优先补充的**验收工作**：空PostgreSQL执行V1～V17并验证约束/事务；真实浏览器角色、WebSocket、CAD、导入及报表；Broker断线/多层根/响应关联；DTU、配线架RFID/LED/OTA与交换机SNMP/SSH/VCT；Linux整栈重启和备份恢复。它们是现有能力的验收缺口，不能统称“功能未实现”。远端CI状态本轮未查询，不沿用“尚未运行”作为当前事实。

验收步骤复用[现有回归索引](../../regression/README.md)，不另复制全部硬件清单。

## 3. 文档精简依据

盘点基点`2d12822`：219份受Git管理的Markdown，共17,122行。docs根21份；changes 99份（含索引）、decisions 33份、features 15份、regression 14份、superpowers 19份、archive 6份、plans 1份、templates 4份；另有仓库入口和前端帮助7份。

- 核心7份共583行；其中AGENTS 35行、PROJECT_CORE 36行、TASK_BOARD 44行。TASK_BOARD仍大段罗列已修复C项。
- CONTRIBUTING与FEATURES仍把features当另一套“当前事实源”；ADR-002原页仍称“已接受”，而DECISIONS已标其部分失效。CURRENT_STATE第23节还有已收尾C项的旧措辞。
- 唯一逐字节相同的Markdown对是MQTT协议源与前端发布副本；路由、帮助页测试和治理脚本都依赖它们，必须保留。
- 没有发现仓库内`.codex/.cursor/.openai`配置或额外AGENTS要求递归加载全部docs；本轮不对客户端自动注入机制或历史对话上下文作推断。
- 减少默认阅读的关键是统一入口、停止沿链接递归阅读和撤出历史清单。归档减少活动目录噪声，但不减少Git历史体积。

## 4. 目标阅读与唯一职责

默认：AGENTS → 首次进入时PROJECT_CORE + 当前TASK_BOARD → 按任务选1～2份核心文档的相关章节 → 源码与相应测试。只有跨模块证据不足时扩大读取。计划、历史、ADR原文、协议全文均不默认展开。

继续保留六份核心docs：PROJECT_CORE回答系统范围，ARCHITECTURE回答模块与数据流，DOMAIN_MODEL回答对象关系，INTERFACES回答契约，DECISIONS回答有效决定，TASK_BOARD只列当前待办。INTERFACES长但契约不能简单删；优先按章节读取，后续仅在实际维护负担成立时拆专题。

## 5. 保留、归档与删除清单（待执行）

| 对象 | 拟处理 | 先决条件/唯一替代位置 |
|---|---|---|
| AGENTS、六份核心docs、README、CONTRIBUTING | 保留并统一入口 | 本轮已压缩任务板与默认阅读，禁止再次要求遍历features/协议/全部ADR |
| SYSTEM_INVENTORY、CODE_DOCUMENTATION_CONSISTENCY、CURRENT_STATE、BASELINE_REVIEW_AND_REMEDIATION | 从活动根目录移至`docs/archive/baseline-2026-09-12/reports/` | 4份作为已确认阶段证据冻结；逐项更新引用及目录内相对链接，manifest记录原路径/提交/摘要/重定位规则；不删除历史依据 |
| 根目录5份`2026-*.md`及`线架系统功能完成与优化清单.md` | 移至`docs/archive/reference/` | 共6份历史审计/列表，先确认当前核心已承接有效规则；不把旧“待实现”带回NEXT |
| `docs/superpowers/`的19份文档 | 移至`docs/archive/designs/`并保留原子目录 | P01标DEFERRED后保留，其余按“已实施/被替代/未承诺”标记；归档不表示所有设计均完成 |
| 已完成`docs/plans/2026-09-10-cad-review-assistance.md` | 移至`docs/archive/plans/` | 保留完成证据和变更链接；本计划保持活动直到执行结束 |
| `docs/FEATURES.md`、`docs/features/README.md`、`docs/templates/feature.md` | 合并有效维护规则后删除活动文件 | 三个旧入口/模板由AGENTS、核心文档及回归索引承接；同步治理脚本、PR模板、CONTRIBUTING及入链后才删除 |
| `docs/features/`其余14份 | 逐篇分流后移除活动副本 | 对象/API规则回各自核心文档；操作步骤进入现有用户手册；测试场景进入现有回归；原件归档，不能因为同主题就认定逐字重复 |
| `docs/PLANNED.md` | 暂保留简短的P01暂缓记录；最终可并入TASK_BOARD与本计划后删除 | 先迁移全部仍有效边界及入链，不将P01恢复到NEXT |
| `docs/decisions/` | 保留原位按需读，补失效状态 | 含32份ADR及索引；部分Superseded不能整篇删除，当前决定摘要只由DECISIONS维护 |
| `docs/changes/` | 保留原位，缩短索引；暂不批量移动98份记录 | CI要求本次源码修改配套changes记录；不为减少启动阅读无必要重定位所有历史入链 |
| `docs/regression/`、其索引及change/adr/regression模板 | 保留，按任务读取 | 手工验收知识具有独立价值；不因未打勾就判未实现，也不复制进任务板 |
| MQTT源、Frontend的mqtt-protocol/system-operation-manual/cad-recognition-guide | 保留运行路径 | 三个帮助路由及测试有真实消费者；协议源与副本必须一致 |
| WINDOWS_SETUP | 保留Windows开发说明，清理旧仓库地址/个人机器细节 | 与P01生产部署不是同一任务；暂停P01不等于删除Windows开发指导 |
| LEGACY_IMPORT_SAMPLES及旧Office附件 | 保留或统一归档，保留可还原原件 | 当前模板由API生成；附件是历史业务证据，不能当无用副本直接删 |
| 已有archive及manifest | 保留 | 不能为了目录整齐破坏既有原件摘要和还原链 |

预计首批可从活动目录撤出30份历史报告/设计/完成计划（4+6+19+1）；另3份旧入口/模板在规则与消费者迁移后删除。14份feature说明需先逐篇分流，未核对完成前不承诺全部可删。归档数量与仓库文件总数下降是两个指标。

## 6. 执行里程碑与验收

1. **本轮规划及入口整理（已完成）**：记录P01暂缓、整理O01～O06、缩短TASK_BOARD、统一阅读/维护入口；未删除业务文档，未修改业务代码。
2. **文档清理**：先做路径映射/引用清单，再迁移历史材料；分流feature独有内容；更新治理必需路径、PR提示和所有活动入链；删除已无独立价值的入口。每批检查后再下一批。
3. **正确性修复**：建议O01/O03先行，再O02/O04/O05；分别补真实行为和并发测试，同步唯一契约，不重复重建基线。
4. **性能与验收**：O06量测后实施；现有环境可用时执行第2节回归。P01全程不参与。

文档清理验收：活动文档无断链；归档可还原；核心事实无重复权威源；运行帮助URL、协议对比及治理检查正常；无已完成C项或P01出现在NEXT；普通任务按入口读取至多4～5份文件且只读必要章节。文档清理不承诺清除既有对话历史或固定比例的token节省。

业务修复验收：相关Backend全量测试、Frontend测试/构建及必要converter回归通过；浏览器行为、PostgreSQL约束、设备联调分别记录，不能用源码字符串测试代替运行行为。提交与推送按该轮用户授权执行。
