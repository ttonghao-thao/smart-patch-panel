# MR-01 多机柜实施与验收

基线 fix/cad-recognition-audit 58bebe0429811616d470ed1b1cc2ff3ec04ab8ff 与本地 origin 引用一致。三份用户设计附件保留。计划依次完成 M0 审计、M1 域、M2 规划与生命周期、M3 画布与级联、M4 关联页面及导入导出、M5 回归和治理。MR-02 P1 交换机互联独立待办。

V1–V31 中机柜无客户键，账号为全局角色。设备 MQTT customer_id 与 nms_customers.customer_code 是可用客户证据。V18 panel_asset_ownership 保留离线资产，V21 直连和活动交换机端唯一索引可复用。全仓检索 rack_id、planned_port_links、link_endpoints、requireRackDtu、SYNC_ALL_MAPPING，识别以下风险。

- PortTopologyService、PortLinkStatusService、RackController、核验 Worker、NmsMappingSyncService 依赖单柜。RackEventPublisher 已支持提交后广播。SNMP 及 MAC 以配置端口关联，保留采集路径。
- DeviceController 两种更新、卸载和离线删除，机柜及上级空间清理可能级联丢规划。V1 锚点及端口 FK 均级联。导入已解析双柜但显式拒绝异柜。
- RackPage 现有单份 store，不能直接多实例共享选中端口。复用 RackCanvas 与现有规划、监控接口。验证需隔离 SQL、SPP、RFID、CAD、页面，远端 CI 用户离线确认。


## M0

已核对基线、权限、V31 与调用链。下一步 M1 追加管理域迁移并验证离线及默认规则。

## M1

V32 与域读写、审计、删除保护已实现。临时库验证离线三来源、多域待指定及显式默认，下一步 M2 双端规划与移动。

## M2

V33 双端规划、核验与 RFID 范围、移动锚点及删除保护已接入。MultiRackPostgresTest 5 项通过，原 640 项仅版本断言失败，修正后 BasicDataPostgresTest 通过。下一步 M3 画布与规划。

## M3

三视图与范围抽屉接入，构建及 172 项单测通过，三视口机柜 Playwright 21 项通过（受控接口，含跨柜中心误差小于 2px）。下一步 M4 跨页与 Excel。

## M4

双端位置、实控及默认域接入设备、端口、大屏、拓扑、交换机及链路健康，Excel 支持 18/20 列与规划导出。换新独立测试库后 646 项零失败零跳过。下一步 M5 隔离容器与真实 REST 联调。

## M5 复核

后端 649、前端 172、三视口机柜 21 项通过。隔离容器 REST、WebSocket、旧新 Excel 和移柜已验。扩展回归 18 项通过，3 个链路诊断用例因重试按钮匹配歧义待修复，再汇总 T01–T17。

## M5

2026-12-21 本地实现及隔离验收完成。V32–V33，后端 649 项、前端 172 项、Playwright 42 项通过。交付分支为 fix/cad-recognition-audit，CI 由用户离线确认。下一步按明细完成生产等效副本、目标环境及真实设备验收，MR-02 独立待办。

### 验收范围与恢复入口

2026-12-21 复核本地 HEAD 与 git ls-remote 的 fix/cad-recognition-audit 均为 58bebe0429811616d470ed1b1cc2ff3ec04ab8ff。这是改动前的基线。交付提交可用 `git log -1 --grep=MR-01 --format=%H` 在交付分支定位。变更包含 V32、V33、RackDomainController、RackDeletionGuard、RackConflictException、MultiRackPostgresTest、三个新 Vue 组件和 rackDomains.ts。三份设计输入随提交保留，设计文档开头四处 Markdown 硬换行改用反斜杠，内容和渲染不变。

实现边界见 [领域模型](../DOMAIN_MODEL.md#多机柜归属与规划)、[架构](../ARCHITECTURE.md#多机柜读写路径)、[接口](../INTERFACES.md#多机柜-rest)、[页面](../FRONTEND_UI.md#机柜三视图)、[决策](../DECISIONS.md#mr-01-多机柜边界)。无新 MQTT 命令，无新增生产种子。全局角色权限和客户冲突校验沿用现有模型，未引入逐柜 ACL。域查询按需分页，原有单柜调用仍可省略版本。汇总列表按请求机柜顺序第一次出现返回完整规划。

### 本地证据

- 独立 PostgreSQL 16 临时库分别运行 SQL、SPP、RFID、CAD。backend 下 `mvn -B clean test` 后 `python3 ../scripts/check-backend-tests.py --minimum 649`。125 套，649 项，失败、错误、跳过均为 0。新增 MultiRackPostgresTest 8 项及 Excel 单测 1 项，CI 同步提升下限。另执行 Maven 打包。
- frontend 下 `npm run build` 通过 vue-tsc 及 Vite，保留依赖注释与大包警告。`npm test` 共 27 个文件，172 项通过。受控接口 Playwright 在 1920×1080、1440×900、1366×768 三视口执行。rack-visualization 排除仅用于采集改造前截图的 captures the original，共 21 项通过。asset-ownership、dtu-cascade、port-realtime-refresh 共 18 项通过。link-health 最后单独复测 3 项通过。最终按唯一用例和视口合计 42 项。
- 专属 Lima Linux ARM64 虚拟机中分开启动 Docker PostgreSQL 18、Redis、OpenJDK 21 后端及 Nginx 静态前端。使用本地打包的临时基础镜像、空库及隔离验收数据，未运行目标生产 Compose 镜像。独立 MQTT 地址无 Broker，禁用 SNMP 采集，不连接现场。实际 REST、认证 WebSocket 与 Chromium 无接口替换。前端最后一处诊断失败提示另经 Vite 三视口复测。
- 本机证据保存在忽略目录 build/multi，含 backend.log、rack-pw.log、related-pw.log、rest.log、excel.log、events.log、interaction.log、mixed.log、history.log、views.log、三种宽度的 single、multi、cascade 截图及 planning.png。跨机恢复以本记录和仓库测试为准。宿主无 pwsh，按治理脚本逐项等效检查 14 份必需记录、跟踪文件禁项、33 个迁移版本、MQTT 源与发布副本、文档链接和空白。未运行原生 PowerShell 作业。

### P0 核对

| 编号 | 结果 | 证据与限制 |
|---|---|---|
| T01 | 本地通过 | 单柜正背面、上架、选端、拖动、核验台账和卸载测试通过。旧同柜 Excel 可提交。 |
| T02 | 软件通过，现场待验 | 实控 QA01 在 A，面板 5 在 B。规划及端口可从两柜读取，真实心跳待验。 |
| T03 | 软件通过，现场待验 | 将 A 的面板 3 移到 B。A 仅 HOST，B 实控 2 台，移回后恢复。未推断未知位置。 |
| T04 | 软件通过，现场待验 | C 仅交换机，人工关联后创建直连信息点，状态 DIRECT，查询无实控面板。持续采集待现场。 |
| T05 | 本地通过 | 同柜混合实控 QA01 与 QA02，默认待指定，已有业务仍指向 QA01。单一默认、解除人工保留自动、离线归属及跨楼批量回滚通过。 |
| T06 | 本地通过 | SW-A 端口 201 到 B 面板端口 401，ID 1，锚点 1，跨楼层同楼栋。拓扑一条跨柜和一条直连。批读顺序 B、A、C 时各返回 1、0、1 条规划。 |
| T07 | 本地通过 | 远端 PATCH 可移入同柜并移回。过期修改、删除、移动均 409。实测 WebSocket 链路 10 创建通知 A/B，交换机端移到 C 通知 A/B/C，删除通知 B/C，D 无事件。 |
| T08 | 本地通过 | 两个并发事务争抢同一对端口仅一次提交。真实 HTTP 从 A 与 C 并发抢信息点 3，分别 400、200，成功项可清理。 |
| T09 | 本地通过 | 跨楼规划 400、人工域跨楼 409，客户冲突拒绝。VIEWER 读 200、写域及删规划 403。协同快照无 snmpCommunity。 |
| T10 | 本地通过 | 卸载和删除受保护返回 409 并列出 ID。交换机 A→D→A 和面板 B→D→B 保留链路 1，锚点跟随交换机，版本变化。 |
| T11 | 软件通过，现场待验 | 离线控制器保留成员和默认，真实页面显示上级不可达。实机断电、重连及同期交换机状态待验。 |
| T12 | 软件通过，现场待验 | 复用 53 项 MonitoringPostgresTest 及三视口级联用例，检查未知、缺报与故障定位，真实跨柜断链和恢复待验。 |
| T13 | 软件通过，现场待验 | 预览 A/B 各 1 端口，写 1、清 1、外柜 1。仅人工柜不可发起，客户冲突阻断。单条与全量沿用既有受控测试，未向实机下发或认定收到设备回包。 |
| T14 | 本地通过 | 18 列同柜和 20 列跨柜各一行真实导入成功。错柜编号拒绝，退役后可再次导入并保留旧记录。逐行事务保留原合同。 |
| T15 | 本地通过 | 三视图三视口真实加载，含只读。真实热区 202→402 创建 ID 9，返回 200，画布出现两条跨柜线，从 B 删除 200。自动化跨柜线端点误差小于 2 CSS px，含缩放、背面、异常保留与写入保护。 |
| T16 | 本地通过 | 单一跨柜规划统计一次。隔离库写入一条事发快照后移柜，历史仍为 B，新读模型为 D，版本不同，历史记录一条。真实现场告警仍需复核。 |
| T17 | 空库及构造升级通过，生产等效待验 | V1–V33 空库通过。V31 历史夹具升级前后逐行对比 devices、ports 各 2 行，planned_port_links、planned_link_verifications、nms_patch_panel_ports、dtu_port_states、dtu_controllers、dtu_panels、nms_switches 各 1 行，ID、UID 和值均一致。故意移除交换机位置令迁移报告 ID 1，事务回滚后无新增表或记录变化。成功后锚点 FK 为 RESTRICT。无生产等效副本。 |

### 整改和准入

实际联调发现默认 409 隐藏业务原因、跨柜映射轮询使用当前柜、初始缩放下端口两行遮挡、退役静态编号重复、单柜双击定位与链路选中互扰。分别通过受控异常、固定命令所属柜、热区与初始缩放调整、历史保留并新编号、仅联动跨柜选择修复。链路诊断恢复操作名称且保留具体安全原因，测试按按钮角色定位重试，三个视口通过。

现场准入仍需按[部署文档](../DEPLOYMENT.md#mr-01-升级与回退)完成生产等效副本、现网预检、备份恢复、目标环境和真实 DTU/RS-485、RFID 回包及交换机 SNMP、Trap、MAC、VCT 验证。由用户离线确认交付 SHA 的五项 CI。MR-02 的交换机互联端口互斥及无 RFID 副作用是独立 T18，未纳入此次交付。
