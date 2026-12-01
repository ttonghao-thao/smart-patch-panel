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
git pull --ff-only origin main
./scripts/build-and-redeploy.sh
```

沿用当前 Compose 项目、`.env` 和宿主持久化目录。脚本接受位置参数指定环境文件，例如 `./scripts/build-and-redeploy.sh /etc/smart-patch-panel/.env`。同名 shell 环境变量优先于文件中的值。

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

## 源码包和离线镜像

- 联网构建的服务器也可用 `./scripts/package-deployment.sh` 从干净 Git 提交生成源码 ZIP。解压到目标目录，单独准备 `.env` 后使用同一部署入口。部署版本取自包内 `.deployment-commit`。
- 离线服务器使用 `./scripts/export-business-images.sh [环境文件] [输出]` 导出 Backend、Frontend 和 CAD converter。另备 Compose 所需的 PostgreSQL、Redis 和启用时的 Mosquitto 镜像。目标主机 `docker load -i <归档>` 后运行 `docker compose --env-file .env up --no-build --pull never --wait --wait-timeout 300`，再按云端验收步骤核对版本与入口。

## CAD V2 升级

升级前完成运行中的 CAD 任务，按现有备份步骤同时保留数据库和共享上传目录。停止接收旧版 CAD 请求后，用 [部署步骤](#云端验收) 中的同一版本重新构建并启动 Backend、Frontend 与 CAD 转换器。Flyway 会在 V1 后应用 V2，保留历史任务、复核和已发布资产。升级时遗留的旧版运行记录标记失败，可从原图重新识别。

转换器默认 2 CPU、4 GiB 内存，和 Backend 使用相同的容器内上传路径。部署前从旧环境文件移除 `CAD_IMPORT_EMBEDDED_SCRIPT`、`CAD_IMPORT_ALLOWED_EXTENSIONS` 和 `CAD_IMPORT_ENABLE_DWG`，`CAD_CONVERTER_URL` 应指向 HTTP V2 转换服务。启动后通过登录态检查 `/api/cad/engine/capabilities` 显示 `schemaVersion=2.0` 和 DWG 能力，上传经标注的样本并按回归清单验收。GNU LibreDWG 可执行程序和构建对应源码、许可证随镜像提供。 [GNU LibreDWG](https://www.gnu.org/software/libredwg/) · [CAD 回归](regression/cad-building-import.md)

同一主机运行数据库、Broker 和 Backend 时，按持续负载给这些服务保留内存和 CPU，再设置 `CAD_CONVERTER_MEMORY_LIMIT`、`CAD_CONVERTER_CPUS`。转换器从 cgroup 读取已生效的内存上限并预留余量。例如 `CAD_CONVERTER_MEMORY_LIMIT=2g` 时，默认提前停止阈值为 1,792 MiB。超过阈值的任务会失败并提示拆分图纸。CAD 容器不可用时，Backend 仍可随基础服务独立启动并接收 MQTT，整栈部署脚本仍检查 CAD 健康。[故障取证](changes/2026-12-01-cad-resource-dtu-recovery.md#现场取证)

回滚时使用升级前相同版本的镜像、数据库及上传目录备份启动隔离实例，核对已发布底图和资产，再切换入口。升级后的新增数据库写入需要单独保留供对账，旧版程序无法直接接管 V2 执行记录。

本机开发可从仓库运行同一转换器。以下以已安装 Python 3.12、dwg2dxf，并从 Backend 目录使用默认 `uploads` 为例。

```sh
python3.12 -m venv /tmp/spp-cad-venv
/tmp/spp-cad-venv/bin/pip install --require-hashes --only-binary=:all: -r cad-converter/requirements.lock
mkdir -p backend/uploads
CAD_UPLOAD_ROOT="$PWD/backend/uploads" CAD_HOST=127.0.0.1 /tmp/spp-cad-venv/bin/python cad-converter/app.py
```
