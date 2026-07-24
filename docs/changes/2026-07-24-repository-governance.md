# 仓库协作与知识治理

- 日期：2026-07-24
- 状态：已完成
- 负责人：项目协作团队

## 背景

项目由不同人员在不同终端编辑，每次更新同步到 GitHub。原有 README、核心文档、决策摘要和任务板承载了大量内容，但缺少按功能和单次变更拆分的长期结构，也缺少 Issue/PR 模板及自动检查。

## 变更

- 建立 `docs/features/`、`docs/changes/`、`docs/decisions/`、`docs/regression/` 四层资料。
- 增加统一模板、`CONTRIBUTING.md` 和多人/多终端工作流。
- 增加 GitHub Issue、PR 模板与 CI。
- CI 使用 GitHub 官方 Node 24 运行时 action，并以 Node.js 24 验证前端。
- 增加仓库治理脚本，检查必需资料、敏感/临时文件、Flyway 重复版本和协议发布副本。
- README、核心文档、决策摘要和任务板只保留入口与摘要，详细信息通过链接分散维护。

## 验收

- Windows 本地运行治理脚本通过，确认 32 个 Flyway 版本无重复。
- 后端 `mvn test` 199 项通过。
- 前端 `npm.cmd test` 61 项通过，`npm.cmd run build` 成功。
- [GitHub Actions 首次运行](https://github.com/ttonghao-thao/thao/actions/runs/30074512122)通过：仓库治理、后端测试、前端测试和构建全部成功。
- 新参与者可从 README 在五分钟内找到功能现状、历史变化、决定、回归和提交流程。
