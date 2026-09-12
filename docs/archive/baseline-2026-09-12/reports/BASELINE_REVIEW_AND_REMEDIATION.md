# 四阶段基线复查与待整改清单

复查日期：2026-09-11（Asia/Shanghai），实施更新：2026-09-12。用户已确认第四阶段及D01～D10；批次A～E与已确认的CAD增强均已完成本地实现。本报告保留整改依据，并以当前核心文档作为持续维护入口。

证据范围：本地`main`，HEAD为`c384c5c`；本地`origin/main`同指该提交，本轮未联网核验远端、CI或生产环境。第一至三阶段主要源码快照为`f8779a6`；其后`fcbc82d`提交文档重建与MinIO清理，`c384c5c`新增CAD复核辅助。两个提交均在当前main祖先链上。

本报告只维护复查结论、整改范围和验收条件。系统定义仍由七份核心文档负责；原始C编号证据保留在[一致性报告](CODE_DOCUMENTATION_CONSISTENCY.md)，历史材料不删除。下文“建议”不表示已批准的设计决定。

2026-09-12补充：当前判断包含尚未提交的A～E及D01～D10工作区修改，不能只用HEAD代表已实现内容。第3节是问题索引，业务选择、例子和后续工作详见第5节；文中的场景数字均为说明用例，不是现场测量结果。

## 1. 四阶段复查结论

| 阶段 | 已完成成果 | 本次判断及后续处理 |
|---|---|---|
| 一：系统盘点 | [SYSTEM_INVENTORY](SYSTEM_INVENTORY.md)：50项能力、模块/接口/迁移及196份文档索引 | 覆盖原要求的系统范围。CURRENT只说明该行平台实现存在；固件、RS485硬件、VCT机型及生产验收仍缺证据。原SYS-45 MinIO预留已被后续清理替代，SYS-46七服务是旧快照。 |
| 二：一致性检查 | [CODE_DOCUMENTATION_CONSISTENCY](CODE_DOCUMENTATION_CONSISTENCY.md)：C01～C28，附REST、MQTT、类型和附件对照 | 28项全部逐项归类于第3节；没有把全部冲突当成功能缺失。第四阶段补充S04-01已由A关闭写入口。少数历史行号随代码移动，见第7节。 |
| 三：当前状态 | [CURRENT_STATE](CURRENT_STATE.md)：24个主题；未来范围另列[PLANNED](../../../TASK_BOARD.md) | 可作为`f8779a6`审计快照；其中MinIO、CAD旧发布行为和“等待确认”不代表今天状态。结合本报告增量与当前核心文档阅读，不把已确认快照悄悄改成另一版本。 |
| 四：最小文档集 | [AGENTS](../../../../AGENTS.md)与六份docs；职责拆分，保留归档原件及manifest | 用户已确认。复查开始时七份共558行，AGENTS仍35行；较原交付546行已有后续CAD等维护，行数不是验收门槛。当前接口索引覆盖新增实时票据入口在内的47个Controller；索引覆盖不等于全部请求/响应字段已形成机器可校验契约。 |

本次里程碑：

- [x] 检查工作区、提交祖先链、四阶段成果和后续变更。
- [x] 核对原28项、S04-01及已实现增量，分离缺陷、待裁决要求和验收缺证据。
- [x] 整理整改批次、依赖和验收条件，同步任务板及确认状态。
- [x] 复查文档引用、归档还原、迁移版本和最终修改范围，结果见第8节。
- [x] 用户批准A/B后完成对应编码与本地验证。
- [x] 将D01～D10展开为业务场景、实际影响、备选方案、建议和验收要求。
- [x] 完成D08～D10、批次C～E的代码、契约与历史入口收尾；现场和真实部署验收边界保留。

## 2. 已完成事项，不重复列入开发

| 事项 | 当前证据与边界 |
|---|---|
| 最小文档入口与历史保护 | 核心入口已替代旧的默认阅读路径；归档有4份重写前文档和1份MinIO源码，均可还原。原审计保留历史语义。 |
| `.zcode`与未使用MinIO清理 | `.zcode`、空`data/minio`已不存在；占位类及运行配置已移除，文件仍由LocalStorageService保存。见[清理记录](../../../changes/2026-09-09-remove-unused-minio.md)。不再列为对象存储待开发。 |
| CAD复核辅助 | `c384c5c`已实现匹配建议、批量分配/确认、使用帮助，以及`assistance`、`floor-capacity`接口。辅助结果先预览再应用草稿；层数调整即时写楼栋并审计，CAD成果另行发布。发布不再静默扩大层数。见[CAD变更](../../../changes/2026-09-10-cad-review-assistance.md)、[当前接口](../../../INTERFACES.md#cad)。 |
| CAD并发及原资源保护 | 当前`CadImportService`检查reviewVersion、预期楼栋层数和所需容量；`lockJob`联结楼栋并执行FOR UPDATE。已有房间名称/类型及既有标记位置受保护。不能把这些已补齐能力再次写成待实现。 |
| C25导入预览边界 | 已确认方案1：Excel预览留在Backend进程内；页面和提交错误明确说明重启、过期或切换实例后须重新校验，已提交数据不撤销。 |

## 3. 原审计项逐项复核

原28项中，可由当前决定关闭的C01～C27均已完成、明确为当前限制或保留为外部验收；C28仍是历史需求证据，不自动转为当前承诺。D01～D10已经全部裁决。

| 编号 | 主分类 | 当前证据、影响及待办 | 建议批次 |
|---|---|---|---|
| C01 | 已修复 | 协议源与前端副本已同步APPLY_DTU_CONFIG及配线架身份规则。 | D |
| C02 | 已修复 | 系统配置支持选择一个、多个或当前租户全部DTU；指定目标逐台创建正式APPLY命令并返回各自发布结果。见[D01](#d01)。 | D／D01 |
| C03 | 已修复 | 通用commands/run、cancel返回410；正式命令仍从控制测试、DTU、映射等专用服务准备和发布。 | A完成 |
| C04 | 已修复 | 通用资源按phase隔离；设备事实、协议观测、命令、告警和工单记录设为只读，前端同步隐藏写操作。 | A完成 |
| C05 | 已修复 | 通用列表、详情及写后读取移除MQTT/SMTP密码，仅返回configured标志；空值、null及掩码更新保留原密码。 | A完成 |
| C06 | 已修复 | 认证REST签发默认30秒、一次消费的WebSocket票据；握手拒绝缺失/过期/复用票据并建立Principal。当前票据为单Backend进程内状态。 | A完成 |
| C07 | 已修复 | 兼容动作和告警/工单动作显式限制角色，操作审计取Principal；assignee仍作为业务输入。 | A完成 |
| C08 | 已修复 | 工单分配/处理/关闭及告警转工单在服务事务内写状态和日志；告警行先FOR UPDATE，避免并发重复转单。已关闭的命令cancel不再写库。 | A完成 |
| C09 | 已修复 | 已确认设备编号不得相同；V17以devices.device_id全局唯一索引统一约束。见[D02](#d02)。 | D02 |
| C10 | 已修复，待设备联调 | DTU或RS485 address变化创建新配线架资产；仅机柜/U位变化保留原资产。协议源/副本与入站投影已同步。见[D03](#d03)。 | D03 |
| C11 | 已确认 | 当前是一个运维团队统一管理；customer_id用于MQTT路由/归属，不新增用户客户隔离。见[D04](#d04)。 | D04 |
| C12 | 已修复 | CONTRIBUTING与治理脚本已检查运行时db/final-schema；未修改已发布迁移。 | B完成 |
| C13 | 已收尾 | 当前入口统一指向final-schema V1～V17；历史迁移说明保留适用范围，不用于新库。 | E完成 |
| C14 | 已收尾 | 根README已压缩为当前入口；旧长版原样归档并由manifest记录摘要。 | E完成 |
| C15 | 已收尾 | 旧API清单已标历史适用范围并指向INTERFACES；未恢复退役接口。 | E完成 |
| C16 | 已修复 | 已确认新部署可删除历史遗漏模型；V17删除旧关系与推断实际链路表，Java消费者/定时计算已移除，当前规划核验逻辑不变。见[D05](#d05)。 | D05 |
| C17 | 已收尾 | 旧ADR已补Superseded范围和替代入口，原决定依据仍保留。 | E完成 |
| C18 | 已收尾 | 旧4列静态链路样例已标历史，当前仍严格使用18列下载模板；未增加隐式兼容。 | E完成 |
| C19 | 已收尾 | 旧信息点样例已集中标注适用范围，当前契约为15列中文下载模板；原附件保留。 | E完成 |
| C20 | 已确认并修复说明 | CAD交付用于找到房间和信息点；未知单位允许发布相对位置，页面明确不能用于真实长度。见[D06](#d06)。 | F／D06 |
| C21 | 已修复 | 采用楼栋级可维护规则；新增CRUD页面入口、Backend→converter规则传递及显式重新识别。见[D07](#d07)。 | F／D07 |
| C22 | 已修复 | 按D09方案1区分当前存量与期间事件；配线架端口只统计ELECTRONIC_PATCH_PANEL，筛选由汇总、导出和下钻共用。 | C完成 |
| C23 | 已修复 | 机柜可视化LEFT JOIN及可空数据库字段在TS中显式允许null，消费处完成规范化。 | C完成 |
| C24 | 已修复 | 工作台只声明当前设备类别和planned链路；未知后端类别映射为unsupported，退役actual/in_dynamic_link已移除。 | C完成 |
| C25 | 已确认当前限制 | 采用D08方案1：重启、过期或切换实例后重新上传校验；页面和400错误均明确提示，已提交数据不撤销。 | C完成 |
| C26 | 已修复 | 采用D10方案2：配置、订阅、发布及入站路由支持规范化多层根Topic；配置重载后路由读取当前根。 | D完成 |
| C27 | 已修复 | CI新增Python 3.12 converter unittest任务，源码变更记录检查覆盖cad-converter。 | B完成 |
| C28 | 历史范围 | 功能工作簿含已实现、部分、未知和已替代要求；原逐行分类仍有效，不能直接转成NEXT。具体边界见第6节。 | 暂不排期 |
| S04-01 | 已修复，补充 | `POST /api/dtus/{id}/heartbeat`返回410；在线、心跳与告警只由通过校验的MQTT入站更新。 | A完成 |

### 当前源码取证入口

定位以文件和方法为准；原C编号的详细历史对照见一致性报告，避免再次复制全部接口定义。

| 覆盖 | 本次复核入口 |
|---|---|
| C03/C07/C08/S04-01 | [CommandActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java)、[NmsCommandDispatchService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsCommandDispatchService.java)：dispatchDtuCommand、stageMappingSync；[WorkOrderActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java)：assign/process/close；[DtuActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/DtuActionController.java)：heartbeat |
| C04/C05 | [GenericCrudService](../../../../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java)：page/findById/create/update；[ResourceRegistry](../../../../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java)、[Phase2CrudController](../../../../backend/src/main/java/com/smartpatch/panel/controller/Phase2CrudController.java)、[Phase3CrudController](../../../../backend/src/main/java/com/smartpatch/panel/controller/Phase3CrudController.java) |
| C06/C07/C11 | [SecurityConfig](../../../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)、[WebSocketConfig](../../../../backend/src/main/java/com/smartpatch/panel/config/WebSocketConfig.java)、[UserPrincipal](../../../../backend/src/main/java/com/smartpatch/panel/security/UserPrincipal.java)；不要忽略SUPER_ADMIN已有角色继承 |
| C09/C12/C13 | [application.yml](../../../../backend/src/main/resources/application.yml)与[final-schema目录](../../../../backend/src/main/resources/db/final-schema)，不是单看V1；[CONTRIBUTING](../../../../CONTRIBUTING.md)、[治理脚本](../../../../scripts/check-repository-governance.ps1) |
| C01/C02/C10/C26 | 协议源由[PROJECT_CORE](../../../PROJECT_CORE.md)定位；[发布副本](../../../../frontend/public/docs/mqtt-protocol.md)、[MqttProtocolValidator](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)、[ControlInterfaceTestService](../../../../backend/src/main/java/com/smartpatch/panel/service/ControlInterfaceTestService.java)、[MqttTopicRouter](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopicRouter.java)、[SystemMqttConfigController](../../../../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java) |
| C16 | [V17迁移](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)、[InfoPointController](../../../../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java)、[NmsSnmpPollingService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java) |
| C20/C21及CAD增量 | [app.py](../../../../cad-converter/app.py)：units与符号规则；[CadImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)：assistance/adjustFloorCapacity/validatePublishReadiness/lockJob/publish；[CadReviewAssistance](../../../../backend/src/main/java/com/smartpatch/panel/service/CadReviewAssistance.java)；[CadImportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java) |
| C22/C23/C24 | [ReportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)：rows/drilldown；[PortTopologyService](../../../../backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java)、[rackVisualization类型](../../../../frontend/src/types/rackVisualization.ts)、[rackWorkbench类型](../../../../frontend/src/types/rackWorkbench.ts)、[视图转换](../../../../frontend/src/utils/rackWorkbench.ts) |
| C18/C19/C25/C27 | [TemplateExcelImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)：预览缓存及commit；[CI](../../../../.github/workflows/ci.yml)、[converter测试](../../../../cad-converter/test_app.py)；旧附件结构及坐标在[二阶段附件对照](CODE_DOCUMENTATION_CONSISTENCY.md#8-二进制资料内容核对) |

## 4. 建议实施批次与验收条件

下列是已经完成的整改批次及仍需外部验证的边界。

| 批次 | 范围与先后 | 完成判据 |
|---|---|---|
| A：兼容入口约束，已完成 | C03～C08、S04-01；关闭不安全事实/命令旁路，限制通用资源，脱敏凭据，补角色/Principal/事务和WebSocket票据。 | 本地Backend、Frontend测试及构建已通过；真实PostgreSQL角色操作、WebSocket和MQTT闭环仍需外部验收。关闭接口明确返回410，不宣称撤回已执行设备动作。 |
| B：迁移与CI治理，已完成 | C12、C27；对齐运行迁移目录和指南，新增Python测试及converter变更记录检查。 | 本地静态检查及converter测试通过；当前17个final-schema版本唯一；协议源与发布副本一致，远端CI未验收。 |
| C：报表与类型契约，已完成 | C22、C23、C24；报表先确认D09，可空类型可独立处理。清理只覆盖仍被消费的错误/退役契约。 | 用有/无信息点、未上架、空关联等真实结构验证JSON与类型；逐报表核对筛选、总数、图表、导出和下钻一致性。配线架端口与交换机端口混合数据必须能检出统计错误。运行相关Backend、Frontend测试及构建。 |
| D：MQTT契约收敛，已完成 | C01、C02、C26，涉及身份说明时联动C10；先确认D01/D03/D10再改协议源、发布副本和实现。 | 源/副本一致且字段/命令与实际入口匹配；测试根Topic的有效/无效输入、订阅、解析、重载及已有配置处理；协议完成主题与设备身份不回退，设备兼容变更有明确验收。 |
| E：历史入口和证据维护，已完成 | C13/C14/C15/C17/C18/C19、R02。优先增加历史适用范围/替代链接，按[归档建议](../../README.md)处理。 | 从旧README/API/ADR/附件入口能够找到当前唯一契约；原件可还原，不混入AGENTS默认阅读；历史证据能定位原提交含义，不只验证行号存在。 |
| F：经确认的新增能力 | Windows原生部署P01，以及C20/C21经确认仍有效的CAD增强；各自独立计划，不作为A～E修复的隐含依赖。 | Windows按纯原生生产部署验收；CAD单位/符号规则各自具备保存、版本、重解析、复核和失败保护，不能以已有批量确认代替。详见第5、6节。 |

## 5. 裁决结果

这里的“裁决”指确认产品要支持的业务行为。D01～D10均已于2026-09-12确认；工程实现和验证由开发方负责。

| 项目 | 业务问题 | 当前结论或建议 | 剩余责任 |
|---|---|---|---|
| [D01](#d01) | 批量改DTU参数前，要不要先选一台试运行？ | **已确认并实现**：支持选择一台、多台或全部 | Broker/DTU现场验收 |
| [D02](#d02) | 不同客户的设备能否使用相同编号？ | **已确认并实现**：不允许，device_id全局唯一 | 真实PostgreSQL执行V17 |
| [D03](#d03) | 配线架迁移后是否保留资产和历史？ | **已确认并实现**：换DTU/地址视为新资产，仅U位变化保持身份 | 配线架现场身份上报验收 |
| [D04](#d04) | 各客户是否要独立登录且互不可见？ | **已确认**：一个运维团队集中管理 | 无本轮编码待办 |
| [D05](#d05) | 是否仍依赖旧的信息点关联结果？ | **已确认并实现**：新部署删除旧模型，保留当前规划/核验逻辑 | 真实PostgreSQL执行V17 |
| [D06](#d06) | 单位未知的图纸能否发布位置？ | **已确认并实现说明**：允许相对定位，只用于找房间和信息点 | 浏览器与真实DXF验收 |
| [D07](#d07) | 特殊图纸是否需要配置识别规则后批量重识别？ | **已确认并实现**：楼栋级规则及维护入口 | 浏览器与真实DXF验收 |
| [D08](#d08) | 服务重启后，未提交的Excel预览必须恢复吗？ | **已确认并实现方案1**：重新上传校验 | 重启/多实例交互验收 |
| [D09](#d09) | 报表看当前存量、期间事件，还是过去时点状态？ | **已确认并实现方案1**：当前存量与期间事件分开 | 真实PostgreSQL数据验收 |
| [D10](#d10) | 现场Broker是否要求带斜杠的多层根路径？ | **已确认并实现方案2**：完整支持多层根 | Broker/设备配置同步验收 |

<a id="d01"></a>
### D01／C02：是否需要“先改一台DTU，再批量推广”

**确认结果（2026-09-12）：** 支持选择一个、多个和当前租户全部DTU。已按指定目标逐台正式下发、全部目标走原租户广播实现。

**业务场景。** 假设一个客户有20台DTU，需要把心跳间隔从60秒调整到120秒，或修改RS485轮询间隔。运维可以希望直接改这批设备，也可以希望先选择1台观察稳定性，再改其余设备。这里讨论的是运行参数，不是更新固件。

**当前到底能做什么。**

| 能力 | 当前状态 | 运维能得到什么 |
|---|---|---|
| 按租户全部配置（协议7.15） | 系统配置页选择“全部”后按租户发布CONFIG广播，记录目标快照及逐台响应 | 能查看响应成功、失败和超时 |
| 选择一台或多台配置APPLY_DTU_CONFIG | 系统配置页可多选注册DTU，后端校验所属客户后逐台创建正式命令 | 每台发布结果独立返回；固件执行与参数生效仍需实机证据 |
| 通用commands/run | A已关闭，返回410；通用commands也已禁止新增/修改 | 原文“通用运行仍可达”已经过期，不能再把它当可用方案 |
| 控制接口测试 | 明确只接受8种查询/控制命令，不含APPLY | 不能靠手工输入APPLY绕过白名单 |
| OTA_UPGRADE | 已有单独固件上传/升级入口 | 它不在控制测试页不代表升级未实现，也不决定是否开发单台参数配置 |

**实现后的影响。** 运维可先选一台试运行，也可选择多台逐台下发；“全部”仍沿用租户广播。系统区分后端发布结果与设备实际执行结果，不能把PUBLISHED当成参数已在现场生效。协议源与帮助副本已同步。

**可选方案。**

| 选择 | 用户得到的行为 | 代价与边界 |
|---|---|---|
| 1. 仅提供租户批量配置（未采用） | 保持原广播操作 | 不满足已确认的任意目标选择要求 |
| 2. 增加受控单台配置 | 选择DTU、确认参数、提交并跟踪单台响应，验证后再由人工发起广播 | 前后端、参数校验、角色、审计、租户范围、响应/超时及设备联调均需完成；不必新建独立菜单，可复用DTU或系统配置页 |
| 3. 完全退役APPLY | 平台和当前协议不再承诺该命令 | 先证明外部调用方和固件没有依赖，再正式标记废弃；不能为让CI通过直接删除协议行 |

**剩余验收。** 在Broker和真实DTU上确认只向所选目标下发、其他DTU未被误改，并分别验证发布、设备响应和实际参数生效；当前实现不承诺自动推广或自动回滚。

证据：[ControlInterfaceTestService](../../../../backend/src/main/java/com/smartpatch/panel/service/ControlInterfaceTestService.java)的SUPPORTED_COMMANDS/execute、[MqttProtocolValidator](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java)的APPLY分支、[SystemConfigPage](../../../../frontend/src/pages/SystemConfigPage.vue)、[MqttBroadcastService](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java)、[CommandActionController](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java)、[NmsDtuPortalController](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java)的otaUpgrade。

<a id="d02"></a>
### D02／C09：设备编号要不要在整个平台唯一

**确认结果（2026-09-12）：** 设备编号不能相同。已追加全局唯一索引并统一MQTT upsert冲突目标。

**裁决前冲突。** devices表曾对MQTT设备按“客户＋设备类型＋设备编号”区分，对手工设备另行要求编号唯一，而旧设计要求全局唯一。若接口只带device_id，这种分范围规则会产生歧义。

**实现后的规则。** V17删除旧的分范围索引，建立devices.device_id全局唯一索引；MQTT upsert也以全局device_id为冲突目标，并阻止不同来源、类型或客户静默接管已有编号。项目将重建部署，因此不提供旧库重号自动改名迁移。

**选择与建议。** 方案1保留现有分范围身份，列表/搜索/导入明确展示和使用必要的所属范围（建议）；优点是不强迫客户协调编号，代价是集成方不能只靠裸编号定位。方案2要求全局唯一，便于跨客户用一个编号检索，但必须先核存量冲突及设备改号能力，并提供迁移和回滚方案。两者都需要修正旧设计描述。

**剩余验收。** 在空PostgreSQL按V1～V17重建并验证跨客户、跨类型和手工/MQTT同名均被拒绝；若未来改为升级既有库，必须先单独盘点并处理重号。

证据：[V1__final_schema.sql](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)的uk_devices_manual_device_id、uk_devices_mqtt_identity；[领域身份](../../../DOMAIN_MODEL.md#device)；历史[ADR-009](../../../decisions/ADR-009-unified-device-port-identity-and-rack-planning.md)。

<a id="d03"></a>
### D03／C10：配线架改地址或换DTU后，如何保留原资产身份

**确认结果（2026-09-12）：** 采用方案2。DTU或地址变化视为新资产，仅机柜/U位变化识别为同一资产；仍需真实DTU/配线架联调验证上报兼容。

**场景与当前证据。** 同一块配线架从DTU-A的地址1移到DTU-B的地址3。协议一处写panel_id由业务系统分配，另一处写DTU默认生成`PANEL_{dtu_id}_{address}`，并支持预先指定映射及本地持久化。这两段可能描述“允许预配＋默认生成”，也可能反映历史方案变化；仓库没有固件，无法仅凭文字判定实际设备行为。平台目前接收上报身份。

**影响。** 如果迁移后重新按地址生成编号，平台可能把它识别为另一项资产，原位置、型号、端口规划和历史可能无法自然延续；若设备保持编号，还需明确新旧DTU归属如何交接。这里说的是可能性，尚未通过真实换地址/换DTU试验验证。

**已采用的产品规则。** 采用方案2：平台身份键由DTU与RS485 address组成。任一变化都创建新设备资产；机柜和U位只是放置关系，变化时保留原资产。旧资产不会被静默合并到新身份。

**剩余验收。** 用真实设备记录首次注册、重启、改地址、换DTU和只移动U位五种输入及平台结果，确认固件上报字段与协议一致，并核对旧资产、新资产和操作历史均可追溯。

证据：[协议源](../../../线架系统功能需求与MQTT协议设计.md)的panel_id字段定义及REGISTER地址配置说明；[MqttMessageProcessor](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java)、[DeviceManagementService](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceManagementService.java)。

<a id="d04"></a>
### D04／C11：集中运维，还是客户之间严格隔离

**确认结果（2026-09-12）：** 一个运维团队统一管理。本轮不建设客户账号隔离。

**场景与当前行为。** 一套平台接入甲、乙两个客户的设备。现在MQTT消息带customer_id，活动连接也能限制接收租户；但楼栋、房间、机柜等REST资源没有完整的用户租户归属与统一过滤。A修复的是登录/角色与写入口，并未实现“甲的账号只能看到甲的数据”。

**影响。** 一个内部运维团队统一管理多个项目时，这种模式可以符合业务；若交给不同客户分别登录并要求保密，则当前能力不能作此承诺。隐藏菜单或把MQTT配置限定租户不能覆盖搜索、导出、实时消息、上传文件和公开扫码详情。

**已采用的产品规则。** 采用集中管理：账号属于同一可信运维团队，按角色控制功能；customer_id用于MQTT路由和设备归属，不作为登录用户的数据隔离边界。客户自助登录与客户间强隔离属于另一项跨模块能力，当前不作承诺。

**剩余验收。** 无本轮编码待办。若运营模式将来改变，需重新设计资源归属、账号授权、导入导出、实时通道、文件和扫码访问边界，不能只给少数SQL补`where`。

证据：[SecurityConfig](../../../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java)、[UserPrincipal](../../../../backend/src/main/java/com/smartpatch/panel/security/UserPrincipal.java)、[BuildingController](../../../../backend/src/main/java/com/smartpatch/panel/controller/BuildingController.java)、[认证与公开范围](../../../INTERFACES.md#auth)。

<a id="d05"></a>
### D05／C16：旧信息点关联还能不能删

**确认结果（2026-09-12）：** 项目重新构建部署，允许删除历史遗漏表和数据，同时保持当前规划、核验、MAC与信息点详情逻辑。V17及Java清理已完成。

**裁决前状态。** 信息点详情曾从nms_port_relations读取关系，后台NmsCorrelationService每60秒计算旧关系状态；当前主规划模型则使用planned_port_links及planned_link_verifications，actual_port_links没有Java运行消费者。

**影响。** 直接删除旧关系服务/表，可能让既有信息点详情缺少交换机、配线架或DTU关联，并使保留查询报错；长期两套关系并存，又可能让用户看到难以解释的不同状态。当前只有代码消费者证据，尚无生产旧关系数据量、调用频率和外部集成清单，不能断言删除无影响。

**实现后的状态。** V17删除旧关系、终端MAC、关系视图和推断实际链路表；旧定时服务及Java消费者已移除。SNMP轮询仍触发planned_link_verifications，信息点operation-detail继续使用当前静态链路/规划模型，旧`/api/info-points/{id}/link`返回410，避免继续暴露失去权威的数据。

**剩余验收。** 在空PostgreSQL执行V1～V17，验证信息点详情、规划核验、MAC监测和拓扑查询不访问已删除表；历史migration目录只作为档案，不参与当前运行。

证据：[V17迁移](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql)、[InfoPointController](../../../../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java)、[NmsSnmpPollingService](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsSnmpPollingService.java)、[领域链路说明](../../../DOMAIN_MODEL.md#links)。

<a id="d06"></a>
### D06／C20：没有长度单位的CAD能否发布

**确认结果（2026-09-12）：** 允许。当前CAD交付用于找到房间和信息点，坐标只表达图内相对位置。

**场景与当前行为。** 图上两个点相距1000个绘图单位，文件却未声明一个单位是毫米还是米。转换器读取DXF的INSUNITS并输出摘要；当前发布校验不要求人工确认单位。房间、图纸和信息点定位使用相对坐标，可以显示点在图上的位置，但这个结果不证明真实距离。

**影响。** 仅用于楼层查点时，缺少单位未必阻碍使用；若用于线缆长度、面积、真实比例输出，则不能把1000直接解释为1米或1000米。人工勾选一个单位也不自动证明原图缩放和标定正确。

**已采用的产品规则。** 允许发布相对位置。页面显示图纸声明的单位；未声明单位时仍可用于图内定位，但不提供真实长度、面积或比例承诺。当前范围不包含测量和人工尺度标定。

**剩余验收。** 用毫米、米和无单位DXF核对页面提示、人工复核和发布行为；重新解析不得静默覆盖已发布点位。

证据：[app.py](../../../../cad-converter/app.py)的analyze及units输出；[CadImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)的validatePublishReadiness；[CAD契约](../../../INTERFACES.md#cad)。

<a id="d07"></a>
### D07／C21：是否需要可维护的图纸符号识别规则

**确认结果（2026-09-12）：** 采用方案2，并提供楼栋规则维护入口及明确重新识别操作。

**场景与当前行为。** 某项目用特殊图块代表网络点，或用一个图形代表双口插座。现有解析器按固定规则识别，输出D#、AP#等符号映射；后端保存并展示该结果，但请求转换器时只传源文件、输出目录和划分区域，没有“用户规则”驱动的重识别输入。人工改候选或批量确认只影响这批结果，不能教会转换器下一次怎样识别。

**影响。** 少量例外可手工修正；大量重复特殊符号会反复漏识别/误分类，人工成本随图纸数量增长。符号名称相似也不能证明语义一致，更不能擅自把一个符号生成两个信息点。

**已采用的产品规则。** 楼栋可维护“来源格式→信息点类型”规则，`#`只匹配连续数字。规则保存后只影响后续解析；已有未发布任务必须由运维明确点击重新识别，系统先提示将清除候选和未发布复核。已发布任务不能从该入口覆盖。

**剩余验收。** 用真实项目DXF比较规则配置前后的识别结果，确认楼栋隔离、启停、重新识别、失败反馈和人工复核保护。当前一条符号只生成一个候选，“一符号多点”不在本次范围。

证据：[app.py](../../../../cad-converter/app.py)的symbolMappings输出；[CadImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)的detail/saveParseResult；[CadImportWorker](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)的parse/parseEmbedded。

<a id="d08"></a>
### D08／C25：Excel校验结果是否必须跨重启恢复

**场景与当前行为。** 上传Excel完成校验后，尚未点提交，此时Backend重启。预览只在该进程内存中，浏览器持有的importId找不到结果，提交会提示重新上传校验。两个Backend实例之间也不共享该预览。该限制针对Excel预校验，不代表CAD持久化任务同样丢失。

**影响。** 丢失的是未提交预览；已入库业务数据不会因内存预览消失而被撤销。提交中断则是另一问题：当前按行事务，可能已有部分行成功，不能因为预览丢失就盲目重传并声称完全没写入。保存预览本身也不能保证提交恰好执行一次。

**确认结果（2026-09-12）：** 采用方案1。未提交预览不持久化；重启、预览过期或请求切换Backend实例后必须重新上传校验。页面和提交错误均说明该边界；已经提交的数据不受影响。

**验收边界。** 仍需在真实部署验证重启与多实例提示。提交按行事务，发生中途失败时应先依据返回结果核对成功行，不能把重新校验误解为整批未写入。

证据：[TemplateExcelImportService](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java)的previews、storePreview、requirePreview及commit方法；[导入事务契约](../../../INTERFACES.md#import)。

<a id="d09"></a>
### D09／C22：每张报表究竟回答哪个业务问题

**场景与修复前行为。** 选择“8月1日至8月31日”，界面显示这个筛选，但ReportController虽接收日期，实际SQL没有使用它，导出也复用该查询；部分报表还忽略keyword。配线架端口报表直接统计ports表，包含交换机等其他端口。下钻接口只有dimension/value，没有继承完整筛选。这些是已确认的实现缺陷。

**为什么不能直接给所有表加创建时间条件。** “8月新增多少设备”“8月底当时有多少设备”“现在有哪些设备”是三个不同问题。筛created_at只能回答其中部分问题，不能还原过去的状态；一张7月建档、8月仍使用的信息点，不应仅因7月创建就从“8月资产存量”被排除。

**已确认的逐报表口径。**

| 现有报表 | 建议回答的问题 | 日期与统计范围建议 |
|---|---|---|
| info-point-usage、department-info-points | 当前信息点状态和部门分布 | 当前存量，不显示无效日期；部门报表是否包括未填profile的信息点应明确，建议包含并归为未设置 |
| patch-port-usage | 当前配线架配置端口状态分布 | 只统计配线架设备的配置端口；不混入交换机端口，也不把数据库status直接叫RFID实测连通率 |
| assets、devices | 当前资源数量和设备清单 | 当前存量；若另需“期间新增”，应明确切换统计模式 |
| commands | 期间创建的命令数量及其当前处理状态 | 建议按命令创建时间选集合；如需按完成时间统计吞吐量，单独定义并处理未完成命令 |
| port-alerts | 期间新出现的端口相关告警记录 | 建议按首次发生时间选集合并限制端口告警类型；“发生次数”“当前未关闭数”是不同指标，不能相互替代 |
| links | 当前导入静态链路分布 | 明确当前来源是static_links；若要全部手工＋静态规划，应改查询范围及名称，不能仅改标题 |

**确认结果（2026-09-12）：** 采用方案1。信息点、部门、配线架端口、资产、设备和静态链路回答当前存量问题，不接受日期；commands按`created_at`、port-alerts按`first_seen_at`回答期间事件，结束日包含全天。部门缺失资料归入“未设置”，端口告警限配线架/设备端口来源。汇总、导出和可下钻报表共用同一筛选。

**验收边界。** 单元与前端契约测试覆盖主要SQL边界；仍需用真实PostgreSQL的跨月、混合端口、无profile及重复告警数据核对结果。当前实现不提供历史时点快照。

证据：[ReportController](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java)的report/rows/export/drilldown；[ReportCenterPage](../../../../frontend/src/pages/ReportCenterPage.vue)。

<a id="d10"></a>
### D10／C26：MQTT根路径能否包含多层目录

**场景与修复前行为。** root_topic是所有消息路径前面的共同前缀。`线架系统`是单层；`园区A/线架系统`是两层。配置可以保存后者，Gateway按完整前缀订阅，但MqttTopicRouter把路径按斜杠拆开后，拿第一段“园区A”和整个根“园区A/线架系统”比较，因此匹配失败。

**影响。** 配置保存成功、Broker连接成功，都不能证明设备报文能被处理。使用多层根时注册/状态等入站可能失败，表现为设备数据不更新或命令没有正常完成。代码缺陷确定，但本轮未读取生产配置，不能说现场已经受影响。

**确认结果（2026-09-12）：** 采用方案2。`root_topic`支持单层或多层，保存和运行时统一去除尾斜杠，拒绝前导斜杠、空层级及`#`/`+`；入站路由精确切除完整根前缀。Gateway配置重载会按新根重新订阅，路由器每次处理读取当前活动根。

**验收边界。** 单元测试覆盖单层、多层、尾斜杠、相似前缀、非法层级与运行时切换；仍需在真实Broker和DTU配置同步后验证上报、广播、响应关联。

证据：[MqttTopicRouter](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopicRouter.java)的parse/normalize；[PahoMqttGateway](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/PahoMqttGateway.java)、[SystemMqttConfigController](../../../../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java)、[MqttEnvironmentConfigBootstrap](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttEnvironmentConfigBootstrap.java)。

## 6. 未实现、部分实现与外部未知

### 有明确依据、但尚未完成的能力

| 项目 | 状态 | 缺少什么；与现有功能区别 |
|---|---|---|
| P01 Windows原生生产部署 | PLANNED | [设计](../../designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md)存在，但缺少完整原生服务安装、启停、升级、备份恢复交付及Windows实机验收。保留Linux Compose、运维浏览器访问；不能用Linux容器/虚拟机替代Windows原生要求。Caddy/服务包装器等仍是方案选项。 |
| C20 CAD相对定位 | CURRENT，待浏览器验收 | 页面展示DXF单位，并明确百分比位置只用于查找房间和信息点。 |
| C21 CAD项目符号规则 | CURRENT，待真实图纸验收 | 楼栋规则可维护并传入转换器；明确重新识别会清除未发布复核，converter回归覆盖#数字占位。 |
| C02 DTU配置产品闭环 | CURRENT，待Broker/DTU验收 | 全部目标沿用广播，指定一台/多台逐台创建APPLY_DTU_CONFIG命令并保留结果。 |
| C25 导入预览恢复 | CURRENT限制 | 采用方案1，预览不跨进程恢复；重启、过期或切换实例后重新校验，不改变Excel逐行提交语义。 |

### 历史需求尚未形成当前承诺

以下保留[C28工作簿逐行证据](CODE_DOCUMENTATION_CONSISTENCY.md#82-功能工作簿逐行覆盖判定)，不自动升级为PLANNED或加入NEXT：

- SNMPv3、LLDP/syslog全覆盖、任意厂商MIB和全网IP资产发现；现有SNMP v1/v2c采集已实现。
- 首次通电全点自动VCT、地图故障定位、全部机型兼容；现有受控SSH VCT已实现。
- 普通无管理配线架混合管理、任意ODF/服务器等设备类别、背面实景和所有并排展示。
- 任意SVG直传、真实物理比例、机柜/安装效果图导出；现有DXF和业务Excel导出不是这些能力的证明。
- 任意字段批量修改/打印/自定义分析、全网逻辑拓扑下载、信息点VLAN导入等广义需求。
- 私接路由器类型自动识别、所有端点变化自动硬件LED报警、任意日志/渠道推送；现有MAC告警及SMTP不能扩称全覆盖。
- Windows7/鸿蒙/国产数据库认证、桌面/APP封装、软件授权及续费；不能由B/S或Windows设计推导支持。

精确实际跳线对、旧GIS/光缆及独立巡检等已替代/退出范围保持LEGACY；除非用户重新提出并确认需求，不作为“漏实现”恢复。

### 已有平台实现、但尚未验收

| 验收面 | 缺少的证据 |
|---|---|
| PostgreSQL/Flyway | 空库完整迁移、实际约束、SQL事务失败回滚；旧历史库升级需先确认来源和版本，不能混跑两条迁移链。 |
| 部署与恢复 | Compose整栈启动、共享上传路径、重启/升级、数据库及文件备份恢复；Windows另依P01。 |
| 浏览器与权限 | 真实Backend下角色操作、WebSocket/SSE、导入提交和CAD发布；隔离浏览器夹具不代替真实SQL。 |
| MQTT/DTU/RS485/配线架 | Broker断线恢复、REGISTER/状态/response关联、超时/重放、寻址级联、RFID、LED与48芯硬件；固件不在本仓库。 |
| OTA、交换机与通知 | 设备下载/安装/断电回退；SNMP/SSH/VCT具体机型、固件和故障输入；真实SMTP收发。 |

这些项目属于验收缺证据，不等于相关平台模块未实现。执行硬件动作时仍需有明确环境与操作范围。

## 7. 基线自身的维护问题

**R01：确认与合入状态滞后，本轮已同步。** TASK_BOARD仍等待第四阶段确认，两份9月9日变更头部仍称“未合入main”。当前祖先链和本轮用户确认已足以纠正：更新任务入口及记录状态；历史阶段当时的验证过程保留，生产部署仍未声称完成。变化详情见[本轮记录](../../../changes/2026-09-11-baseline-review-and-remediation.md)。

**R02：历史证据行号语义漂移，已按E保留快照边界。** 文件/锚点/行号有效不代表该行仍支撑旧结论。将二阶段链接的行文本与`f8779a6`比较，以下7处已变化：

| 一致性报告中的原引用 | 漂移原因与当前判读 |
|---|---|
| README.md L769 | 迁移说明段落移动，当前该行不能代替原Schema描述证据。 |
| frontend/src/router/index.ts L127 | CAD帮助路由增加后移动；当前行是工单路由，不是原巡检重定向位置。 |
| CadImportService.java L178 | detail新增字段后移动；当前existingFloors不能代替原symbolMappings证据。 |
| CadImportService.java L197 | assistance插入后原复核更新位置移动；当前draftValue不是原updatePoints。 |
| CadImportService.java L198 | 当前草稿校验异常分支不是原readiness调用位置。 |
| docs/features/cad-building-import.md L43 | 新功能说明加入后原发布事务说明移位。 |
| README.md L26 | MinIO说明已删除；原快照描述应结合后续清理记录理解。 |

建议保留原报告结论及快照版本，把历史证据绑定原提交/可还原快照，或明确区分原定位与复核后的方法位置；不只把旧行号批量替换成新行号而掩盖实现变化。阶段快照和历史附件保留原文；当前协议源与发布副本已同步，旧报告顶部注明其快照属性。

## 8. 复查与实施验证边界

- Backend全量451项测试通过，0失败、0错误、0跳过；Frontend 20个测试文件、142项测试通过，生产构建通过；cad-converter 14项unittest通过。
- final-schema共17个唯一版本；协议源与Frontend发布副本逐字节一致；根README历史副本SHA-256与manifest一致；`git diff --check`通过。
- 当前文档链接检查排除原样归档及第一、二阶段快照后通过。快照仍保留已经删除的历史源码链接，用于表达当时证据，不作为当前入口。
- 本机未发现`pwsh`，因此未执行PowerShell治理脚本；远端CI尚未运行。Frontend生产构建保留既有的大chunk警告。
- 未启动真实PostgreSQL、浏览器、Broker、DTU、配线架、交换机或Docker整栈。自动化通过不代表迁移、真实报表数据、多层Topic、硬件命令或部署已经现场验收。

**D01～D10及批次A～E已完成本地实现。剩余工作是P01及第6节列出的真实环境验收，不再存在待裁决的C类编码项。**
