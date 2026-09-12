# AGENTS.md

## 阅读入口

首次进入先读[PROJECT_CORE](docs/PROJECT_CORE.md)；每项任务读精简的[TASK_BOARD](docs/TASK_BOARD.md)，再按任务选1～2份的相关章节。同一任务已读且未变化的文档不重复读取。

| 任务 | 优先文档 |
|---|---|
| 页面/跨模块/部署 | [ARCHITECTURE](docs/ARCHITECTURE.md)、[INTERFACES](docs/INTERFACES.md) |
| Schema/资产/端口/链路 | [DOMAIN_MODEL](docs/DOMAIN_MODEL.md)、[INTERFACES](docs/INTERFACES.md) |
| MQTT/设备/导入 | [INTERFACES](docs/INTERFACES.md)、[DOMAIN_MODEL](docs/DOMAIN_MODEL.md) |
| 设计边界或冲突 | 在相关文档外按需读[DECISIONS](docs/DECISIONS.md) |

随后读对应源码、测试及必要的专题回归；链接是定位入口，不要求递归展开。不要默认扫描changes、全部ADR或archive中的旧features、plans、superpowers、CURRENT_STATE及审计报告。仅当前说明不足时扩大范围。

## 工作约束

- 中文沟通。先检查工作区、当前实现、调用链/数据流；复杂任务列出计划，完成后报告变化、验证与未解决项。保留用户未提交改动。
- 事实优先：源码/Schema/迁移/接口/配置→测试→有效决定→历史。发现冲突记录证据，不自行猜测最终设计；既定业务边界以DOMAIN_MODEL和DECISIONS为入口。
- 模块存在、任务创建、MQTT发布或测试通过不等于设备执行/部署验收。P01 Windows原生生产部署暂缓，已完成C项不重新排期。
- 先复用已有服务/适配器；Java包com.smartpatch.panel，沿用现有缩进/命名（Java4空格，TS/Vue2空格）。保留接口原有命名风格，不把业务规则移到前端。
- 禁止假设备/假成功、凭缺失观测猜端口或真实跳线、硬编码业务种子、无关重构、静默改协议语义、删除历史依据、提交秘密或本地数据。

## Schema与接口修改

- Schema先读当前唯一基线`final-schema/V1__final_schema.sql`及后续新增版本；已发布基线只追加新版本，不混用历史`db/migration`。变更前/合并前检查版本唯一性并验证约束影响。
- REST变更同步INTERFACES、前后端类型/校验和相关测试；MQTT变更还同步协议源及frontend/public/docs发布副本，明确完成主题、身份和设备兼容影响，不发明字段。
- 新菜单/页面/写按钮验证可见性、后端权限和真实结果；多SQL事务、失败反馈和外部副作用边界必须核查。

## 验证与交付

- Backend相关：在backend执行mvn -q test；Frontend相关：在frontend执行npm test与npm run build（含vue-tsc）；Converter相关：仓库根执行python3 -m unittest discover -s cad-converter -p 'test_*.py'。
- 只改文档时核对事实、链接/锚点、相关文档消费者与git diff --check；不为低影响文字变化新增镜像测试。需要时执行对应业务回归，不把未运行步骤写成通过。
- 按变更更新唯一负责的核心文档、TASK_BOARD及docs/changes记录；有新决定才更新DECISIONS。未来能力只在TASK_BOARD的NEXT或BLOCKED登记，历史不堆入任务板。
- 换Mac/Windows前交付并推送本任务改动，另一端--ff-only同步后再编码；未要求本次提交/推送时不擅自发布，绝不覆盖用户未提交内容。
