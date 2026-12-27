# DOC-03 项目架构治理与上下文收敛

基线为 fix/spp-v3 的 14a649a。范围限文档及协作规则，保留已有工作区内容，产品改造另立任务。

## 计划与验收

1. 从导航、路由跟到组件、权限及接口，逐入口列出详情现状、取舍和验收场景，区分展示、编辑、确认和无详情页面。
2. 从部署、迁移和服务核对现行架构，整理模块入口及规则归属。按证据强度、风险、整改条件登记差异。
3. 缩短恢复入口，保全历史及未验项。核验索引、相对链接、关键契约、测试证据和交付差异。

## 审核结论

三阶段文档交付完成。未修改运行逻辑、接口、数据库、CI 或部署脚本。无新增架构决定，不另建 ADR。下表记录本次对照结果，长期规则从[模块索引](../MODULE_INDEX.md)进入。

| 业务链 | 核对依据与结论 | 仍需验收 |
|---|---|---|
| 运行与安全 | [主栈](../../docker-compose.yml)、[应用配置](../../backend/src/main/resources/application.yml)、[构建依赖](../../backend/pom.xml)与[前端依赖](../../frontend/package.json)对应 Vue 3、Java 17 / Spring Boot 3.3.5 单体、PostgreSQL、Redis 和独立转换器。MenuAccess、路由、V37 的 16 个授权键一致。18 个菜单中用户管理专属 admin，GIS 继承 CAD | V37 旧账号扩权复核、云端镜像与备份恢复 |
| 资产与链路 | 台账安装、控制归属、规划、实测和网络推断分层。规划提交后异步核验，采集失败不撤销规划。Excel 逐行提交，CAD 按发布事务生效。见[数据流](../ARCHITECTURE.md#数据流与事务) | 实物样张、跨柜、实际跳线和 VCT |
| MQTT 与控制 | f4dfd46 切换 v3。核对协议、收件箱处理器和 DtuConfigTaskController / Service。面板 RESPONSE 与周期 STATUS 同主题不同语义，广播完成按回包判断，旧重试路由仍在 | 新鲜报文、缺报恢复、映射应用与固件升级 |
| CAD 与 GIS | bb485ec 引入 V39，6f249f4 追加 V40，14a649a 沿用 V40。核对 CadImportService 删除过滤、发布契约和 [CAD-18 验收](2026-12-27-cad18.md)。识别任务逻辑删除不删除发布资产。园区版与楼层版独立 | 现场 51 点历史任务、目标转换器限额、光缆端接 |
| 详情与服务 | [详情优化任务](../详情优化任务.md)覆盖 4 组、18 个入口及子菜单、深链、扫码。核对 41 个导航标签和 34 个路由页面文件。工单动作和日志、报表结果与下钻、通知投递分别处理 | 方案待评审，现有测试不代表改版已验收 |

## 已处理的差异

| 位置与原因 | 影响及处理 |
|---|---|
| ARCHITECTURE 运行表残留旧 Compose 说法，部署章节已拆分 | 高。按主栈五服务和独立 [Broker](../../mosquitto/compose.yml) 修正。部署手册前置分支核对，并明确 V5→V8 是历史区间 |
| DOMAIN_MODEL 缺 V40 变更摘要，CAD-18 已引用该版本 | 中。补充 deleted_at 的范围，链接到现有 CAD 接口，保留历史 SQL |
| FRONTEND_UI 沿用仅注册位置和旧运维角色，DECISIONS 已有 DTU-35、AUTH-01 | 高。对照 MqttMessageProcessor、DtuPortTable 和 V37，更新位置、缺值和删除条件，标注 DTU-31/32 部分替代 |
| 架构文档把定向重试关闭简写成无接口 | 中。按 [任务契约](../INTERFACES.md#dtu-config-tasks)明确路由保留、业务拒绝。不可达预览单列技术债 |
| GIS-02 历史三入口与 CAD-17 后的导航不同 | 中。保留原验证，增加后继说明。侧栏及授权大屏可进入，CAD 页快捷入口已移除 |
| 旧检查点混放历史验收及待办，CI-01 把分支 push 当作通用触发 | 高。历史移出恢复摘要，保留散落待办、重号区分和现场阻塞。按 CI 过滤条件更正预期 |

[技术债与验收风险](../TECH_DEBT.md)区分已确认、疑似及待验证。先处理发布分支和权限复核，再验证实机与恢复，之后按场景处理展示重复和历史残留。代码集中度本身不能证明逻辑冲突。

## 知识交接与变更清单

- L1 更新 [AGENTS](../../AGENTS.md)、[README](../../README.md)、[PROJECT_CORE](../PROJECT_CORE.md)、[TASK_BOARD](../TASK_BOARD.md)。恢复摘要由多轮记录收敛为四条。新增 MODULE_INDEX，按行取用。
- L2 复用 ARCHITECTURE、DOMAIN_MODEL、INTERFACES、DECISIONS、FRONTEND_UI、CONFIGURATION、DEPLOYMENT。按上表改动有差异的文档。业务规则和状态并入既有领域索引，当前状态归台账，未另建同义副本。新增 TECH_DEBT 及详情设计。
- L3 将旧检查点、近期流水和 MON-01 阶段证据合并到[历史快照](../archive/checkpoints-2026-12-27.md)，核验原文及链接。补充 GIS-02 后继说明，更新 archive 与 changes 两个目录索引。保留原始需求、协议、测试及 ADR。
- 恢复演练可按 DTU-35 → 模块索引 MQTT 行 → DOMAIN_MODEL → MqttMessageProcessor → MonitoringPostgresTest 查位置；按 CAD-18 → CAD 行 → INTERFACES → CadImportService → CadUploadPostgresTest 查逐层发布。旧过程只在追溯时加载。

## 验证边界

- 本轮 npm test 35 个文件、214 项通过。Playwright 在本地 Vite 使用受控接口，dtu-cascade、switch-port-details、menu-access、device-panel-ports、link-health 三视口合计 51 项通过。Vite 出现 WebSocket 代理 ECONNREFUSED，未启动真实后端，不能据此确认实时链路。
- 复核已有 Surefire 报告，检查脚本按 782 下限通过，131 套件、782 项，零失败、错误、跳过。未重跑 Maven、前端生产构建、转换器或数据库迁移。此前执行证据见 [CAD-18](2026-12-27-cad18.md#m5-本地验收)。
- 本机无 pwsh，以本地独立检查核对治理脚本要求的文件、跟踪文件名、V1～V40 连续唯一及 MQTT v3 源与发布副本。另查导航覆盖、归档保全、核心文档相对链接与锚点、暂存差异。未验证外站链接或逐个历史文件。
- 未查询远端 CI，未部署或操作设备。交付 SHA 以 Git 为准。当前分支直接 push 不在工作流触发范围。
