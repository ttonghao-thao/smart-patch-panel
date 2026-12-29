# 云端容器部署

[预装基础镜像](#local-images) · [完全分步操作](#step-by-step) · [独立 Mosquitto](#broker) · [完整离线安装](#offline) · [分包升级](#partial-upgrade) · [云端验收](#云端验收)

## 首次部署

下方 clone 使用历史示例分支。执行前将分支替换为本次批准版本，核对 git rev-parse HEAD 与交付 SHA，避免把示例当作最新发布。

支持 Linux x86-64（amd64）和 64 位 ARM（arm64/aarch64）。两者共用 Compose、环境配置和命令。需要 Git、Bash、Python 3、Docker Engine、BuildKit 和 Compose 2.20 或更新版本。如需自行控制构建和启停，编辑完 .env 后跳过下方最后一条命令，转到[完全分步操作](#step-by-step)。离线现场见[离线部署](#offline)。

```bash
git clone --branch fix/cad-recognition-audit https://github.com/ttonghao-thao/smart-patch-panel.git
cd smart-patch-panel
test -e .env || cp .env.example .env
chmod 600 .env
python3 -c 'import secrets; print(secrets.token_hex(32))'
${EDITOR:-vi} .env
./scripts/build-and-redeploy.sh
```

将随机值填入 `JWT_SECRET`，设置单独的 `POSTGRES_PASSWORD` 和至少 8 字符的 `APP_BOOTSTRAP_ADMIN_PASSWORD`。新库创建 `admin`，默认首次登录必须改密。将浏览器访问的完整 Origin（协议、域名及非默认端口）加入 `APP_CORS_ALLOWED_ORIGINS`。逐项作用、示例和建议见[配置手册](CONFIGURATION.md)。配置键见 [.env.example](../.env.example) 和[运行配置契约](INTERFACES.md#config)。

从云端实际域名或宿主 `NGINX_HTTP_PORT`（默认 `8088`）访问。SPP 与 DTU 分别作为客户端连接同一个 Broker。SPP 启停、重建和离线部署都不启动或停止 Broker。

<a id="broker"></a>
## 独立 Mosquitto

已有外部 Broker 时只需在根目录 .env 配置 APP_MQTT_BROKER_URI 和凭据。使用本仓库服务时，在隔离网络中从根目录进入子目录操作。默认允许匿名访问，应限制设备网及 Backend 的访问来源，避免向公网开放。

```bash
cd mosquitto
test -e .env || cp .env.example .env
chmod 600 .env
${EDITOR:-vi} .env
docker compose up -d
docker compose ps
docker compose logs --tail=50
```

独立项目 spp-mosquitto 优先使用本地 eclipse-mosquitto:2，缺失时拉取。断网部署先导入镜像，使用 `docker compose up -d --pull never`。在该子目录用 `docker compose stop` 和 `docker compose start` 单独启停。修改环境文件后重跑 up，修改 mosquitto.conf 后重启 Broker。

默认 Backend 通过 host-gateway 将 mosquitto 解析到 Docker 宿主机，沿用 tcp://mosquitto:1883。DTU 使用可达的宿主机地址。若只绑定指定网卡，Backend 改用能访问该网卡的地址；修改映射端口需同步更新两个客户端。Backend 每次启动将根目录 APP_MQTT_* 同步为唯一启用配置，长期变更应同步该文件。

**旧版迁移** 先核对旧容器的挂载和 DTU 接入，在维护窗口用旧版 Compose 执行 `docker compose stop mosquitto`，备份已落盘的数据、配置和环境文件，再执行 `docker compose rm -f mosquitto` 释放同名容器和端口。保留数据目录。新目录的 .env 迁入原绑定、端口、时区和路径，原自定义相对路径改为绝对路径。移除根目录的 mqtt-broker profile 及 Broker 专用项。启动独立 Broker 后重建 Backend 使主机映射生效。回退时先停止并移除独立容器，恢复旧版文件和备份再按旧流程启动。

未启动 Broker 时可先使用门户。首次连接失败或运行中断线后，每隔 30 秒重试一次，最多 10 次，连接耗时另计。达到上限后，管理员在“MQTT 配置”保存并启用目标配置或点击启用行的测试按钮恢复连接。核对订阅日志和真实 DTU 上报。停用行仅测试可达性。

<a id="local-images"></a>
## 预装基础镜像，服务器只构建业务镜像

在联网的同架构 Linux 主机，从项目根目录运行以下命令。它按 Compose 的标签拉取 PostgreSQL、Redis，优先复用本地 Mosquitto 镜像，缺失时拉取。校验架构后只导出这三个镜像。无需配置生产 .env。输出文件位于项目上级目录，已有同名文件时先另行保存。脚本使用 Bash 4+、Python 3、Docker Compose 和 sha256sum。

```bash
./scripts/package-offline.sh --infra-only
```

将生成的 tar 传到目标服务器。下例针对 ARM64，x86-64 将文件名中的 arm64 改为 amd64。核对 SHA256 与构建端一致后导入。每台目标机通常只需导入一次，镜像被清理、标签变化或计划升级时重新准备。已经通过其他方式导入同架构同标签的镜像可直接跳到构建。

```bash
sha256sum smart-patch-panel-infra-linux-arm64.tar
docker load -i smart-patch-panel-infra-linux-arm64.tar
```

### 一条命令构建并启动

以下两条命令按需二选一。脚本先构建，再启动并检查版本。需要自行控制停机和启动时，直接看[完全分步操作](#step-by-step)。

首次构建或 CAD 有更新时，在项目根目录使用已配置好的 .env 执行以下命令。

```bash
./scripts/build-and-redeploy.sh --local
```

日常更新前后端，直接复用 .env 中 CAD_CONVERTER_IMAGE 对应的本机镜像。

```bash
./scripts/build-and-redeploy.sh --local --skip-cad
```

脚本的 `--local` 在构建前检查要复用的本地运行镜像和架构，启动时禁止拉取和构建。它不检查独立 Mosquitto。默认复用构建缓存，排查缓存问题时另加 `--no-cache`。不加参数时仍构建三个业务镜像并启动。

<a id="step-by-step"></a>
## 完全分步操作

以下命令均在**项目根目录**执行。先配置根目录 `.env`，按需[导入基础镜像](#local-images)。使用独立 Mosquitto 时先按[Broker 说明](#broker)完成首次配置或旧版迁移，再回到根目录。以下操作只管理 SPP，Broker 保持独立运行。

| 操作场景 | 执行步骤 |
|---|---|
| 首次安装，尚无业务镜像 | 2 → 3 → 4 → 5 |
| 日常只更新前后端，复用 CAD | 1 → 3 → 4 → 5 |
| 只更新 CAD，复用前后端 | 1 → 2 → 4 → 5 |
| 三个业务镜像全部更新 | 1 → 2 → 3 → 4 → 5 |
| 仅停机或从停机状态恢复 | 停机执行 1，恢复执行 4 → 5 |

源码构建仍需可用的 Dockerfile 基础镜像、Maven、npm 和系统依赖源。完全断网请使用[完整离线包](#offline)。升级前备份数据库、上传目录和配置。任一步失败先查看报错，构建失败时不要继续启动混合版本。

### 1. 停止 SPP

```bash
docker compose --env-file .env down
```

日常停机保留镜像和卷。只有确认要删除 Compose 管理的具名卷和容器匿名卷时才使用 `docker compose --env-file .env down -v`。当前 PostgreSQL、Redis 和上传目录使用宿主机绑定挂载，`-v` 不会清空这些目录。

### 2. 单独构建 CAD（按需）

```bash
docker compose --env-file .env build cad-converter
```

首次缺少 CAD 镜像，或转换接口、识别逻辑、依赖及 Dockerfile 有变更时执行。已有兼容镜像可跳过。Compose 从 `cad-converter/` 构建，读取 `CAD_CONVERTER_IMAGE` 和 `CAD_PIP_INDEX_URL`。

### 3. 仅构建前后端

```bash
./scripts/build-and-redeploy.sh .env --build-only --skip-cad
```

脚本为前后端写入相同的构建版本。记下输出的 `Build version`。`--build-only` 不启动服务，也不预检本地运行镜像。`--skip-cad` 只跳过 CAD 构建，第 4 步仍会启动 CAD 服务。

### 4. 只用本地镜像启动

```bash
docker compose --env-file .env up -d --no-build --pull never --wait --wait-timeout 300
```

启动最多等待 300 秒。缺少镜像时，用 `docker compose --env-file .env config --images` 核对所需标签，导入缺少的基础镜像或补做对应构建步骤，再执行启动命令。

### 5. 检查状态和版本

```bash
docker compose --env-file .env ps -a
docker compose --env-file .env exec -T frontend wget -qO- http://127.0.0.1/api/health
docker compose --env-file .env exec -T frontend wget -qO- http://127.0.0.1/build-info.json
```

确认 postgres、redis、backend、frontend、cad-converter 五个服务均为 healthy，API 返回 `UP`，两个 `buildVersion` 一致。执行过第 3 步时，还应与脚本打印的版本一致。异常时用 `docker compose --env-file .env logs --tail=100` 查看日志。最后按[云端验收](#云端验收)核对实际访问和设备通信。

### 架构和升级前检查

```bash
uname -m
docker version --format '{{.Server.Os}}/{{.Server.Arch}}'
docker compose version
docker info --format 'driver={{.CgroupDriver}} cgroup={{.CgroupVersion}}'
```

目标 Docker 服务端应返回 `linux/amd64` 或 `linux/arm64`。原生构建先排除 shell 强制指定其他平台的 DOCKER_DEFAULT_PLATFORM。两端 Backend 统一用 `eclipse-temurin:17-jre-noble`，运行用户 app 为 UID 100、GID 101。现有 x86 站点升级前核对旧容器 `docker compose exec -T backend id app`，确认上传目录、历史子文件和日志可读写，有自定义属主时先在备份副本验证。保留项目名、环境文件、挂载路径及旧版镜像。切换架构按[迁移方案](changes/2026-12-20-platform-deployment-plan.md#migration)做逻辑恢复。

CAD 构建默认使用 PyPI。受限网络可以在构建前设置 `export CAD_PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple` 或指向可信内部源。仅用于构建，地址不得包含凭据，继续按 requirements.lock 校验二进制包。

### 双架构发布预检

仅构建机使用。普通服务器部署跳过本节。两架构原生节点可通过 [Buildx](https://docs.docker.com/build/building/multi-platform/) 组成同一个 builder。干净工作区中预览三个业务镜像的目标平台，以下命令不发布镜像。

```bash
export APP_BUILD_VERSION="$(git rev-parse --short=12 HEAD)"
POSTGRES_PASSWORD=unused-for-build JWT_SECRET=unused-for-build docker buildx bake -f docker-compose.yml --set '*.platform=linux/amd64' --set '*.platform=linux/arm64' --print backend frontend cad-converter
```

核对三个目标各列出两个独立平台。经发布授权后再按镜像仓库设置 BACKEND_IMAGE、FRONTEND_IMAGE、CAD_CONVERTER_IMAGE 的完整版本标签，用同一命令将 `--print` 替换成 `--push`，逐个检查索引中的平台摘要。源码构建和下述离线包都不依赖发布到仓库。

<a id="offline"></a>
## 离线部署

在联网的同架构 Linux 构建机，从已提交的干净工作区执行。使用 Bash 4+、GNU tar、sha256sum 和 diff。两个架构从同一提交各构建一次。打包会拉取基础服务镜像，无需生产环境文件。

```bash
./scripts/package-offline.sh
```

将上级目录的 `smart-patch-panel-<12位提交>-linux-<架构>.tar.gz` 及构建端输出的 SHA256 通过受信渠道交付。目标机预装 Docker、Compose、Python 3 及上述工具。首次安装在空目录执行，替换包名，先对照构建端校验值。

```bash
package='smart-patch-panel-<版本>-linux-arm64.tar.gz'
sha256sum "$package"
tar -xzf "$package"
cd smart-patch-panel
umask 077
test -e .env || cp .env.example .env
${EDITOR:-vi} .env
./scripts/deploy-offline.sh
```

按首次部署设置密钥、Origin、Broker 和持久化目录。脚本校验文件、平台及镜像层，使用包内业务镜像版本，覆盖环境文件中的三个业务镜像名和 APP_BUILD_VERSION。Mosquitto 由[独立项目](#broker)按需启动。镜像导入会更新本机同名 PostgreSQL、Redis 和 Mosquitto 标签，建议使用专用主机。启动禁止联网拉取和源码构建。失败时先查校验清单、架构、Docker 空间和容器日志。

升级时解压到新目录，沿用原 Compose 项目名，恢复原环境文件，确保所有 HOST_* 挂载仍指向原数据和日志目录（优先使用绝对路径）。备份数据库和文件后执行新包的部署脚本。回退使用旧包与同一时间点的备份。离线包不含源码，不执行 build-and-redeploy.sh。

<a id="partial-upgrade"></a>
## 已部署环境分包升级

仅适用于已安装、Compose 配置与接口兼容的服务。首次部署、项目目录迁移或需联动调整服务配置时用[完整离线包](#offline)。同架构联网构建机按需执行以下任一命令。分包使用已提交源码，按提交和架构标记镜像，不拉取 PostgreSQL、Redis、Mosquitto，也不打包未选服务。基础镜像和编译依赖仍需可用或已缓存。

```bash
./scripts/package-offline.sh --core-only
./scripts/package-offline.sh --cad-only
```

上级目录分别生成 `smart-patch-panel-core-<12位提交>-linux-<架构>.tar.gz` 或 `smart-patch-panel-cad-<12位提交>-linux-<架构>.tar.gz`。前者同步升级 Backend、Frontend，后者仅升级 CAD。首次应用本次三个镜像的精简需分别交付两个包或使用完整包。此后 CAD 未变化可只发核心包。

目标机先备份数据库、挂载数据、原配置和镜像版本。用受信渠道核对归档 SHA256。每个包解压到各自的空目录，禁止覆盖已安装目录。保留原 Compose 项目名和所有挂载路径，示例将 `/srv/smart-patch-panel` 换成实际安装目录。

```bash
package='smart-patch-panel-core-<版本>-linux-arm64.tar.gz'
sha256sum "$package"
tar -xzf "$package"
./smart-patch-panel/scripts/deploy-offline.sh --upgrade /srv/smart-patch-panel
```

脚本默认读取安装目录的 `.env`，自定义环境文件可在安装目录参数后追加绝对路径。校验包内文件、架构、所选服务镜像名和现有容器，再导入并比较镜像层。启动限定所选服务，禁用拉取、构建和依赖启动。核心包要求原 PostgreSQL、Redis 可用，并经 Nginx 核对两个版本端点。CAD 等待容器健康，升级前等待转换任务结束，之后复测楼层和园区导入。分包不自动修改现场配置，验收后将输出的版本变量同步至部署环境文件，保留未升级服务的实际标签。旧完整包的部署脚本会重新指定旧版全部镜像，不能用于日常重启。

失败时停止后续升级，检查服务日志及实际版本。镜像导入不等于服务切换，启动失败也不会自动回滚。无数据变化时可用上一版兼容分包回退，涉及迁移或持久化数据变化时按同一时间点恢复数据库、文件和镜像。

## 现有部署更新

```bash
git status --short --branch
git branch -vv
git pull --ff-only
./scripts/build-and-redeploy.sh
```

先确认当前分支及其跟踪分支是本次获准部署的版本，再更新。沿用当前 Compose 项目、`.env` 和宿主持久化目录。脚本接受位置参数指定环境文件，例如 `./scripts/build-and-redeploy.sh /etc/smart-patch-panel/.env`。同名 shell 环境变量优先于文件中的值。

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

升级前备份 PostgreSQL 和共享上传目录，并在隔离实例复现备份恢复。使用同一版本更新 Backend 与 Frontend，V5 升至 V8 是当时的迁移区间。当前按[完整迁移链](DOMAIN_MODEL.md#schema)和已应用版本核对，不能停在 V8。确认各表的设备、型号、端口、链路与 CAD 数据数量及关键身份与备份一致。对历史未识别编码核对实际接口和用途后再修改。下发中的任务等待回包或超时，现场按任务与设备级回包验收。

需要回退时，使用旧版本服务与对应数据库及上传目录备份恢复到隔离实例，先核对资源和 MQTT 订阅再切换入口。升级后已执行的设备配置须以原始命令和回包对账。 [验证记录](changes/2026-12-09-basic-data-system-config.md)

## Schema 与 SPP 运维升级

升级 V37 前核对 app_user 的用户名、角色和启用状态，确保固定账号为小写 admin 且已启用，排除大小写或空格冲突。**旧运维员会获得普通管理员操作权限**，已有非超级管理员将获得本次全部业务菜单。限制访问后升级，恢复访问前由 admin 逐个收紧授权，核对停用账号，前后端同步切换。回退需恢复升级前同一时间点的库及应用版本。

选择已核准的应用版本及其 [运行迁移链](DOMAIN_MODEL.md#schema)，同链已部署库只追加尚未执行的版本。升级前对数据库和上传目录做同点备份并先在隔离副本验证。V9 保存扫描逐台状态及采集事实，V10 对齐 OPERATOR 与 VIEWER 角色。核对旧扫描和 VCT 记录、登录权限、既有 DTU 下发及新任务恢复。回退到 V8 应用需配套相应备份；保留升级后新增的任务和账号变更以便对账。 [SPP 升级证据](changes/2026-12-09-spp-network-operations.md#验收证据) · [现场门槛](TASK_BOARD.md#platform)

## CAD V2 升级

CAD-20 首次升级须重建并更新前端、Backend 和 cad-converter，不能使用 `--skip-cad`。LibreDWG 同目录安装同版 `dwg2dxf` 和 `dwglayers`，两者均须可执行。检查 DWG 健康状态和实际图层可见性。已有任务按需修复，升级不批量改写复核成果或已发布底图。

CAD-11 随后端执行 [V36](../backend/src/main/resources/db/final-schema/V36__cad_floor_review.sql)，升级前备份并等待现有识别任务结束。配套升级三个镜像，旧版转换器会拒绝新增请求字段。共享上传目录下 `.cad-runs/<jobId>/<parseToken>/floor-*.cache` 为非权威临时数据，按原有临时文件清理周期清理超过 24 小时的缓存。确认可用空间足够，不删除原图、正式预览、几何和执行记录。缓存缺失时回退重算。目标机复核步骤见[验收记录](changes/2026-12-26-cad11.md)。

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

本机开发可从仓库运行同一转换器。以下以已安装 Python 3.12、dwg2dxf、dwglayers，并从 Backend 目录使用默认 `uploads` 为例。

```sh
python3.12 -m venv /tmp/spp-cad-venv
/tmp/spp-cad-venv/bin/pip install --require-hashes --only-binary=:all: -r cad-converter/requirements.lock
mkdir -p backend/uploads
CAD_UPLOAD_ROOT="$PWD/backend/uploads" CAD_HOST=127.0.0.1 /tmp/spp-cad-venv/bin/python cad-converter/app.py
```

<a id="monitoring"></a>
## MON-01 设备监控上线与回退

1. 先确认镜像、Git 提交、Flyway 历史、设备数量、MQTT 在线率与回退点。备份数据库、配置及上传目录并在隔离库恢复。先测 V11 到 V17 的建索引时间与锁等待，尤其是 MAC 历史表。无有效来源的 inactive 映射导出交现场复核，禁止按编号补位或整表激活。检查设备时钟及管理口登记。
2. 同版本更新前后端，核验健康检查、权限、现有查询、设备心跳及未结告警。新告警分析随 Backend 启动，建议先在禁止外部通知的隔离环境评估存量过期项。周期轮询、Trap 分别启用。只在实验设备核实型号、团体字、ACL 和超时参数，禁止在工单、日志、仓库中保存团体字。
3. 使用 `APP_NMS_SNMP_ENABLED=true` 开周期采集，默认间隔 `APP_NMS_SNMP_FIXED_DELAY_MS=300000`，设备级设置覆盖全局。每次查询超时 3000 ms，重试 1 次，单表最多 32768 行，默认遍历预算 90 秒，在发下一次 GETNEXT 前检查。按周期读取系统运行时间、接口、流量、差错、丢弃、双工、MAC 和 LLDP。接口地址和 VLAN 清单每小时刷新，设备描述和对象 ID 每日刷新，转发表关联的 VLAN 映射随表采集。未解析的型号和固件信息沿用 sysDescr。
4. 健康指标默认尝试 HOST-RESOURCES-MIB 的处理器负载。经现场 MIB 核实后，可给已关联的 ACTIVE `nms_mib_profiles.capability_json` 设置 `healthColumns` 对象，键为 cpu、memory、temperature，值为厂商企业树下的完整数值列 OID。仅接受无需换算的整数或小数，单位须分别为百分比、百分比、摄氏度。未提供已验证的型号配置时保持空值，不直接启用未经复核的 OID。
5. Trap 默认关闭。原生进程设置 `APP_NMS_TRAP_BIND` 为管理网私有地址，`APP_NMS_TRAP_PORT` 默认 UDP 1162。容器按下节开启管理网 UDP 映射。默认 Compose 不发布此端口。限制防火墙来源为已登记设备管理 IP，保留报文源地址。不得向公网开放。接收 v1 Trap 和 v2c Trap，未实现 v3、Inform 或设备自动下发。设备原生管理页面配置目标管理地址和端口，版本及团体字与采集目标一致。团体字校验不提供加密或防伪保证。无 Trap 设备继续周期轮询。
6. 先保持 `APP_NMS_TRAP_PRIVATE_OIDS` 为空。未映射私有事件仍完整保存参数。管理员在「Trap 事件 → 查看明细」核对数字 OID、类型和原值。未知事件不自动复查；标准事件或显式映射进入待复查，后续完整采集才标为已复查。不得把此状态视作故障结论。
7. 以单台设备灰度。核对实际端口绑定、查询耗时、队列与丢弃计数、数据库增长、MAC 基线、告警去重和恢复。再做断电、链路中断、换端和恢复测试，需隔离设备及维护窗口。生产网络不得自动触发 VCT。评估通过后再扩大范围。

<a id="trap"></a>
### 操作失败排查

在 Compose 目录按故障时间缩小范围，参考[日志字段和现场复核](changes/2026-12-17-failure-logs.md)。

```bash
docker compose --env-file .env logs --since 30m --no-color backend | grep -E 'Trap |VCT |HTTP operation failed|WARN|ERROR'
```

用 switchId、ifIndex、jobId 或 commandId 关联同一次操作。注意 Trap 收包日志早于事务提交，需同时核对事务失败记录和事件明细。默认 INFO 即可排查，DEBUG 可能含完整 MQTT 报文，禁止直接转发原始日志。

### Linux Compose 启用 Trap

1. 在 SPP 登记活动交换机，确认管理 IP 唯一、SNMP 版本和团体字与采集目标一致，设备轮询标志启用。先用立即采集验证。防火墙仅放行管理源到指定 UDP 端口，禁止代理或 SNAT 改写源地址。若只需轮询，保留默认配置，跳过本节。
2. 用 `ip -4 addr` 找出交换机可达的 SPP 宿主管理网 IPv4。例中为 192.168.10.20。不要填写交换机 IP 或 Docker 地址。覆盖文件只发布该宿主 IP。原有固定子网方案升级前核对现有容器网络与依赖，清理旧的 APP_NMS_TRAP_SUBNET、APP_NMS_TRAP_BIND 项。
3. 在 .env 中取消 COMPOSE_FILE 行注释并填写 HOST_IP。已有其他覆盖文件时追加 compose.trap.yml。默认端口无需修改。

```dotenv
COMPOSE_FILE=docker-compose.yml:compose.trap.yml
APP_NMS_TRAP_HOST_IP=192.168.10.20
```

4. 校验后部署，确认只在预期宿主地址发布 UDP。若配置报错或地址不匹配，停止接入，检查环境文件和 shell 同名覆盖变量。

```bash
docker compose --env-file .env config --quiet
./scripts/build-and-redeploy.sh
docker compose --env-file .env port --protocol udp backend 1162
```

5. 换端口时同步修改上条命令。交换机发送到宿主地址和映射端口。确认页面为「监听中」，发送已知和私有测试通知，逐条核对来源、计数和内容。拒收增长先查来源 IP、活动资产、投影、版本和团体字。丢弃增长查速率与队列，处理失败查数据库及容量。关闭时先停设备上报，撤下覆盖文件并清空绑定，再重新部署并确认 UDP 映射消失。
6. 标准事件包括 Cold/Warm Start、Link Down/Up、Authentication Failure、EGP Neighbor Loss 和桥接 STP。厂商有明确依据时才配置逗号分隔的 `完整数字OID=类型`，仅企业树 `1.3.6.1.4.1.*`，类型可用 MAC_ADD、MAC_DELETE、MAC_MOVE、MAC_FLAP、SECURITY、STP、HEALTH、REPORT。只分类并安排复查，参数仍保留原值。暂不支持导入私有 MIB。
7. V16 新报文首份和重复份均占空间，按每日接收量、平均明细大小与保留期估算，另留索引及备份余量。协议头团体字不保存，厂商载荷可能含敏感信息，限制数据库和备份访问。V17 修正非 UTC 下 DTU 中断时间比较，核验恢复后新样本可生效。

### 运行阈值

参数见根目录 `.env.example` 和 Compose。Trap 默认每秒最多 100 条，10 秒去重、300 秒展示聚合、10 秒后安排定向复查，额外全表采集间隔至少 60 秒。轮询关闭时仍可接收事件并等待人工复查。连续 3 次 sysName 无响应判离线。错误或丢包产生的部分结果不等同于设备断电。非严重同键同类通知有 300 秒抑制窗口，严重升级即时处理。

重要端口至少两次有效 Down 且间隔达到 30 秒才告警，实际发现延迟受轮询影响。端口震荡默认五分钟六次观测变化，MAC 震荡默认五分钟五次迁移。常规五分钟轮询无法还原期间所有短暂变化。协商降速需连续两次低于策略基线，质量告警默认连续两次错误增速超过 1 次每秒，带宽告警默认持续 900 秒超过 85%。上述阈值需实测调整。保留期由 `APP_NMS_METRICS_DAYS`、`APP_NMS_TRAP_DAYS`、`APP_NMS_MAC_DAYS` 控制，默认各 30 天，非正值暂停清理。每十分钟分表最多清理一万行，保留各目标最后成功 MAC 快照。持续高流量需监控积压并重新评估容量。

### 回退

异常时先关闭交换机主动上报，收回管理网 UDP 映射，清空绑定地址并关闭轮询，保存临界时间、队列、告警、拓扑、配置和新增记录供对账。关闭采集不会停掉所有分析与保留清理。需要完整回退时停止新版本写入，在隔离实例恢复同点备份及对应旧镜像，核验资产、规划和 MQTT 消息边界，补对期间新增业务再切流。不要清除 Flyway 历史或在线删除新增列，旧版 REGISTER 仍存在漏报停用风险。

## V24 类型图标与接入登记

按现有部署更新流程先核对目标 SHA，备份数据库、配置、密钥和原镜像。后端首次启动由 Flyway 从 V23 追加 V24，前后端使用同一提交。无新环境变量、图标服务或外网运行依赖。检查 flyway_schema_history 的成功版本、健康与构建版本、两类字典、旧点位颜色、登记归属与已配置机柜样张。不同会话刷新页面。升级失败停止写入，保留日志，恢复升级前备份与同版镜像，禁止直接删除迁移记录。本次未执行生产更新。

## MR-01 升级与回退

授权后先在只读会话核对生产 Flyway 版本、校验和、FK 名称、客户编码、未上架及跨楼栋异常。V31 可执行以下只读核对。结果须逐项排查，禁止自动补柜。

```sql
select l.id,l.rack_id,d.rack_id as physical_rack
from planned_port_links l left join ports p on p.id=l.port_a_id
left join devices d on d.id=p.device_id
where l.status='ACTIVE' and l.rack_id is distinct from d.rack_id;
select port_b_id,array_agg(id) from planned_port_links
where status='ACTIVE' and port_b_id is not null group by port_b_id having count(*)>1;
select conname,pg_get_constraintdef(oid) from pg_constraint
where conrelid='planned_port_links'::regclass and contype='f';
```

在生产等效副本演练 V32、V33。记录资产、端口、链路 ID、核验、UID 映射、告警历史及 FK 前后差异。停写并备份数据库、配置、上传目录与旧镜像，确认可恢复后才允许同版本前后端升级。异常锚点阻断 V33，V32 可能已独立提交。迁移失败保留证据并停止放量。未产生新写入可恢复升级前完整备份和对应镜像。已写入跨柜数据时先冻结写入、保存增量并验证兼容修复或恢复及增量重放，禁止直接回退旧应用或删除新表。无新增环境变量。

## MIB-01 升级

先在生产等效副本备份并演练 V34，记录 nms_mac_snapshots 行数、索引构建锁等待、磁盘增长、采集窗口、历史 scan_results 和既有链路 ID。前后端同步升级，旧版本退场后再启用 IP 采集源。保留旧镜像、数据库及密钥备份。回退前停采集、关闭新增 IP 源并核对新增数据，禁止直接删除观测或重写已发布迁移。

沿用原轮询开关、超时、任务队列及 APP_ACCESS_CREDENTIAL_KEY。设备先默认探测，再按[配置契约](INTERFACES.md#mib-01-标准-mib)授权网关和必要的 VLAN 上下文。没有已核准网络客户时不启用跨设备 IP 关联。SNMP v1/v2c 仅用于受控管理网。依照[现场清单](changes/2026-12-21-mib.md#现场准入)核对覆盖和负载。

## GIS-01 园区总图升级

V39 首次交付须按上文“首次构建或 CAD 有更新”同时重建 cad-converter、backend、frontend。备份 PostgreSQL 与 HOST_UPLOAD_DIR，保留共享目录下的隐藏文件。后端和转换器必须共用 APP_UPLOAD_DIR 对应挂载，禁止对外暴露转换器及 .cad-runs。园区源图位于 .cad-runs/campus-sources，不可按临时缓存删除。新 Nginx 配置对总图上传等待 110 秒，外层网关需匹配文件大小与超时。

转换器 Docker 构建增加 node:22-bookworm-slim 阶段及 npm ci，按 [lock](../cad-converter/dwg/package-lock.json) 获取 @mlightcad/libredwg-web 0.10.1（GPL-3.0）。构建时加载 WASM，自建环境提前准备对应镜像、npm 包及原有依赖。本地非 Docker 启动时使用 Node 22，在 cad-converter/dwg 下执行 `npm ci --ignore-scripts`，再按原流程启动 Python 服务。运行期不依赖外部地图服务。升级后以授权 DWG 与 DXF 验证 [GIS 回归](regression/campus.md)，单独检查容器资源限制及现场图元覆盖率。
