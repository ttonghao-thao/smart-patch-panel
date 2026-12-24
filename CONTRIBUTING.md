# 参与开发

本项目由多人在 Windows、Mac 和不同终端协作维护。GitHub 是唯一共享事实源；聊天记录、本地数据库、`.env` 和未推送提交都不属于项目交付。

## 开始工作

1. 按 `AGENTS.md` 选择当前任务需要的文档章节；不额外要求通读协议、DECISIONS、features或历史记录。同一任务中未变化的已读内容不重复加载。
2. 确认任务分支、上游与工作区状态。在工作区干净且目标已核实时同步：

   ```bash
   git status --short --branch
   git fetch origin
   git branch -vv
   git pull --ff-only
   ```

3. 在 GitHub Issue 中记录需求、验收标准和影响模块。多人并行时必须一项需求一个分支，建议命名为 `feature/<issue>-<topic>`、`fix/<issue>-<topic>` 或 `docs/<issue>-<topic>`。
4. 只有明确确认“同一时间仅一台终端修改主线”时才允许直接修改 `main`。任意两人或两台终端并行时必须通过分支和 Pull Request 合并。

## 资料更新规则

每个 Pull Request 根据影响更新以下资料：

| 变化 | 必须更新 |
| --- | --- |
| 用户可见功能、业务规则、菜单或接口 | 更新唯一负责的核心文档；操作步骤更新现有用户手册，必要回归更新对应清单，不新增平行的当前事实源 |
| 每次需求、修复或重构 | `docs/changes/YYYY-MM-DD-主题.md` |
| 长期架构、数据模型或协作决定 | `docs/decisions/ADR-NNN-主题.md`，并更新 `docs/DECISIONS.md` 摘要 |
| 高风险或反复修改点 | `docs/regression/` 对应回归清单 |
| MQTT Topic、字段、状态机或 DTU 行为 | `docs/线架系统功能需求与MQTT协议设计v3.md` 和发布副本；DTU↔配线架 MODBUS-RTU 协议变化另改 `docs/线架系统功能需求与MQTT协议设计.md` |
| 环境变量或运行方式 | 样例 `.env.example`、[运行配置契约](docs/INTERFACES.md#config)或[部署步骤](docs/DEPLOYMENT.md)，按影响范围更新 |
| 数据库结构 | 在`backend/src/main/resources/db/final-schema`新增Flyway migration，禁止修改已发布migration；`db/migration`仅为历史参考 |

[TASK_BOARD](docs/TASK_BOARD.md)维护唯一任务编号、需求来源、状态、依赖、待办与验证证据，并记录可恢复的 Git 基线。详细历史证据写入 changes 或 archive，当前设计落在对应核心文件。

## 数据库迁移协作

- 迁移链及版本以 [DOMAIN_MODEL](docs/DOMAIN_MODEL.md#schema) 和运行目录为准。新增迁移前核对目标分支的最高版本。
- 创建迁移后立即在 Issue 或 PR 中声明版本号。
- 合并前再次同步主线并运行 `scripts/check-repository-governance.ps1`，重复版本必须在合并前改号。
- 已进入共享主线或部署环境的 migration 只允许追加修复，不允许重写。

## 提交与 Pull Request

提交消息使用简短的“类型: 结果”格式，例如：

```text
feat: 支持房间多信息点标记
fix: 修复代理环境端口识别失败
docs: 建立多人协作记录体系
```

一个提交只处理一个可说明的目的。不要提交 `.env`、密钥、构建产物、Office 临时文件或本地运行数据。

Pull Request 必须说明：

- 需求背景和最终行为；
- 关键实现与风险；
- 权限校验和真实操作结果（涉及菜单、页面或写按钮时）；
- 数据库 migration；
- 测试、构建和人工回归结果；
- 更新的功能、变更、ADR 和回归文档。

## 完成与交接

自动化命令集中在 [GitHub CI](.github/workflows/ci.yml)。交付前核对与改动匹配的检查结果，部署后按[云端验收](docs/DEPLOYMENT.md#云端验收)核对运行链路和实际响应。

准备切换人员或终端前核对工作区及差异，获得本次发布授权后再推送：

```bash
git diff --check
git status --short
git push origin <当前分支>
```

获得发布授权后确认预期改动已上远端。接手者先读 [恢复检查点](docs/TASK_BOARD.md#恢复检查点) 并核对工作区，再对当前目标分支执行 fast-forward 同步。仅本地的补丁需交接方另行提供。
