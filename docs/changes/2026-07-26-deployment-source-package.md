# 服务器源码部署包

- 日期：2026-07-26
- Issue：未关联
- Pull Request：未关联
- 状态：已完成

## 背景与问题

直接压缩整个本地仓库会把 `.git`、`frontend/node_modules`、项目内 `.m2`、构建产物和本地运行数据一起上传。当前 Git 跟踪文件约为数 MiB，但开发目录会因此膨胀到数百 MiB，还可能误带真实 `.env`。

## 最终行为

- 新增 `scripts/package-deployment.sh`，只从当前已提交的 `HEAD` 生成服务器源码部署 ZIP。
- 工作区不干净、输出文件已存在或 Git 误跟踪依赖、缓存、运行数据及真实环境文件时拒绝打包。
- ZIP 使用固定 `smart-patch-panel/` 根目录，包含 `.deployment-commit`，并在完成后输出 commit、体积和 SHA256。
- `scripts/build-and-redeploy.sh` 在服务器归档不含 `.git` 时读取 `.deployment-commit`，保留可追踪的构建版本。
- README 明确源码 ZIP、服务器 `.env` 和离线 Docker 镜像归档的不同用途。

## 反复修改点与原因

不删除本地 `node_modules`、`.m2` 或构建产物，因为问题发生在上传包的选择范围，而不是本地开发目录本身。部署包使用 Git 白名单语义，避免维护容易遗漏的新目录排除列表。

## 影响范围

- `scripts/package-deployment.sh`
- `scripts/build-and-redeploy.sh`
- README 部署流程

## 数据库与兼容性

不涉及数据库变更。部署 ZIP 不包含 `.git`，现有 Docker Compose、前后端 Dockerfile 和服务器持久化目录保持不变。

## 权限和操作结果

不涉及页面、角色或后端接口权限。脚本只读取 Git 提交并创建指定 ZIP，不删除本地依赖、缓存或业务数据。

## 自动测试与人工验收

- 执行 Bash 语法检查。
- 验证脏工作区会被拒绝。
- 在临时干净仓库中生成 ZIP，核对归档根目录、`.deployment-commit`、禁止目录、真实 `.env`、文件大小和 SHA256。
- 执行 `git diff --check`。

## 风险、回滚和后续事项

部署包只包含已提交内容，因此打包前必须提交全部预期修改。若服务器完全离线，仍需使用 Docker 镜像导出脚本准备镜像归档。
