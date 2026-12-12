# CODE_DOCUMENTATION_CONSISTENCY — 第二阶段代码与文档一致性报告

> 本文件是2026-09-09阶段二证据快照。C01～C27的当前处置结果见[基线复查与整改](BASELINE_REVIEW_AND_REMEDIATION.md)，D08～D10及最终契约见[ADR-032](../../../decisions/ADR-032-import-report-and-mqtt-root-contracts.md)；下文“待确认”只保留当时审计语义。

## 1. 结论与审计边界

当前主要业务链有实现，但核心文档、发布副本、历史附件以及兼容API存在不同层次的不一致。其中既有可以凭源码确认的过期描述，也有真实的代码约束缺口。**不能通过只改文档把代码缺口“消除”，也不能直接把历史需求重新定义为待实现功能。**

- 阶段授权：用户已确认第一阶段，当前只执行第二阶段。第三、四阶段未开始。
- 快照：2026-09-08晚至2026-09-09（Asia/Shanghai），HEAD `f8779a648d71729bcb0912f283b622b2bf5239f4`，与第一阶段一致；未fetch，不推断远端。
- 本阶段只新增本报告，不修改第一阶段盘点、业务代码、旧文档、迁移、附件或配置；不提交/推送，不触发设备操作。
- 证据顺序依用户要求：代码/迁移/接口/配置优先，再看测试与有效决定；历史文字仅作来源。下文源码线号以本次快照计算。
- 证据强度：“确认”表示静态调用链、声明、文件内容可直接证明；“待裁决”表示意图冲突；“未验证”表示现场/数据库结果未知。没有把静态检查当作运行验收。
- 工作顺序：重读阶段成果 → 补读工作簿/DOCX → 检查领域/Schema → 比对API/权限/前后端 → 比对MQTT与部署 → 汇总冲突和一致项 → 校验链接与证据。未进行问题修复。

本轮记录 **28 项问题/边界差异**（高优先级 13 项，中优先级 15 项），另列已确认一致的核心约束和仍需外部取证的事项。优先级用于后续处理排序，不是已发生事故的认定。

## 2. 代码实际状态 ↔ 文档描述对照总表

| ID | 优先级 | 分类 | 对照主题 | 结论定位 |
|---|---|---|---|---|
| C01 | 高 | 发布副本漂移 | 帮助页协议漏掉一个命令 | 见下文C01 |
| C02 | 高 | 协议/产品范围冲突 | 单台配置命令存在但正式入口排除 | 见下文C02 |
| C03 | 高 | 调用链约束冲突 | 通用指令运行绕过专用命令准备流程 | 见下文C03 |
| C04 | 高 | 数据写入口冲突 | MQTT台账只读规则未覆盖通用CRUD | 见下文C04 |
| C05 | 高 | 返回数据契约冲突 | MQTT密码脱敏只作用于专用接口 | 见下文C05 |
| C06 | 高 | 鉴权边界缺口 | WebSocket不验证用户身份 | 见下文C06 |
| C07 | 高 | 角色/审计契约冲突 | 命令与工单动作缺少专用角色限制 | 见下文C07 |
| C08 | 高 | 事务契约冲突 | 多步动作未统一具备事务 | 见下文C08 |
| C09 | 高 | 领域身份定义冲突 | 设备ID不是所有设备全局唯一 | 见下文C09 |
| C10 | 中 | 协议内部定义冲突 | panel_id生成方描述不一致 | 见下文C10 |
| C11 | 高 | 多租户范围不明确 | MQTT身份隔离不等于所有REST租户隔离 | 见下文C11 |
| C12 | 高 | 迁移入口冲突 | 贡献指南和治理脚本仍检查历史迁移目录 | 见下文C12 |
| C13 | 中 | Schema描述过期 | 历史迁移号及只看V1的结构印象过期 | 见下文C13 |
| C14 | 中 | 过期功能描述 | README仍把已移除模块列为已实现 | 见下文C14 |
| C15 | 高 | REST文档过期 | 旧API清单混入删除、禁止和已换契约的接口 | 见下文C15 |
| C16 | 中 | 当前/遗留定义混合 | 旧NMS关系仍被定时任务和信息点查询使用 | 见下文C16 |
| C17 | 中 | 决策状态元数据滞后 | 部分ADR已替代但标题状态仍已接受 | 见下文C17 |
| C18 | 高 | 导入附件过期 | 静态链路附件不是当前十八列模板 | 见下文C18 |
| C19 | 中 | 导入附件过期 | IODemo/demo英文样例不是当前信息点模板 | 见下文C19 |
| C20 | 中 | 实现部分覆盖设计 | CAD单位未知时没有文档要求的确认门 | 见下文C20 |
| C21 | 中 | 实现部分覆盖设计 | CAD项目级符号映射编辑没有完整链路 | 见下文C21 |
| C22 | 中 | 前后端行为不一致 | 报表日期筛选未进入SQL | 见下文C22 |
| C23 | 中 | 类型契约不完整 | TS可选字段未表达SQL返回null | 见下文C23 |
| C24 | 中 | 类型残留 | 视图类型仍包含已退役设备/链路枚举 | 见下文C24 |
| C25 | 中 | 文档遗漏 | Excel预览保存在进程内 | 见下文C25 |
| C26 | 中 | 接口实现与输入约束不一致 | 根Topic允许多段输入但路由按单段解析 | 见下文C26 |
| C27 | 中 | CI覆盖遗漏 | 转换器测试不在CI工作流 | 见下文C27 |
| C28 | 中 | 历史需求混入当前能力风险 | 功能工作簿包含大量未实现或已替代需求 | 见下文C28 |

## 3. 冲突详情与证据

### C01 帮助页协议漏掉一个命令

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | PROJECT_CORE要求帮助页发布完整、等内容的核心协议。 |
| 当前代码/Schema | 逐字diff显示 docs 协议比 frontend/public/docs/mqtt-protocol.md 多一行 APPLY_DTU_CONFIG，其余内容相同。 |

确认冲突。帮助页使用旧命令列表；先决定单台配置命令当前定位，再统一源与副本，不能直接选某一份覆盖。

证据：[PROJECT_CORE.md:L167](../../baseline-2026-09-09/PROJECT_CORE.md#L167)；[线架系统功能需求与MQTT协议设计.md:L940](../../../线架系统功能需求与MQTT协议设计.md#L940)；[mqtt-protocol.md:L939](../../../../frontend/public/docs/mqtt-protocol.md#L939)；[HelpDocumentPage.vue:L14](../../../../frontend/src/pages/HelpDocumentPage.vue#L14)。

### C02 单台配置命令存在但正式入口排除

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 核心协议7.10有10种命令；PROJECT_CORE称除OTA外八种；system-management明确“不存在单台验证 DTU 场景”。 |
| 当前代码/Schema | Validator允许APPLY_DTU_CONFIG；ControlInterfaceTestService只列8种；系统配置页面只提供租户批量广播。通用commands记录+run可走Validator路径（显式target=dtu）。 |

确认代码/协议/决策混合。第一阶段“PARTIAL入口”现细化为：专用入口没有，底层命令允许；最终是遗留能力还是遗漏必须裁决。不能据此擅自补页面。

证据：[线架系统功能需求与MQTT协议设计.md:L940](../../../线架系统功能需求与MQTT协议设计.md#L940)；[system-management.md:L14](../../features/system-management.md#L14)；[ControlInterfaceTestService.java:L32](../../../../backend/src/main/java/com/smartpatch/panel/service/ControlInterfaceTestService.java#L32)；[MqttProtocolValidator.java:L21](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java#L21)；[CommandMqttService.java:L37](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/CommandMqttService.java#L37)。

### C03 通用指令运行绕过专用命令准备流程

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 当前规则要求真实归属、租户限制、查询等待集合及映射版本闭环。 |
| 当前代码/Schema | NmsCommandDispatchService经租户检查、dispatchDtuCommand注册状态期待/映射目标；CommandActionController.run直接调用CommandMqttService。后者可从payload取customer_id/dtu_id并发布，不调用isCustomerAllowed、Tracker.register或stageMappingSync。 |

确认两条执行路径约束不同。通用入口创建的查询可能无command_status_expectations，映射可能无nms_mapping_sync_targets；不宣称所有run都会失败，正式调度准备过的记录与直接CRUD记录不同。

证据：[PROJECT_CORE.md:L155](../../baseline-2026-09-09/PROJECT_CORE.md#L155)；[NmsCommandDispatchService.java:L46](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsCommandDispatchService.java#L46)；[NmsCommandDispatchService.java:L54](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsCommandDispatchService.java#L54)；[CommandActionController.java:L23](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java#L23)；[CommandMqttService.java:L29](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/CommandMqttService.java#L29)。

### C04 MQTT台账只读规则未覆盖通用CRUD

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | device-management要求DTU/配线架由MQTT建档，身份只读、删除被拒绝；专用DeviceController确有来源限制。 |
| 当前代码/Schema | ResourceRegistry仍注册dtus/dtu-panels/dtu-port-states/commands等可写列。Phase2/Phase3共用同一个registry；GenericCrudService只阻止mqtt-configs和device-models/model-ports写操作，其他资源直接写表。 |

确认代码边界缺口。ADMIN/OPERATOR等有权限调用通用端点可修改这些记录（仍受DB约束）；不表示能自动同步为完整devices资产。域operations/visualization未用于两个Controller的资源访问过滤。

证据：[device-management.md:L24](../../features/device-management.md#L24)；[ResourceRegistry.java:L23](../../../../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java#L23)；[ResourceRegistry.java:L44](../../../../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java#L44)；[Phase3CrudController.java:L43](../../../../backend/src/main/java/com/smartpatch/panel/controller/Phase3CrudController.java#L43)；[GenericCrudService.java:L62](../../../../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java#L62)。

### C05 MQTT密码脱敏只作用于专用接口

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | system-management写“密码不返回明文”。专用/system/mqtt-configs选择password_configured。 |
| 当前代码/Schema | GET /api/phase2/mqtt-configs及/api/phase3/mqtt-configs共用GenericCrudService.select *；注册表映射mqtt_client_configs，password为该表列。通用notification-configs同样返回smtp_password。 |

确认静态返回链包含明文凭据字段，需优先处理；本轮未读取真实密码、未请求运行服务。不能把专用页面脱敏描述扩大到全部接口。

证据：[system-management.md:L13](../../features/system-management.md#L13)；[SystemMqttConfigController.java:L260](../../../../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java#L260)；[ResourceRegistry.java:L41](../../../../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java#L41)；[GenericCrudService.java:L44](../../../../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java#L44)；[V1__final_schema.sql:L446](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L446)。

### C06 WebSocket不验证用户身份

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 核心约束强调登录/角色/后端保护；文档未明确公开机柜与告警事件流。 |
| 当前代码/Schema | SecurityConfig放行/ws/**；WebSocketConfig设置Origin但没有握手鉴权拦截器；RackEventWebSocketHandler仅按rackId加入会话；AlertWebSocketHandler登记连接后广播。 |

确认实现缺口而非证明已有外部泄漏。Origin限制不是用户身份认证。Current State应明确事件流当前边界，设计是否允许公开需要裁决。

证据：[PROJECT_CORE.md:L168](../../baseline-2026-09-09/PROJECT_CORE.md#L168)；[SecurityConfig.java:L49](../../../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java#L49)；[WebSocketConfig.java:L22](../../../../backend/src/main/java/com/smartpatch/panel/config/WebSocketConfig.java#L22)；[RackEventWebSocketHandler.java:L21](../../../../backend/src/main/java/com/smartpatch/panel/rack/RackEventWebSocketHandler.java#L21)；[AlertWebSocketHandler.java:L18](../../../../backend/src/main/java/com/smartpatch/panel/phase2/AlertWebSocketHandler.java#L18)。

### C07 命令与工单动作缺少专用角色限制

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 项目要求写按钮及后端角色校验；受控操作的操作人应可追溯。 |
| 当前代码/Schema | CommandActionController和WorkOrderActionController没有@PreAuthorize；落在SecurityConfig.anyRequest().authenticated()。工单operator/assignee由请求或默认admin提供，未统一取Principal。 |

确认角色保护粒度与审计来源不一致；不是匿名写接口。当前可创建角色主要为管理员，但兼容其他角色仍不能把“登录即可”写成角色限制完备。

证据：[PROJECT_CORE.md:L168](../../baseline-2026-09-09/PROJECT_CORE.md#L168)；[CommandActionController.java:L16](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java#L16)；[WorkOrderActionController.java:L18](../../../../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java#L18)；[WorkOrderActionController.java:L53](../../../../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java#L53)；[SecurityConfig.java:L50](../../../../backend/src/main/java/com/smartpatch/panel/config/SecurityConfig.java#L50)。

### C08 多步动作未统一具备事务

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | PROJECT_CORE要求写失败不留下部分写入，多SQL提交链使用事务。 |
| 当前代码/Schema | GenericCrudService和alertToWorkOrder有事务；CommandActionController.cancel及工单assign/process/close执行更新、日志、回查，但没有方法/类事务；CommandMqttService发布前后同时涉及外部MQTT与DB。 |

确认存在失败后部分写入路径。MQTT外部副作用不能由数据库事务自动回滚；应按具体动作写限制，不把所有写接口概括为原子操作。

证据：[PROJECT_CORE.md:L171](../../baseline-2026-09-09/PROJECT_CORE.md#L171)；[CommandActionController.java:L27](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java#L27)；[WorkOrderActionController.java:L44](../../../../backend/src/main/java/com/smartpatch/panel/controller/WorkOrderActionController.java#L44)；[CommandMqttService.java:L56](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/CommandMqttService.java#L56)。

### C09 设备ID不是所有设备全局唯一

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | PROJECT_CORE和ADR-009称devices.device_id区分大小写、全局唯一。 |
| 当前代码/Schema | V1分别用MANUAL的(device_id)和MQTT的(customer_id,device_type,device_id)部分唯一索引；rack-management已写MQTT分域。未发现V2–V16改为全局唯一。 |

确认冲突。主键id、业务device_id、MQTT复合身份需分别写清；现有代码不应被文档全局唯一说法覆盖。是否未来收紧不在本阶段决定。

证据：[PROJECT_CORE.md:L135](../../baseline-2026-09-09/PROJECT_CORE.md#L135)；[ADR-009-unified-device-port-identity-and-rack-planning.md:L13](../../../decisions/ADR-009-unified-device-port-identity-and-rack-planning.md#L13)；[V1__final_schema.sql:L201](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L201)；[V1__final_schema.sql:L202](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L202)；[rack-management.md:L10](../../features/rack-management.md#L10)。

### C10 panel_id生成方描述不一致

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 7.3字段表称panel_id由业务系统分配；紧随其后的说明称DTU地址配置阶段生成并持久化。 |
| 当前代码/Schema | MqttMessageProcessor接收panel_id保存；本仓库未包含设备固件，不能确认DTU实际生成规则。 |

确认文档内部矛盾。平台现状只能写“接收上报的逻辑ID”，不能声称平台实现了生成或验证默认拼接规则。

证据：[线架系统功能需求与MQTT协议设计.md:L627](../../../线架系统功能需求与MQTT协议设计.md#L627)；[线架系统功能需求与MQTT协议设计.md:L631](../../../线架系统功能需求与MQTT协议设计.md#L631)；[MqttMessageProcessor.java:L752](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java#L752)。

### C11 MQTT身份隔离不等于所有REST租户隔离

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | PROJECT_CORE写空租户配置不改变业务数据租户隔离；MQTT历史/状态查询需按customer_id+dtu_id。 |
| 当前代码/Schema | MQTT入口检查运行租户；buildings/floors/rooms等无customer_id；GenericCrudService.page无按登录用户租户过滤且对mqtt-messages/dtus直接查询。DECISIONS另写“本期不做分权分域”。 |

确认描述范围冲突。系统有MQTT命名空间及运行租户约束，不能宣称资源台账/API全局具备租户授权。需区分设备身份、Broker范围与用户权限。

证据：[PROJECT_CORE.md:L147](../../baseline-2026-09-09/PROJECT_CORE.md#L147)；[DECISIONS.md:L21](../../baseline-2026-09-09/DECISIONS.md#L21)；[V1__final_schema.sql:L37](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L37)；[GenericCrudService.java:L33](../../../../backend/src/main/java/com/smartpatch/panel/resource/GenericCrudService.java#L33)；[MqttClientConfigService.java:L218](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttClientConfigService.java#L218)。

### C12 贡献指南和治理脚本仍检查历史迁移目录

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | CONTRIBUTING要求新增迁移前检查db/migration最大号；治理脚本只枚举该目录。 |
| 当前代码/Schema | application.yml运行final-schema；其版本为V1–V16。CI调用治理脚本，因此“Flyway版本检查通过”实际主要覆盖历史目录，不能证明运行目录版本无冲突。 |

确认工具与当前运行基线不一致。第四阶段文档规则须以运行目录为准；治理脚本修复需另获编码授权。

证据：[CONTRIBUTING.md:L38](../../../../CONTRIBUTING.md#L38)；[check-repository-governance.ps1:L50](../../../../scripts/check-repository-governance.ps1#L50)；[application.yml:L28](../../../../backend/src/main/resources/application.yml#L28)；[ci.yml:L28](../../../../.github/workflows/ci.yml#L28)。

### C13 历史迁移号及只看V1的结构印象过期

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | PROJECT_CORE/README称历史V1–V44，部分说明称V1直接创建当前全部表。 |
| 当前代码/Schema | 历史目录有V45；运行final-schema还追加V2–V16，V8删旧表、V14重建CAD、V15理线架、V16复核版本。 |

确认文档需区分初始基线与按顺序应用后的最终结构。不能把历史V45当作待执行的当前迁移。

证据：[PROJECT_CORE.md:L106](../../baseline-2026-09-09/PROJECT_CORE.md#L106)；[README.md:L769](https://github.com/ttonghao-thao/smart-patch-panel/blob/f8779a648d71729bcb0912f283b622b2bf5239f4/README.md#L769)；[V45__mqtt_port_state_and_mapping_delivery.sql:L1](../../../../backend/src/main/resources/db/migration/V45__mqtt_port_state_and_mapping_delivery.sql#L1)；[V16__cad_review_evidence.sql:L1](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L1)。

### C14 README仍把已移除模块列为已实现

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | README同时写巡检/智能分析/集成等已下线和“巡检任务、巡检记录、扫码巡检和异常转工单”；PROJECT_CORE仍有扫码巡检。 |
| 当前代码/Schema | V8删除inspection/gis/analysis/integration/dynamic-link等表；router把旧入口重定向。MobileInfoPointController仅提供二维码详情。 |

确认过期陈述。扫码查看保留、独立巡检下线，两者不能合并为同一能力。

证据：[README.md:L124](https://github.com/ttonghao-thao/smart-patch-panel/blob/f8779a648d71729bcb0912f283b622b2bf5239f4/README.md#L124)；[PROJECT_CORE.md:L114](../../baseline-2026-09-09/PROJECT_CORE.md#L114)；[V8__p2_menu_cleanup_and_snmp_mac_scan.sql:L41](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L41)；[index.ts:L127](../../../../frontend/src/router/index.ts#L127)；[MobileInfoPointController.java:L22](../../../../backend/src/main/java/com/smartpatch/panel/controller/MobileInfoPointController.java#L22)。

### C15 旧API清单混入删除、禁止和已换契约的接口

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 2026-06-23 API清单自称当前主要API，仍列demo/events、actual-links、GIS、inspection、analysis、/api/nms/{resource}、端口CRUD和旧CAD校准/转换接口。 |
| 当前代码/Schema | 当前未找到这些删除接口的控制器实现；PortController写接口明确denyAll；CadImportController现为review/registration/regions/publish。列表日期虽旧，内容又含后期VCT/导出增补，不能按单一日期可靠判断。 |

确认需按接口逐项重建，不可整份搬进INTERFACES。详见本报告REST样例表；本轮未以HTTP探测认定404。

证据：[2026-06-23-backend-api-list.md:L5](../../reference/2026-06-23-backend-api-list.md#L5)；[2026-06-23-backend-api-list.md:L32](../../reference/2026-06-23-backend-api-list.md#L32)；[PortController.java:L34](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortController.java#L34)；[CadImportController.java:L61](../../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java#L61)。

### C16 旧NMS关系仍被定时任务和信息点查询使用

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | ADR-016明确当前核验不生成精确实际链路；P2文档宣布核心/高级台账入口下线。 |
| 当前代码/Schema | actual_port_links确无当前Java引用；但nms_port_relations仍被NmsCorrelationService调度更新、InfoPointController.relationRows查询。不能把两个表一起判作完全死代码。 |

确认保留范围需单列。旧关系查询是残留实现，不能提升为新的主链路真相；也不能在Current State声称所有旧NMS底层已删除。

证据：[ADR-016-rfid-snmp-planned-link-verification.md:L5](../../../decisions/ADR-016-rfid-snmp-planned-link-verification.md#L5)；[NmsCorrelationService历史副本:L29](../sources/NmsCorrelationService.previous.java#L29)；[InfoPointController.java:L495](../../../../backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java#L495)；[NmsMacMonitoringService.java:L27](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMacMonitoringService.java#L27)。

### C17 部分ADR已替代但标题状态仍已接受

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | ADR-003/013/014/015顶部已有替代说明，正文保留旧结论；ADR-009仍列每条规划绑定信息点，后续ADR-014放宽。 |
| 当前代码/Schema | PortTopologyService允许MANUAL后补信息点；PlannedLinkVerificationService走双信号核验。 |

确认应保留历史、按条目标Superseded。不是要求删除这些ADR，也不是把同一ADR仍有效部分全部作废。

证据：[ADR-003-dtu-record-source-and-editability.md:L3](../../../decisions/ADR-003-dtu-record-source-and-editability.md#L3)；[ADR-013-mqtt-status-query-and-actual-link-reconciliation.md:L1](../../../decisions/ADR-013-mqtt-status-query-and-actual-link-reconciliation.md#L1)；[ADR-014-manual-planning-static-actual-boundary.md:L3](../../../decisions/ADR-014-manual-planning-static-actual-boundary.md#L3)；[PortTopologyService.java:L282](../../../../backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java#L282)。

### C18 静态链路附件不是当前十八列模板

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | docs/静态链路信息.xlsx，Sheet1!A1:D1为SwitchPortInfo/PannelPortInfo/PointInfo/PointLevel。 |
| 当前代码/Schema | 当前要求名称包含“静态链路信息”的sheet及STATIC_LINK_HEADERS十八列；文件先因Sheet1不匹配被拒绝，即便改sheet名也会因表头不符被拒绝。 |

确认旧样例不可直接导入。后续应把下载模板API作为现行格式来源，附件保留并标历史。

证据：[TemplateExcelImportService.java:L35](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L35)；[TemplateExcelImportService.java:L465](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L465)；[TemplateExcelImportService.java:L478](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L478)；[静态链路信息.xlsx](../../../静态链路信息.xlsx) `Sheet1!A1:D1`。

### C19 IODemo/demo英文样例不是当前信息点模板

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | IODemo.xls point!A1:L1为12个英文列；demo.xls point!A1:O1为15个混合设备/端口/点位列。 |
| 当前代码/Schema | 当前信息点sheet名称“信息点”，15中文列，静态链路18中文列；不能因扩展名受支持而认为旧模板可接受。 |

确认这些文件属于历史输入示例；管理单元/链路查询XLS是报表样例，不是当前导入契约。

证据：[TemplateExcelImportService.java:L41](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L41)；[TemplateExcelImportService.java:L219](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L219)；[IODemo.xls](../../../IODemo.xls) `point!A1:L1`；[demo.xls](../../../demo.xls) `point!A1:O1`。

### C20 CAD单位未知时没有文档要求的确认门

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | CAD Word说明正文段落P52要求“单位未知时禁止直接计算范围和点位坐标，需用户确认”。 |
| 当前代码/Schema | Python缺失INSUNITS默认0，继续算图框/百分比并返回units；CadImportService保存summary但发布就绪校验未检查单位确认。 |

确认该设计要求未完整实现。当前百分比渲染不等于真实长度标定；不在本阶段猜测是否应保留这项要求。

证据：[app.py:L515](https://github.com/ttonghao-thao/smart-patch-panel/blob/f8779a648d71729bcb0912f283b622b2bf5239f4/cad-converter/app.py#L515)；[app.py:L628](https://github.com/ttonghao-thao/smart-patch-panel/blob/f8779a648d71729bcb0912f283b622b2bf5239f4/cad-converter/app.py#L628)；[CadImportService.java:L198](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java#L198)；[CAD说明](../../../CAD-DXF文件交付与系统处理说明（B级）.docx) 正文段落P52。

### C21 CAD项目级符号映射编辑没有完整链路

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | CAD Word P105要求首次导入建立块名/符号到服务类型映射，P116要求说明一个符号代表几个点。 |
| 当前代码/Schema | 转换器返回五组固定sourcePattern；cad_symbol_mappings存储并可查询；review只更新sheets/floors/rooms/points，未找到编辑映射后驱动转换器重识别的完整API/UI。 |

确认表存在不等于映射工作台实现。可编辑点位serviceType与项目符号识别规则是不同能力；后者记PARTIAL/Planned待裁决。

证据：[app.py:L631](https://github.com/ttonghao-thao/smart-patch-panel/blob/f8779a648d71729bcb0912f283b622b2bf5239f4/cad-converter/app.py#L631)；[CadImportService.java:L178](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java#L178)；[CadImportService.java:L197](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java#L197)；[CAD说明](../../../CAD-DXF文件交付与系统处理说明（B级）.docx) P105/P116。

### C22 报表日期筛选未进入SQL

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 前端ReportCenterPage提供开始/结束日期并传给查询；报表文档描述筛选、导出。 |
| 当前代码/Schema | ReportController.rows接受startDate/endDate却未在任何SQL使用；部分类型连keyword也不使用；patch-port-usage直接group所有ports.status而非筛选配线架。 |

确认界面控制项与实际统计口径不一致。不能承诺按所选日期或仅配线架端口出报表；未运行数据库核对实际数值。

证据：[ReportCenterPage.vue:L11](../../../../frontend/src/pages/ReportCenterPage.vue#L11)；[ReportController.java:L96](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java#L96)；[ReportController.java:L100](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java#L100)。

### C23 TS可选字段未表达SQL返回null

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 前端PortLink.info_point_id?: number等表示可缺失，却不允许null；RackRecord/Device多个外连接字段同样用可选string/number。 |
| 当前代码/Schema | PortTopologyService返回Map及LEFT JOIN列；V4允许MANUAL info_point_id为null；没有统一的Map null去除/类型契约生成。 |

确认静态类型不精确；已有页面做空值判断，不能直接宣称已发生崩溃。vue-tsc通过只验证声明内部，不验证运行JSON。

证据：[rackVisualization.ts:L128](../../../../frontend/src/types/rackVisualization.ts#L128)；[V4__manual_planned_link_optional_info_point.sql:L1](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L1)；[PortTopologyService.java:L85](../../../../backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java#L85)。

### C24 视图类型仍包含已退役设备/链路枚举

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 前端RackDeviceType包含router/server/other，RackLink.kind有actual，RackPort有in_dynamic_link；旧功能清单也描述任意设备与实际链路。 |
| 当前代码/Schema | 当前型号服务/Schema限定SWITCH/ELECTRONIC_PATCH_PANEL/DTU/CABLE_MANAGER；toWorkbench转换只构造planned链接；动态表已删。 |

确认类型面宽于当前领域。不是声称服务端支持router/server，也不因不同大小写/字符串ID就认定API错误；显示层转换正常部分见类型对照。

证据：[rackWorkbench.ts:L13](../../../../frontend/src/types/rackWorkbench.ts#L13)；[rackWorkbench.ts:L63](../../../../frontend/src/types/rackWorkbench.ts#L63)；[rackWorkbench.ts:L215](../../../../frontend/src/utils/rackWorkbench.ts#L215)；[V15__cable_manager_device_type.sql:L4](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L4)。

### C25 Excel预览保存在进程内

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 当前功能文档说明校验后提交，但没有清楚说明preview重启丢失/多实例不共享。 |
| 当前代码/Schema | TemplateExcelImportService使用ConcurrentHashMap预览，按importId取回并在提交后remove；不是数据库import_jobs恢复队列。 |

确认影响部署的未记录边界。当前状态需写明提交依赖同一进程保存的预览；不据此擅自设计分布式缓存。

证据：[information-point-management.md:L14](../../features/information-point-management.md#L14)；[TemplateExcelImportService.java:L55](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L55)；[TemplateExcelImportService.java:L294](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L294)；[TemplateExcelImportService.java:L833](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L833)。

### C26 根Topic允许多段输入但路由按单段解析

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 系统配置允许填写根Topic，DTO仅NotBlank/Size；协议说明项目可统一修改根前缀，未写只允许一个层级。 |
| 当前代码/Schema | Gateway按完整root拼订阅；MqttTopicRouter却将rootTopic与split后的parts[0]比较。填site/panel会订阅site/panel/...但入站报root mismatch。 |

确认配置可接受值与运行解析范围不一致；默认单段线架系统不受影响。需决定限制输入还是支持多段，不能在基线重建时自行更改。

证据：[SystemMqttConfigController.java:L318](../../../../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java#L318)；[SystemMqttConfigController.java:L329](../../../../backend/src/main/java/com/smartpatch/panel/controller/SystemMqttConfigController.java#L329)；[MqttTopicRouter.java:L17](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopicRouter.java#L17)；[PahoMqttGateway.java:L236](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/PahoMqttGateway.java#L236)。

### C27 转换器测试不在CI工作流

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 项目要求跨模块验证，第一阶段有Python转换器测试成功记录。 |
| 当前代码/Schema | .github/workflows/ci.yml只有governance/backend/frontend，未配置python unittest；变更记录检查的源码正则也未包含cad-converter。 |

确认CI绿灯不代表转换器检查。代码未改，本轮不重复全部测试，不将第一阶段401/136/12冒充第二阶段新测试结果。

证据：[ci.yml:L18](../../../../.github/workflows/ci.yml#L18)；[ci.yml:L38](../../../../.github/workflows/ci.yml#L38)；[test_app.py:L1](../../../../cad-converter/test_app.py#L1)。

### C28 功能工作簿包含大量未实现或已替代需求

| 对照侧 | 事实 |
|---|---|
| 文档/界面 | 两个工作簿软件表仍列GPS/GIS、全网链路、首次全端口测长、国产数据库/鸿蒙、软件授权、导出机柜效果图、精确实际链路等。 |
| 当前代码/Schema | 当前代码为受控设备台账/规划核验、SNMP v1/v2c、SSH VCT和PostgreSQL；没有足够源码证据支持上述全部要求，GIS光缆旧模块已删除。 |

确认工作簿是需求集合，不是完成清单；逐行判定见附录。未找到实现不自动转成当前待办，仍有效性需要确认。

证据：[PROJECT_CORE.md:L21](../../baseline-2026-09-09/PROJECT_CORE.md#L21)；[V8__p2_menu_cleanup_and_snmp_mac_scan.sql:L49](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L49)；[Snmp4jNmsSwitchCollector.java:L81](../../../../backend/src/main/java/com/smartpatch/panel/service/snmp/Snmp4jNmsSwitchCollector.java#L81)；[VctVendorProfile.java:L8](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/VctVendorProfile.java#L8)；[功能描述表-all](../../../smart-patch-panel功能描述表-all.xlsx) `软件!C23:D47`。

## 4. 已核查一致的核心约束

以下不能因历史文档里出现其他说法而重新设计；仅确认所列调用路径，不为C03～C08的兼容路径作担保。

| 主题 | 当前代码 ↔ 有效文档 | 判定与证据 |
|---|---|---|
| 楼栋/楼层/房间 | buildings→floors→rooms；floor_no；房间normal_room与wiring_room互斥。 | 当前主模型一致；外键允许NULL与业务创建校验应分层描述。 [RoomController.java:L33](../../../../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java#L33)；[V1__final_schema.sql:L71](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L71)；[building-management.md:L13](../../features/building-management.md#L13) |
| 机柜与U位 | 机柜是racks；U是容量与安装区间；上架高度来自型号，检查重叠/越界。 | 一致，不创建独立U对象表。 [DevicePlacementService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/rack/DevicePlacementService.java#L1)；[rack-management.md:L9](../../features/rack-management.md#L9) |
| 型号/实例/端口 | device_models、device_model_ports与devices、ports分离，DRAFT→READY；确认端口集合决定数量。 | 一致，理线架是无端口特例。 [DeviceModelManagementService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/DeviceModelManagementService.java#L1)；[DECISIONS.md:L18](../../baseline-2026-09-09/DECISIONS.md#L18) |
| 手工/静态规划 | MANUAL允许无信息点；STATIC导入要求完整字段；端点交换机↔配线架。 | 一致；旧ADR-009必填结论已被后续替代。 [PortTopologyService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/rack/PortTopologyService.java#L1)；[ADR-014-manual-planning-static-actual-boundary.md:L3](../../../decisions/ADR-014-manual-planning-static-actual-boundary.md#L3) |
| 联合核验 | CORRECT为RFID占用与规划交换机端口SNMP正常的双信号证据，不能证明跳线精确对端。 | 一致；不能把核验通过改名为实际链路正确。 [PlannedLinkVerificationService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/rack/PlannedLinkVerificationService.java#L1)；[ADR-016-rfid-snmp-planned-link-verification.md:L25](../../../decisions/ADR-016-rfid-snmp-planned-link-verification.md#L25) |
| 配置/观测端口 | ports提供稳定配置事实；nms_switch_ports是观测接口；去除IF_INDEX_EXACT历史推断。 | 一致。 [SwitchSnmpBindingService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/SwitchSnmpBindingService.java#L1)；[V13__switch_logical_and_observed_port_boundary.sql:L27](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L27)；[ADR-027-switch-configured-observed-port-boundary.md:L13](../../../decisions/ADR-027-switch-configured-observed-port-boundary.md#L13) |
| MAC基线 | planned_port_links及登记MAC提供基线，真实SNMP快照提供观测。 | 一致；未观测不能单独证明无终端。 [NmsMacMonitoringService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsMacMonitoringService.java#L1)；[spp-operations.md:L20](../../features/spp-operations.md#L20) |
| VCT执行 | SSHJ、固定主机指纹、AES-GCM、固定Huawei/H3C/Cisco命令、物理电口及影响确认。 | 平台实现与ADR-025/027一致；机型固件覆盖未经本次实机确认。 [NmsVctService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsVctService.java#L1)；[VctVendorProfile.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/vct/VctVendorProfile.java#L1)；[spp-operations.md:L32](../../features/spp-operations.md#L32) |
| CAD发布 | 已有楼栋、ASCII DXF候选、保存复核、版本校验、单数据库事务发布、保留来源。 | 与ADR-028及当前功能文档一致；C20/C21的B级增强要求未全部实现。 [CadImportService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java#L1)；[cad-building-import.md:L43](../../features/cad-building-import.md#L43) |
| Excel事务 | 按有效行逐行独立事务提交，整批可能部分成功；CAD采用整次发布事务。 | 这是不同操作的已明确语义，不应误报二者冲突。 [TemplateExcelImportService.java:L66](../../../../backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java#L66)；[rack-management.md:L42](../../features/rack-management.md#L42)；[TASK_BOARD.md:L138](../../baseline-2026-09-09/TASK_BOARD.md#L138) |
| 认证缓存 | 用户详情进程内短缓存、默认15秒、用户变更失效；SUPER_ADMIN授予ADMIN/OPERATOR权限。 | 一致；角色字符串缺少SUPER_ADMIN不必然拒绝超级管理员。 [CustomUserDetailsService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/security/CustomUserDetailsService.java#L1)；[UserPrincipal.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/security/UserPrincipal.java#L1)；[system-management.md:L12](../../features/system-management.md#L12) |
| 存储/部署 | LocalStorageService实际使用；MinioStorageService预留且未实现；Compose仍可启动MinIO。 | README已写MinIO预留，不将其误报为已上线对象存储。 [LocalStorageService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/impl/LocalStorageService.java#L1)；[MinioStorageService.java:L1](../../baseline-2026-09-09/sources/MinioStorageService.previous.java#L1)；[README.md:L26](https://github.com/ttonghao-thao/smart-patch-panel/blob/f8779a648d71729bcb0912f283b622b2bf5239f4/README.md#L26) |
| Windows原生部署 | 未提交设计描述Caddy/服务化等；现有正式交付仍以Compose配置与脚本为证据。 | Planned，未提交文档不是已实施变更。 [2026-09-08-windows-native-deployment-design.md:L1](../../designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md#L1)；[docker-compose.yml:L1](../../../../docker-compose.yml#L1) |

## 5. REST接口与前端调用对照

本节给出当前入口、旧描述差异和契约含义，不以Controller文件存在推断其所有方法可写。继承自BaseCrudController的列表/详情要与覆盖方法一起核查；通用资源要展开ResourceRegistry。本轮未启动服务，因此“删除”指源码无处理器及迁移/路由有退役证据，不声称对线上URL执行过404检查。

| 文档或调用 | 当前代码实际行为 | 分类/证据 |
|---|---|---|
| `/api/ports` 被旧API清单称CRUD | GET继承读取；POST/PUT/DELETE覆盖为denyAll。 | 接口描述过期；[PortController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortController.java#L1) |
| `/api/dtus`新增/修改/删除 | 专用处理器存在，但直接抛409，提示MQTT同步/设备管理；不是可用DTU CRUD。 | 存在不等于实现可写；[NmsDtuPortalController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsDtuPortalController.java#L1) |
| `/api/phase2/{resource}`与`/api/phase3/{resource}` | 共用资源白名单，未按operations/visualization域分流；有读写及返回字段问题C04/C05。 | 仍可达兼容入口；[ResourceRegistry.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/resource/ResourceRegistry.java#L1) |
| `POST /api/commands/{id}/run` | 测试指令页仍调用；直连CommandMqttService，无专用准备步骤。 | C03/C07；[CommandActionController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java#L1) |
| `POST /api/commands/{id}/cancel` | 只将数据库状态改failed并记录日志；不向DTU发送取消执行命令。 | “取消”不可解释成撤销硬件操作；[CommandActionController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java#L1) |
| `/api/racks/{rackId}/planned-links` | 列表/新增/删除、precheck、信息点更新、端点移动、verify、mapping-sync。 | 当前功能文档已有；旧清单不完整；[RackTopologyController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java#L1) |
| 旧`actual-links`和`demo/events` | RackTopologyController无此接口；只有规划与port-statuses等当前入口。 | 旧实际/模拟功能退役；[RackTopologyController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/RackTopologyController.java#L1) |
| 旧`/api/rooms/{id}/three-scene` | RoomController无此处理器；当前运营3D由大屏接口和前端程序化场景承担。 | 旧接口不能迁入新契约；[RoomController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/RoomController.java#L1) |
| 旧`/api/gis/*`、`/api/inspection/*`、`/api/analysis/*`、`/api/webhooks/*` | 当前controller目录未发现对应处理器；V8删除配套表。 | 历史扩展模块退役；[V8__p2_menu_cleanup_and_snmp_mac_scan.sql:L1](../../../../backend/src/main/resources/db/final-schema/V1__final_schema.sql#L1) |
| 旧`/api/nms/{resource}`、`/api/relations/*` | 当前未找到相应通用NMS/关系Controller；部分NMS底层服务仍运行。 | 删除入口≠删掉服务；[NmsTopologyService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/service/NmsTopologyService.java#L1) |
| CAD旧`layers/calibration/convert/failures/artifacts` | 当前为upload/list/detail/parse/review/candidates/registration/regions/publish；parse路径重用但语义变化。 | 同路径不代表兼容旧payload；[CadImportController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/CadImportController.java#L1) |
| `/api/information-points/import/{validate,commit,template}` | 信息点15列；validate multipart、commit JSON预览ID；管理员写，模板登录可读。 | 当前契约；[TemplateImportController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/TemplateImportController.java#L1) |
| `/api/rack/static-links/import/{validate,commit,template}` | 静态18列；不能导入旧四列附件。 | C18；[TemplateImportController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/TemplateImportController.java#L1) |
| `GET /api/switches/{id}/ports` | 按配置端口展示；另有observed-ports读取观测接口。 | 旧“端口”用词须拆分；[NmsSwitchPortalController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsSwitchPortalController.java#L1) |
| `POST /api/nms-vct/manual` | devicePortId优先，兼容switchPortId；impactConfirmed必需，返回202/异步任务。 | 配置端口ID与观测端口ID不能互换；[NmsVctController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java#L1) |
| `GET /api/service/commands` | 生产指令只读聚合；测试指令页和工单动作是另外入口。 | 页面只读不等于底层commands表不可写；[ServiceCommandQueryController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/ServiceCommandQueryController.java#L1) |
| `GET /api/reports/{type}` | 接收日期但不用于SQL，patch-port-usage统计所有ports。 | C22；[ReportController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/ReportController.java#L1) |
| `GET /api/mobile/info-points/{code}` | 公开扫码详情，读取信息点与静态链路；无完整扫码巡检流程。 | 公开范围应明列；[MobileInfoPointController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/MobileInfoPointController.java#L1) |
| `GET /api/port-overview/events`与`/ws/racks` | SSE走带认证请求；WebSocket当前只按Origin/rackId接入。 | 两条实时通道鉴权不同；[PortOverviewRealtimeController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/PortOverviewRealtimeController.java#L1) |

## 6. MQTT Topic、Payload与设备侧责任对照

根前缀默认`线架系统`；默认单段Topic下，Router的实体层级与协议7.1一致。多段根限制见C26，协议副本差异见C01。下面是按消息族检查的结果，不把平台校验器视为固件实现，也不宣称平台对文档每个可选字段都做强类型验证。

表内设备主题省略共同前缀`{root}/{customer_id}/`。两个广播完整主题分别为`{root}/broadcast/dtu/discover`、`{root}/broadcast/dtu/config`，租户筛选由广播Payload表达。

| 主题/协议 | 字段与代码核对 | 结论 |
|---|---|---|
| 信封7.2 | msg_id、timestamp、dtu_id、type、payload；Topic/信封DTU与panel大小写精确比对 | 主结构一致；C10生成方描述冲突另列 |
| `dtu/{dtu}/register` 7.3 | firmware_version/network_type/panel_count/uptime/panels；数组数量一致、address 1～247、position 1～128 | 校验与平台建档链存在；固件是否按此发送未知 |
| `dtu/{dtu}/status` 7.4 | network_status、panel_online/offline、mqtt_connected、rs485_status；CPU/内存可选；OTA另走分支 | 环境温度与设备硬件温度分表，与当前文档一致 |
| LWT 7.13 | 固定信封允许省略msg_id/timestamp；校验器据字段缺失走LWT分支，处理器生成本地消息ID | 不能把普通status校验规则无条件套在LWT；未验证设备实际LWT |
| `patchpanel/{dtu}/{panel}/event` 7.5 | CONNECT/DISCONNECT/MOVE，新旧UID的空值组合；port_id 1～24，jumper_uid 16大写hex | 协议/校验主规则一致；不是根据事件构造精确交换机对端 |
| `patchpanel/.../alarm` 7.6 | ILLEGAL_CONNECT/DISCONNECT、WARNING/CRITICAL、期望/实际UID | 物理观测与合规告警分开，已应用映射影响合规判定 |
| `patchpanel/.../status` 7.7 | panel_id/position/address/online/last_poll_time/ports | 数组端口快照校验；状态查询可据此完成 |
| `jumper/{dtu}/status` 7.8 | panels及各面板ports；汇总只代表配线架端观测 | 不可从两个配线架UID推导当前合法跳线 |
| `env/{dtu}/sensor` 7.9 | 温湿度及sensor_update_time可缺失；无采样时间则只记日志、不新增读数 | 与更新后的协议一致，不能按旧版误报必填缺失 |
| `dtu/{dtu}/control` 7.10 | command/target/params；10种Validator命令，测试页8种 | APPLY_DTU_CONFIG范围冲突C02；查询与response完成方式不同 |
| `dtu/{dtu}/response` 7.11 | original_msg_id/command/success/result/error_code/error_message；成功/失败组合互斥，错误码白名单 | 正式响应关联按租户、DTU、命令及原消息ID；通用下发缺少准备步骤见C03 |
| QoS/Retain 7.12 | 默认配置QoS=1；panel status与env订阅为0，其余使用配置值；下发retained=false | 默认相符；订阅QoS不是设备发布QoS的证明；配置值可覆盖默认 |
| discover广播7.14 | 全局Topic；请求与REGISTER discovery_request_id响应关联 | 运行配置空租户允许全量发现；不是所有业务API公开租户 |
| config广播7.15 | 必选非空已注册租户；config_version、force_apply、items，记录响应数和超时 | 与当前系统配置页面一致；单台APPLY命令不在该页面 |
| OTA 7.16 | HTTP(S)、文件大小、MD5/SHA256、版本及状态；平台跟踪response/status/重新REGISTER | 平台URL校验scheme/host；协议域名白名单由DTU执行，未在平台找到白名单不等于设备一定未校验 |
| RS485第6章 | 协议规定9600/8N1；0x0001控制LED，端口卡号起始寄存器为0x0002+(n−1)×4；0x40～0x44用于地址配置/确认 | 平台保存address/position/节点拓扑；没有固件源码不能核验设备时序/CRC/实际扫描 |

消息族主要代码证据：[MqttTopicRouter.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopicRouter.java#L1)；[MqttProtocolValidator.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolValidator.java#L1)；[MqttMessageProcessor.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java#L1)；[MqttStatusCommandTracker.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttStatusCommandTracker.java#L1)；[MqttBroadcastService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/MqttBroadcastService.java#L1)；[PahoMqttGateway.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/mqtt/PahoMqttGateway.java#L1)。

协议本身也有一句需要按命令分类解释：7.12表格“每条控制指令对应一条响应”不能覆盖7.10四类状态主题查询的明确规则。新接口文档应引用各命令的完成主题，不复制该概括句作为统一约束。

## 7. 前后端类型与Schema对照

| 概念 | 后端/数据库 | 前端 | 判定 |
|---|---|---|---|
| 设备ID | devices.id bigint；device_id varchar(32)；Device对象id/deviceId | RackDevice.id number；deviceId string；展示模型id string和sourceId number | 经toWorkbenchDevice转换，是不同层次ID，不是错误 |
| U位 | devices.start_u/u_height；JSON startU/uHeight | RackDevice.startU/uHeight→视图uStart/uHeight | 转换存在；当前已上架快照使用该形态 |
| 房间 | rooms.floor_id/code/name/room_type/normal_room/wiring_room | 资源API实体camelCase，通用CRUD字段保持snake_case | 双API形态并存，新INTERFACES要按端点声明 |
| 端口 | ports.id内部主键；port_id序号；model_port_id型号位置 | 机柜快照RackPort含snake_case，视图DevicePort转换portId/portName | 不是把ifIndex当编号；已核查转换链 |
| 端口几何 | 原始像素、percent和ratio并存；服务合并模板坐标 | xRatio/yRatio/widthRatio/heightRatio供渲染 | ratio 0～1与percent 0～100不能混用；当前有显式转换 |
| 规划链路 | port_a_id/port_b_id是ports主键；info_point_id可NULL | PortLink同名字段，source MANUAL/STATIC；info_point_id缺null类型 | C23：运行JSON与静态声明不完全一致 |
| 核验 | state/verification_level；PortStatusView使用camelCase | PortLinkState五态；PortStatus对象camelCase | 正常对齐，in_dynamic_link与actual枚举为残留C24 |
| 配置设备/观测接口 | ports.id与nms_switch_ports.id分开；if_index为SNMP索引 | VCT使用devicePortId；兼容请求switchPortId | 有意区分，不能按相同数字猜测ID |
| CAD | Map输出reviewVersion、sourceSheetId等；DB列review_version等 | 页面多用any/Record动态数据并传reviewVersion | 缺少共享DTO验证，不等于已证明字段错误；版本约束已实现 |
| 系统配置 | 专用DTO的@JsonProperty声明snake_case | SystemConfigPage对应snake_case | 正常；通用接口敏感字段问题另见C05 |
| REST分页 | BaseCrudController返回MyBatis-Plus IPage；GenericCrudService返回含records/total/current/size的Map；另有List或聚合Map | PageResponse是前端接口声明；listResource按该类型读取response.data，其他页面按对应响应读取 | 不存在全局统一响应体或自动分页/数组转换；旧API清单“通常分页”不能扩成所有接口 |
| 设备类别 | Schema服务限定4类；当前1U/2U产品限制 | 渲染类型额外router/server/other | C24：视图兼容类型不能作为当前可创建设备的领域枚举 |

转换/类型证据：[rackVisualization.ts:L1](../../../../frontend/src/types/rackVisualization.ts#L1)；[rackWorkbench.ts:L1](../../../../frontend/src/types/rackWorkbench.ts#L1)；[rackWorkbench.ts:L1](../../../../frontend/src/utils/rackWorkbench.ts#L1)；[RackVisualizationService.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/rack/RackVisualizationService.java#L1)；[resource.ts:L1](../../../../frontend/src/types/resource.ts#L1)；[http.ts:L1](../../../../frontend/src/api/http.ts#L1)；[NmsVctController.java:L1](../../../../backend/src/main/java/com/smartpatch/panel/controller/NmsVctController.java#L1)。

## 8. 二进制资料内容核对

### 8.1 附件角色

已读取7个工作簿（3个xlsx、4个xls）和1个DOCX的内容；没有修改或导出它们。只核对文本/表头/需求含义，没有进行打印版式验收。为避免复制样例中的联系人、IP等资料，报告仅保留结构与需求引用。

| 文件 | 已读取范围 | 与当前实现的关系 |
|---|---|---|
| smart-patch-panel功能描述表-v1.xlsx | 软件!A1:E47 | 原需求集合；不能视作当前已实现清单 |
| smart-patch-panel功能描述表-all.xlsx | 软件!A1:E47 | 与v1大部分相同，附加说明有差异；行级核对见8.2 |
| 静态链路信息.xlsx | Sheet1!A1:D3 | 旧四列打包字符串，当前十八列校验不接受，C18 |
| IODemo.xls | point!A1:L25及两个空sheet | 旧12英文列信息点样例，当前中文15列不接受，C19 |
| demo.xls | point!A1:O49及两个空sheet | 旧混合链路15列，非当前信息点或静态模板 |
| 管理单元信息.xls | 管理单元信息!A1:H4、配线架信息!A1:I5 | 参考报表样例；不证明已有对应原样导出；样例统计日期文本自身异常，不能当执行时间证据 |
| 链路信息查询.xls | Sheet1!A1:J13 | 历史展示/报表样例；不能证明精确实际链路能力 |
| CAD-DXF文件交付与系统处理说明（B级）.docx | word/document.xml全部389段（含表格段落） | 自述详细设计阶段V1.0；候选复核发布边界已实现，单位确认和项目符号映射仍有差异C20/C21 |

DOCX段号P1～P389按word/document.xml中所有w:p顺序（含空段与表格）计数，不是页面号。P52为单位确认，P105/P116为符号映射和一符号多点说明。未进行设备端固件或原始施工图附件复测。

### 8.2 功能工作簿逐行覆盖判定

表内状态表示该行整组需求相对当前代码的覆盖，不表示全部需求仍有效，也不是未来排期。PARTIAL表示同一格中有实现和未实现/未取证的混合子项；UNKNOWN不得被自动放进NOW/NEXT。坐标为两个工作簿相同位置；下表主题取all文件原始C列，补充列E也纳入比对。

| 单元格范围 | 需求主题 | 覆盖 | 代码/现状判定 |
|---|---|---|---|
| 软件!C4:E4 | 楼栋管理 | CURRENT | 楼栋CRUD已实现；BuildingController。 |
| 软件!C5:E5 | 楼层界面 | CURRENT | 楼层/房间维护已实现；FloorController/RoomController。 |
| 软件!C6:E6 | 楼层电子地图 | PARTIAL | 楼层图片及复核CAD SVG已实现；真实长度比例与任意SVG直传不能据此成立，见C20。 |
| 软件!C7:E7 | 电子地图-信息点 | PARTIAL | 详情、登记属性和期望链路已有；精确实际链路/无硬件任意跳线关系被当前边界替代。 |
| 软件!C8:E8 | 电子地图-弱电间 | PARTIAL | 机柜高度、U位、端口热区与规划已有；背面实景、任意设备、所有并排场景不属已确认完整能力。 |
| 软件!C9:E9 | 信息管理功能模块 | PARTIAL | 信息点导入/编辑/查询/二维码ZIP已有；不把单个编辑或逐行导入扩大为所有批量修改与打印选项。 |
| 软件!C10:E10 | 模糊查询功能模块 | CURRENT | SearchController及楼栋定位调用已存在。 |
| 软件!C11:E11 | 系统告警模块 | PARTIAL | 告警事实、处置和实时通知已有；每种设备事件及“大图几秒”不能一概认定满足。 |
| 软件!C12:E12 | 帮助文档 | CURRENT | 帮助页有接口规范与操作手册；副本漂移见C01。 |
| 软件!C13:E13 | 信息点使用情况 | PARTIAL | 报表导出/图表已有；筛选准确性存在C22。 |
| 软件!C14:E14 | 配线架端口情况 | PARTIAL | 端口报表已有，但统计范围/状态语义存在C22与配置观测差异。 |
| 软件!C15:E15 | 部门信息点情况 | PARTIAL | 部门信息点汇总及导出已有，日期过滤未实施。 |
| 软件!C16:E16 | 指令信息查询 | PARTIAL | 生产指令查询/导出已有；通用命令边界C03/C07。 |
| 软件!C17:E17 | 端口告警信息查询 | PARTIAL | 告警查询及报表已有；报表过滤限制C22。 |
| 软件!C18:E18 | 资产统计 | PARTIAL | 资产聚合已实现；报表当前种类与工作簿列举的U/点位口径不完全相同。 |
| 软件!C19:E19 | 设备信息表 | PARTIAL | 统一设备台账已有；旧样例报表与现行设备投影不一。 |
| 软件!C20:E20 | 品牌信息表 | CURRENT | DeviceBrandController及系统品牌入口。 |
| 软件!C21:E21 | 设备基本信息表 | CURRENT | 设备型号/品牌关联及配置生命周期。 |
| 软件!C22:E22 | 设备端口管理 | CURRENT | 标准样张、端口识别/确认、比例热区。 |
| 软件!C23:E23 | SNMP功能/LLDP功能 | PARTIAL | SNMP v1/v2c端口/MAC采集已有；不能扩称LLDP/syslog与所有厂商MIB、IP主机发现完整覆盖。 |
| 软件!C24:E24 | 用户管理 | PARTIAL | 固定admin与ADMIN管理已实现；历史分权分域需求没有按原广义范围实现。 |
| 软件!C25:E25 | 交换机测长功能 | PARTIAL | VCT手工/告警触发及SSH真实执行已有；首次通电全点自动测长和地图故障定位未获完整证据。 |
| 软件!C26:E26 | 模式切换 | PARTIAL | 手工规划减少部分导入依赖；泛化大批量初始化与模式切换不是完整当前功能。 |
| 软件!C27:E27 | 安装环境适配 | UNKNOWN | Compose与Windows开发说明不等于Windows7/鸿蒙等全平台生产兼容；原生Windows仍设计。 |
| 软件!C28:E28 | 融合的管理模式 | UNKNOWN | 普通配线架混合管理需求有效范围待确认；当前配线架资产主要由MQTT接入。 |
| 软件!C29:E29 | 实际的链路图显示 | LEGACY | 任意中间设备的精确实际链路不属于当前交换机↔配线架规划核验范围。 |
| 软件!C30:E30 | GPS系统 | LEGACY | 园区GIS/跨楼光缆历史模块已在V8移除；新楼栋DXF不是恢复该范围。 |
| 软件!C31:E31 | 全网链路 | UNKNOWN | 全网链路/逻辑拓扑下载未找到完整当前实现，不能自动作为承诺。 |
| 软件!C32:E32 | 机柜颜色饱和度 | PARTIAL | 机柜设备数/U占用已有；颜色饱和度具体要求不能按统计卡存在判定实现。 |
| 软件!C33:E33 | 私接路由器功能 | PARTIAL | MAC异常/策略告警已有；不能直接等同识别私接路由器设备类型。 |
| 软件!C34:E34 | 多方位展示 | PARTIAL | 楼层信息点与机柜规划两种视图已有；属于期望及证据视图。 |
| 软件!C35:E35 | 交换机端口剩余信息 | PARTIAL | 配置端口及真实MAC可见；无配线架端口的实际走线方向不能由SNMP补造。 |
| 软件!C36:E36 | 软件定义端口 | PARTIAL | 规划核验/MAC变化可发现部分异常；“任何交换机端点变动自动令硬件LED报警”无完整证据。 |
| 软件!C37:E37 | 数据库 | UNKNOWN | 仅当前PostgreSQL Schema与驱动；国产数据库/鸿蒙生态认证未经验证。 |
| 软件!C38:E38 | 大屏展示界面 | PARTIAL | 运营大屏和真实聚合已有；任意模块定制/所有重点设备联动不是完整当前能力。 |
| 软件!C39:E39 | 导出功能 | UNKNOWN | 本轮未找到机柜效果图/安装效果图完整导出链，不能以报表导出代替。 |
| 软件!C40:E40 | 日志推送功能 | PARTIAL | SMTP通知及通知事件记录已有；任意日志/渠道推送没有完整证据。 |
| 软件!C41:E41 | 信息点属性 | PARTIAL | 规划交换机端口与观测VLAN可在相关视图出现；15列信息点导入不含VLAN字段。 |
| 软件!C42:E42 | 定制化模板 | PARTIAL | 型号样张/端口配置已有；不能扩称任意ODF/服务器类别均可创建设备。 |
| 软件!C43:E43 | 软件授权 | UNKNOWN | 软件授权/演示续费没有完整当前代码证据。 |
| 软件!C44:E44 | API功能 | PARTIAL | REST接口存在；无独立版本化第三方API契约，旧清单存在C15。 |
| 软件!C45:E45 | B/S架构 | PARTIAL | B/S架构已实现；C/S或APP封装无当前交付证据。 |
| 软件!C46:E46 | 数据备份 | UNKNOWN | 备份需求文字存在；部署打包不等于数据库/上传文件备份恢复流程已验收。 |
| 软件!C47:E47 | 需要硬件的MIB库 | UNKNOWN | 真实硬件MIB是外部输入；已有Collector/适配器不证明全部厂商MIB覆盖。 |

两份工作簿实际内容不同的单元格：`软件!D6`、`软件!E6`、`软件!D8`、`软件!E8`。差异不构成自动覆盖旧确认决定的授权。

## 9. 文档集合与后续处理依据

第一阶段的196项资料索引继续保留，不在本阶段重复生成。此次按所有业务主题回查当前核心文档、features/regression、相关ADR、历史API/设计/工作簿与实际源代码。历史变更记录是时间点证据，未将其所有已完成字样重新认定为当前能力。

建议第四阶段按下表逐项确定`docs/archive/`候选并保留来源与替代文档链接；目前没有移动或删除文件。新AGENTS默认只引导读取当前核心文档，只有当前文档无法解释设计依据时才查archive。

| 资料层 | 第二阶段结论 | 后续处理建议（尚未执行） |
|---|---|---|
| PROJECT_CORE / README | 当前约束与历史功能混合，存在C01/C09/C13/C14等 | 第三阶段以代码事实分离现状，第四阶段重写其职责范围 |
| DECISIONS / ADR | 多项有效，另有部分Superseded；不能整目录归档 | 保留有效条目与替代关系，避免复制旧正文的失效结论 |
| TASK_BOARD | Done/Verified历史流水，不能用作当前NOW/NEXT或本轮验收 | 第四阶段生成当前任务板，历史依据保留 |
| features / regression | 主要当前功能已可对应源码，仍有局部缺口和未执行验收 | 保留为专题引用，不将回归勾选要求当执行结果 |
| superpowers / 2026-06报告 | 架构经历大量范围收缩；旧API清单还混有后期增补 | 作为archive候选，逐主题标历史；Windows新设计单列Planned |
| MQTT核心协议 / 发布副本 | 主体相同，一处命令表漂移，部分概括语句与分命令规则不同 | 先裁决C02，再确定唯一契约来源及副本维护机制 |
| 功能工作簿 / XLS样例 / CAD说明 | 需求、旧模板、设计说明，不是当前代码基线 | 保留附件证据，明确历史或部分覆盖，不让AGENTS默认读取 |
| CONTRIBUTING / 治理脚本 | 迁移目录过期C12 | 文档与脚本修复是两类工作；本阶段只提出证据 |

## 10. 验证记录与仍未解决的取证边界

- 恢复工作时检查HEAD与git status：源码、迁移和已跟踪旧文档没有新改动；第一阶段盘点和本报告保留。中断前临时提取文件已消失，补充工作只重读必要输入，没有重做业务修改。
- 对两份MQTT文档做逐字diff：仅差APPLY_DTU_CONFIG命令行。已核查当前帮助页实际读取发布副本。
- 工作簿内容/表头已读取，DOCX全文按OOXML正文段落定位；未做Office打印渲染或修改。
- C26用临时Java入口编译并调用现有MqttTopicRouter：单段根返回DTU_STATUS，多段根抛`MQTT topic root topic mismatch: site/panel/C/dtu/D/status`。没有连接Broker。默认`java/javac`入口最初找不到运行时，随后使用现有Surefire报告记录的JDK26路径成功运行；未安装或修改Java。
- 第一阶段测试报告的java.home指向本机JDK26；项目编译目标与CI配置仍为Java17。此前401/136/12测试通过是第一阶段结果，本阶段没有声称重跑全套，也未证明本机JDK17启动验收完成。
- 本报告进行了路径/线号可解析性、附件引用、C01～C28编号完整性、Markdown表格结构及工作区范围检查。
- 尚未启动真实PostgreSQL执行Flyway/SQL，不把静态Schema或事务注解当作实际数据库验收；源码无处理器不等于已测试线上404。
- 未执行浏览器端到端、SMTP、MQTT故障恢复、DTU/配线架固件或交换机SSH/SNMP/VCT现场验收。外部设备责任继续UNKNOWN。
- API/类型对照覆盖当前主要入口和高风险兼容链，未用OpenAPI生成或运行JSON逐字段穷举所有Map返回；未确认的可选字段/第三方设备扩展不能自动写成最终契约。

## 11. 阶段二的待确认结论

本阶段不替用户选择“修代码还是改要求”。进入第三阶段时可以如实写当前行为及已知问题，不需要先把缺口假设为已修复：

1. C03～C08、C11、C12是代码/治理约束缺口，不能只删文档描述来关闭问题。
2. C01/C02的APPLY_DTU_CONFIG意图、旧NMS关系保留定位、CAD单位确认/符号映射要求，保留为未裁决项；不虚构新架构决定。
3. C09唯一性以实际Schema分域描述；历史“全局唯一”作为冲突来源保留，不暗中更改索引。
4. 旧巡检/GIS/模拟链路等有明确退役证据；工作簿中未取证的广泛需求不自动进入现行Planned。
5. 第一阶段SYS-20现细化为“专用入口排除、通用路径可下发”；其余新增约束缺口在本报告记录，第一阶段原快照不回写。

**第二阶段交付至此，等待用户确认。未生成CURRENT_STATE.md，未重写任何核心文档，也未执行archive移动。**
