# AGENTS.md

## 阅读入口

每个新会话先读本页、[PROJECT_CORE](docs/PROJECT_CORE.md) 与 [恢复检查点](docs/TASK_BOARD.md#恢复检查点)。按任务编号读所属小节，再查下表相关章节、源码、测试和有效决定。同一任务跳过未变材料，历史资料按需检索。

| 任务 | 优先文档 |
|---|---|
| 页面 | [FRONTEND_UI](docs/FRONTEND_UI.md)、[ARCHITECTURE](docs/ARCHITECTURE.md) |
| 跨模块 | [ARCHITECTURE](docs/ARCHITECTURE.md)、[INTERFACES](docs/INTERFACES.md) |
| 部署 | [DEPLOYMENT](docs/DEPLOYMENT.md)、[运行配置](docs/INTERFACES.md#config) |
| Schema、资产、端口和链路 | [DOMAIN_MODEL](docs/DOMAIN_MODEL.md)、[INTERFACES](docs/INTERFACES.md) |
| MQTT、设备和导入 | [INTERFACES](docs/INTERFACES.md)、[DOMAIN_MODEL](docs/DOMAIN_MODEL.md)、[v3 适配方案](docs/SPP-mqtt-v3-design.md) |
| 设计冲突、重复问题 | [DECISIONS](docs/DECISIONS.md)、[LESSONS_LEARNED](docs/LESSONS_LEARNED.md) |

## 工作约束

- 中文沟通。先核对工作区、实现和调用链，保留用户改动。复杂任务列里程碑，逐项验证并同步文档。
- 用源码、Schema、接口及配置确认实现，测试确认已验证范围，有效决定确认设计要求。发现偏差时保留两侧证据和处理任务。
- 复用已有逻辑与适配器，业务规则留在后端。沿用命名与缩进，Java 包为 `com.smartpatch.panel`（4 空格），TS/Vue 用 2 空格。
- 禁止虚构设备或成功结果、补猜端口或实际跳线、硬编码业务种子、无关重构、静默改协议及提交密钥或本地数据。

## Schema与接口修改

- Schema 读取 `final-schema/V1__final_schema.sql` 及后续版本。发布后只追加版本，`db/migration` 供追溯。变更前及合并前核对版本与约束。
- REST 变更同步 INTERFACES、类型、校验及测试。MQTT 还需同步协议源和发布副本，核对完成主题、身份和设备兼容。
- 交换机 SNMP、SSH、MAC 扫描和 VCT 的失败反馈说明确认的阶段和原因。请求失败通过安全的 REST `message` 展示，异步任务在失败目标或任务详情保留原因。无设备回包时说明实际观测和排查方向，禁止展示凭据、原始异常和堆栈。
- 新页面或写操作验证可见性、后端权限、失败反馈和实际结果。核对事务和外部副作用边界。

## 验证与交付

- 完整 CI 验收以交付分支同一提交 SHA 的远端结果为准。仓库治理、后端、前端、容器部署与大屏浏览器、CAD 转换器五项作业必须全部成功。每次提交推送后由用户离线确认 GitHub CI，代理默认只核对远端分支和提交 SHA，不在线查询或等待 CI。保留本地测试及 Maven、Surefire 实际计数核验。
- 后端全量运行 `mvn -B clean test`，当前基线 740 项，新增用例全部纳入，必须零失败、零错误、零跳过。使用 [报告检查脚本](scripts/check-backend-tests.py) 校验总数、各测试类报告与 PostgreSQL 集成用例下限。新增测试沿用 `*Test.java`，同步提高 CI 基线。若确需合并或移除测试，应说明覆盖变化并复核基线，禁止为通过 CI 而过滤、禁用或放宽检查。
- SQL 迁移检查、SPP、RFID 与 CAD 测试各用独立的临时 PostgreSQL 库。按 [CI 配置](.github/workflows/ci.yml) 启用全部条件测试，禁止连接生产库。缺少环境时明确标记未全量验证。

- [GitHub CI](.github/workflows/ci.yml) 定义后端、前端、转换器及空库容器启动检查，运行状态见 [CI-01](docs/TASK_BOARD.md#platform)。交付运行验收在目标云端容器部署后进行。分别报告自动化、现场结果与待验项，设备任务的完成以真实响应为据。
- 文档变更核对事实、链接、消费者和 `git diff --check`。业务变更按影响核查[回归清单](docs/regression/README.md)。
- 每次任务完成或阶段中断更新编号状态与恢复检查点。设计改动按 [文档分工](docs/PROJECT_CORE.md#文档分工) 更新；决定、复发问题和详细验收分别写入 DECISIONS、LESSONS_LEARNED、changes。每 3～5 项较大任务做增量治理；生产升级后校准版本与现场验收。
- P01 Windows 原生生产部署继续暂缓，已完成 C 项保留历史。切换 Mac/Windows 前提交推送，另一端 `--ff-only` 同步。发布须有本次授权。
