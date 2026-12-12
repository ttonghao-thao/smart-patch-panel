# 云端容器部署

## 首次部署

在云端 Linux 主机执行。需要 Git、Bash、Python 3 和 Docker Compose 2.20 或更新版本。

```bash
git clone --branch main https://github.com/ttonghao-thao/smart-patch-panel.git
cd smart-patch-panel
test -e .env || cp .env.example .env
chmod 600 .env
python3 -c 'import secrets; print(secrets.token_hex(32))'
${EDITOR:-vi} .env
./scripts/build-and-redeploy.sh
```

将随机值填入 `JWT_SECRET`，设置单独的 `POSTGRES_PASSWORD` 和至少 8 字符的 `APP_BOOTSTRAP_ADMIN_PASSWORD`。新库创建 `admin`，默认首次登录必须改密。将浏览器访问的完整 Origin（协议、域名及非默认端口）加入 `APP_CORS_ALLOWED_ORIGINS`。配置键见 [.env.example](../.env.example) 和[运行配置契约](INTERFACES.md#config)。

从云端实际域名或宿主 `NGINX_HTTP_PORT`（默认 `8088`）访问。只在受控网络中暴露匿名的内置 Mosquitto。使用外部 Broker 时清空 `COMPOSE_PROFILES`，填写对应的 `APP_MQTT_BROKER_URI` 与凭据。Broker 已经随旧部署启动时，是否停止它取决于现有 DTU 接入与迁移安排。

## 现有部署更新

```bash
git status --short --branch
git branch -vv
git pull --ff-only
./scripts/build-and-redeploy.sh
```

先确认当前分支及其跟踪分支是本次获准部署的版本，再更新。首次部署示例使用 `main`；分支预验收应选择获准的分支。沿用当前 Compose 项目、`.env` 和宿主持久化目录。脚本接受位置参数指定环境文件，例如 `./scripts/build-and-redeploy.sh /etc/smart-patch-panel/.env`。同名 shell 环境变量优先于文件中的值。

- 沿用已部署的数据库口令和 JWT 密钥。历史 Compose 自带默认值的部署须先落实自己的配置。已初始化 PostgreSQL 的登录口令由数据库角色决定，改 `.env` 不会改库内口令。切换 JWT 密钥后需要重新登录。
- PostgreSQL、Redis 和 Backend 的宿主端口默认仅绑定 `127.0.0.1`。确有远程客户端时，在 `.env` 设置相应的 `*_BIND_ADDRESS` 并配置访问范围。Nginx 继续作为浏览器入口。
- 镜像构建成功后才启动更新。脚本等待 Compose 状态，从 Nginx 核对 `/api/health` 与 `/build-info.json` 的版本。失败时查看 `docker compose --env-file .env ps -a` 和对应服务日志，保留数据库、上传文件及日志目录。
- 启动前需要预建宿主目录时，可执行 `./scripts/prepare-host-volumes.sh [环境文件]`。它只创建配置所需目录。已有挂载若无法访问，按该服务运行用户修正具体目录的归属和可写权限。

## 云端验收

脚本返回成功后，用实际域名替换示例地址。核对两个端点的 `buildVersion` 一致，且健康状态为 `UP`，再打开登录页面。

```bash
APP_URL=https://spp.example.com
curl --fail --silent --show-error "$APP_URL/api/health"
curl --fail --silent --show-error "$APP_URL/build-info.json"
```

随后按变更范围核对角色操作、WebSocket/SSE、CAD 文件读写及设备链路。Broker 登录、上报、设备动作与备份恢复按各自的现场步骤记录结果。[浏览器回归](FRONTEND_UI.md#浏览器验证) · [设备与业务回归](regression/README.md)

## 生产基线只读取证

生产版本及验收状态写入 [恢复检查点](TASK_BOARD.md#恢复检查点)。有已授权入口时在同一时间窗口核对：

| 证据 | 只读来源 |
|---|---|
| 应用提交 | Nginx 后的两个版本端点与部署 checkout 或源码包 `.deployment-commit`；登记是否存在配置覆盖或混合版本 |
| 镜像、运行状态 | `docker compose --env-file .env ps -a`；对 Backend、Frontend、CAD 等实际容器用定向 `docker inspect --format` 取镜像 ID/标签、状态及健康状态 |
| 数据库版本 | 用既有数据库只读通道查询 `flyway_schema_history`，核对成功版本、脚本及校验值，与对应提交的 [运行迁移链](DOMAIN_MODEL.md#schema) 比较 |
| 关键配置 | 记录目标 Compose 项目、已批准的配置发布版本或脱敏摘要，以及 Broker 来源、CAD 配额和持久化路径核验结论；日志归档按访问权限管理 |

无对应证据的字段记为未知。提交中仅保留版本、状态及脱敏结论。生产升级后重新校准，现场业务验收单独登记。

## 源码包和离线镜像

- 联网构建的服务器也可用 `./scripts/package-deployment.sh` 从干净 Git 提交生成源码 ZIP。解压到目标目录，单独准备 `.env` 后使用同一部署入口。部署版本取自包内 `.deployment-commit`。
- 离线服务器使用 `./scripts/export-business-images.sh [环境文件] [输出]` 导出 Backend、Frontend 和 CAD converter。另备 Compose 所需的 PostgreSQL、Redis 和启用时的 Mosquitto 镜像。目标主机 `docker load -i <归档>` 后运行 `docker compose --env-file .env up --no-build --pull never --wait --wait-timeout 300`，再按云端验收步骤核对版本与入口。

## 基础资料与 DTU 配置升级

升级前备份 PostgreSQL 和共享上传目录，并在隔离实例复现备份恢复。使用同一版本更新 Backend 与 Frontend，Flyway 在已有 V5 基础上执行 V6–V8。确认各表的设备、型号、端口、链路与 CAD 数据数量及关键身份与备份一致。对历史未识别编码核对实际接口和用途后再修改。下发中的任务等待回包或超时，现场按任务与设备级回包验收。

需要回退时，使用旧版本服务与对应数据库及上传目录备份恢复到隔离实例，先核对资源和 MQTT 订阅再切换入口。升级后已执行的设备配置须以原始命令和回包对账。 [验证记录](changes/2026-12-09-basic-data-system-config.md)

## Schema 与 SPP 运维升级

选择已核准的应用版本及其 [运行迁移链](DOMAIN_MODEL.md#schema)，同链已部署库只追加尚未执行的版本。升级前对数据库和上传目录做同点备份并先在隔离副本验证。V9 保存扫描逐台状态及采集事实，V10 对齐 OPERATOR 与 VIEWER 角色。核对旧扫描和 VCT 记录、登录权限、既有 DTU 下发及新任务恢复。回退到 V8 应用需配套相应备份；保留升级后新增的任务和账号变更以便对账。 [SPP 升级证据](changes/2026-12-09-spp-network-operations.md#验收证据) · [现场门槛](TASK_BOARD.md#platform)

## CAD V2 升级

升级前完成运行中的 CAD 任务，按现有备份步骤同时保留数据库和共享上传目录。停止接收旧版 CAD 请求后，用 [部署步骤](#云端验收) 中的同一版本重新构建并启动 Backend、Frontend 与 CAD 转换器。Flyway 按版本应用尚未执行的 V2、V3 迁移，保留历史任务、复核和已发布资产。升级时遗留的旧版运行记录标记失败，可从原图重新识别。

CAD 转换器默认运行上限为 4 CPU、8 GiB。启动和空闲时按需使用资源，内存预留为 0，CPU 无预留。旧 `.env` 或同名 shell 变量如果显式设置了旧值，更新为 `CAD_CONVERTER_CPUS=4` 和 `CAD_CONVERTER_MEMORY_LIMIT=8g`，或移除覆盖并使用 Compose 默认值。识别全局单并发，单次识别进程组的默认内存保护值为 3,584 MiB。整机容量需结合 Backend、PostgreSQL、Redis 和 Broker 的并行负载验收。

转换器和 Backend 使用相同的容器内上传路径。部署前从旧环境文件移除 `CAD_IMPORT_EMBEDDED_SCRIPT`、`CAD_IMPORT_ALLOWED_EXTENSIONS` 和 `CAD_IMPORT_ENABLE_DWG`，`CAD_CONVERTER_URL` 应指向 HTTP V2 转换服务。启动后通过登录态检查 `/api/cad/engine/capabilities` 显示 `schemaVersion=2.0` 和 DWG 能力。GNU LibreDWG 可执行程序和构建对应源码、许可证随镜像提供。 [GNU LibreDWG](https://www.gnu.org/software/libredwg/)

在目标 Linux 隔离实例执行资源验收。核对 Docker 有可用的 cgroup 驱动、容器 `NanoCpus=4000000000`、`Memory=8589934592`、`MemoryReservation=0`，并检查转换器与识别子进程实际读到的限制。以下命令适用于 cgroup v2，DWG 路径指向容器内可读的验收样本。

```bash
docker info --format 'driver={{.CgroupDriver}} cgroup={{.CgroupVersion}}'
docker inspect --format 'NanoCpus={{.HostConfig.NanoCpus}} Memory={{.HostConfig.Memory}} MemoryReservation={{.HostConfig.MemoryReservation}}' \
  "$(docker compose ps -q cad-converter)"
docker compose exec -T cad-converter python -m cad_engine.runtime_check --require-resource-limits --dwg /app/uploads/qa.dwg
```

再按回归清单用标注图纸、识别并发及正常业务负载验证。 [CAD 回归](regression/cad-building-import.md) · [生产切换条件](changes/2026-12-01-cad-v2-remediation.md#生产切换待完成项)

同一主机运行数据库、Broker 和 Backend 时，按持续负载给这些服务保留内存和 CPU，再设置 `CAD_CONVERTER_MEMORY_LIMIT`、`CAD_CONVERTER_CPUS`。转换器从 cgroup 读取已生效的内存上限并预留余量。例如 `CAD_CONVERTER_MEMORY_LIMIT=2g` 时，默认提前停止阈值为 1,792 MiB。超过阈值的任务会失败并提示拆分图纸。CAD 容器不可用时，Backend 仍可随基础服务独立启动并接收 MQTT，整栈部署脚本仍检查 CAD 健康。[故障取证](changes/2026-12-01-cad-resource-dtu-recovery.md#现场取证)

回滚时使用升级前相同版本的镜像、数据库及上传目录备份启动隔离实例，核对已发布底图和资产，再切换入口。升级后的新增数据库写入需要单独保留供对账，旧版程序无法直接接管 V2 执行记录。

本机开发可从仓库运行同一转换器。以下以已安装 Python 3.12、dwg2dxf，并从 Backend 目录使用默认 `uploads` 为例。

```sh
python3.12 -m venv /tmp/spp-cad-venv
/tmp/spp-cad-venv/bin/pip install --require-hashes --only-binary=:all: -r cad-converter/requirements.lock
mkdir -p backend/uploads
CAD_UPLOAD_ROOT="$PWD/backend/uploads" CAD_HOST=127.0.0.1 /tmp/spp-cad-venv/bin/python cad-converter/app.py
```
