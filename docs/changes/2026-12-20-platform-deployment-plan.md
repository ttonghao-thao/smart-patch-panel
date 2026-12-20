# DEP-03 · Windows 10 与 ARM 服务器部署方案

2026-12-20 · 基于 `54d99b4` 的初始评估。DEP-03 本轮实施 Linux ARM64，Windows P01 继续暂缓。

实施顺序为 M1 按用户确认统一两种架构的 Temurin 17 Noble，同时保持 x86 部署命令和数据兼容，M2 原生构建及离线安装包，M3 双架构部署回归和交付说明。Windows 不在本轮实现范围。

[原始要求](../archive/designs/superpowers/specs/2026-09-08-windows-native-deployment-design.md)约定 Windows 本机独立运行，不依赖 WSL、虚拟机或容器。保留浏览器入口，三种环境共用业务代码、数据库迁移、接口和设备协议。

## 推荐交付方式

| 目标 | 安装介质 | 运维方式 | 主要工作 |
|---|---|---|---|
| 现有 Linux x86-64 | 保留 Compose 源码部署，补充 amd64 镜像包 | 沿用[部署手册](../DEPLOYMENT.md) | 作为升级和回归基准 |
| Linux ARM64 服务器 | 同一 Compose 和对应 arm64 镜像包 | 与 x86 共用脚本、参数及备份方式 | JRE 镜像、原生依赖、资源限制和多架构发布 |
| Windows 10 x64 | 原生安装包和离线依赖，按授权提供组件 | Windows 服务自启，提供安装、状态、升级、备份、恢复和保留数据卸载入口 | CAD 进程管理、服务配置、路径与授权 |

ARM 按 `uname -m=aarch64`、64 位 Linux 和 Docker Engine + Compose ≥ 2.20 设计。投产前记录 CPU 型号、发行版、内核、页大小、容器运行时和 cgroup 状态。32 位 ARM、Windows on ARM、仅允许其他容器运行时的系统需单独评估。Windows 按 x64 单机单 Backend 设计。若 Windows 只需作为操作终端，现有浏览器即可访问 Linux 服务，无需安装服务端。

## 第一阶段 · Linux 双架构

1. **先解决后端镜像。** 核对 [Compose](../../docker-compose.yml) 和三个 Dockerfile 所用的 8 个不同公共镜像标签，Docker Hub 清单中 PostgreSQL、Redis、Mosquitto、Maven、Node、Nginx、Python 当前标签均列出 amd64 和 arm64。[Temurin 官方清单](https://github.com/docker-library/official-images/blob/master/library/eclipse-temurin)中当前 `17-jre-alpine` 只有 amd64，候选 `17-jre-noble` 同时提供两种架构。发布时复核并记录实际镜像摘要。
2. **保持一个 Linux 运行配方。** 建议双架构统一用 `17-jre-noble`，同步修改 [Dockerfile](../../backend/Dockerfile) 和[入口脚本](../../backend/docker-entrypoint.sh)。调整包管理、用户创建与降权命令，显式提供时区、CA、探针所需的 wget 和降权工具。先核对旧容器 app 的 UID/GID 和已挂载目录权限，回归非 root 启动、历史文件读写、日志轮转、健康探针。x86 验证通过后再替换其正式镜像。
3. **在两类原生节点构建。** 先在 ARM 实机用现有构建脚本冷构建三项业务镜像。验证前端 npm 原生依赖和 [CAD 镜像](../../cad-converter/Dockerfile) 中 LibreDWG 0.13.4 源码编译、Python 二进制包、字体和真实转换。同步跑 x86 基准。再用 [Buildx](https://docs.docker.com/build/building/multi-platform/) 发布同一 Git SHA 的双架构镜像索引，保留每个平台的摘要和测试结果。模拟执行只用于预检。
4. **区分源码和预构建部署。** 现有 `build-and-redeploy.sh` 会先构建，三个业务镜像均为 `pull_policy: never`。预构建模式需指定版本，先按架构显式拉取或 `docker load`，校验架构、版本、摘要或归档校验值，再用 `docker compose up --no-build --pull never --wait` 启动并复用两个版本探针。[现有导出脚本](../../scripts/export-business-images.sh)只打包三个业务镜像。完整离线包还须含 PostgreSQL、Redis、选用的 Mosquitto、Compose 及覆盖文件、挂载配置、脚本、配置示例和校验清单。两种架构分包，密钥及生产数据单独管理。

## 第二阶段 · Windows 10 原生服务

先核对 Windows 的具体版本、服务用途许可和补丁渠道。Home/Pro 常规支持已于 2025-10-14 结束。存量设备核验 ESU 或具体 LTSC 版本的生命周期。零售条款对服务器用途和多人网络使用有限制，不能凭已开通安全更新推定可以作为多用户服务器。授权不覆盖时，建议 Windows 作为终端，服务端部署到受支持的 Linux。参见 [Microsoft 生命周期](https://learn.microsoft.com/en-us/lifecycle/products/windows-10-home-and-pro)、[ESU](https://learn.microsoft.com/en-us/windows/whats-new/extended-security-updates)及[零售条款 §2](https://www.microsoft.com/content/dam/microsoft/usetm/documents/windows/10/retail-packaged/UseTerms_Retail_Windows_10_English.pdf#page=3)。

| 模块 | Windows 落地方案 |
|---|---|
| Web | [Caddy 服务](https://caddyserver.com/docs/running#windows-service)托管同一份 Vue dist，按 [Nginx 现状](../../frontend/nginx.conf)复核 SPA 刷新、缓存、鉴权、/api/、/uploads/、/ws/、SSE 和 260 MiB 请求限制。默认本机访问 `http://127.0.0.1:8088`，远端访问主机 IP 或正式域名。 |
| 后端及数据 | Java 17 + 同版 JAR，由 WinSW 托管。采用 [PostgreSQL 16 Windows x64](https://www.postgresql.org/download/windows/) 服务，按具体版本验证安装器与目标 OS，沿用 Flyway。后端、CAD、数据库和缓存仅监听回环。 |
| 缓存 | 优先采用生产授权的 [Memurai](https://www.memurai.com/faq)，实测 Spring Cache 读写、300 秒过期及写后失效。开发版不得用于生产。若必须免商业缓存许可，可另评估单实例 Caffeine，需明确进程内缓存差异并回归，当前方案不切换。 |
| MQTT 与 Trap | 复用现场 Broker 或安装 [Mosquitto Windows 版](https://mosquitto.org/download/)。按需开放受控网段 TCP 1883。启用 Trap 时按[接收器](../../backend/src/main/java/com/smartpatch/panel/service/SwitchTrapReceiver.java)把 APP_NMS_TRAP_BIND 设为本机私网管理 IPv4，默认 UDP 1162，保留交换机真实源地址。Linux 继续使用 compose.trap.yml。 |
| 文件及配置 | 程序、运行时、配置、上传、数据、日志分目录。服务账户按最小权限设置 NTFS ACL。安装器显式注入配置，沿用[参数契约](../INTERFACES.md#config)，显式配置 INFO、时区、服务监听、允许的 Origin 和设备可达的固件地址。检查 WebConfig 的 file URI 及中文、空格、盘符和路径边界。 |

**Windows 首先验证 CAD V2。** [CadImportWorker](../../backend/src/main/java/com/smartpatch/panel/service/CadImportWorker.java)传递源文件和输出目录的绝对路径。Backend 与转换器必须指向同一 NTFS 根目录，简单修改 HTTP 地址无法把任务转到远端 Linux。保留 HTTP V2、执行令牌、识别算法、候选复核和发布流程。

- [app.py](../../cad-converter/app.py)、[worker.py](../../cad-converter/cad_engine/worker.py)、[pipeline.py](../../cad-converter/cad_engine/pipeline.py) 和 [ingestion.py](../../cad-converter/cad_engine/ingestion.py) 用到 fcntl、resource、/proc、cgroup、进程组和 pass_fds。将这些调用收敛到平台适配层，Linux 保留现有行为。Windows 使用跨进程文件锁和 [Job Objects](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects)，启动受控进程树，覆盖 Python worker 和 dwg2dxf.exe，退出、取消、超时或服务崩溃后验证全部回收再允许下一任务。
- 随包准备 Python 3.12 x64、锁定依赖、字体和经验证的 LibreDWG Windows 构建及对应源码与许可。单并发、256 MiB 文件、600 秒超时、2 GiB 工作目录和资源保护逐项验证。单独实现输出大小与磁盘保护，记录 Windows 内存计量和 Linux RSS 的差异，不能只跳过 Linux 限制。
- 安装过程检查依赖就绪、服务故障恢复、版本一致性和 CAD 能力。CAD 故障应保留后端 MQTT 接收能力，同时报告整栈未就绪。验收无人登录冷启动、注销、重启、升级失败恢复及服务账户权限。

<a id="migration"></a>
## 第三阶段 · 验收与迁移

1. 三个平台用同一提交、同一脱敏备份和现场代表图纸。核对空库及升级、登录权限、门户及大屏、WebSocket/SSE、图片上传、报表。对照 DXF 文本/二进制和目标 DWG 样本，核对预览、中文、候选、复核发布和历史图纸重识别。并发压测覆盖取消、超限、断电重启和孤儿进程。Linux 执行[资源验收](../DEPLOYMENT.md#cad-v2-升级)，默认 4 CPU / 8 GiB 是 CAD 容器上限，整机另计数据库、应用和系统余量。
2. 隔离环境禁止连接正式设备。现场在维护窗口验证 DTU 注册、心跳、命令回包、OTA 下载、SNMP 轮询、Trap 来源、SSH 和受控 VCT。保留真实设备回包和失败原因，核对 [回归清单](../regression/README.md)。
3. 新装独立站点无需搬库。原站点迁移先排空任务并停止旧实例写入，留存版本和配置。用 [pg_dump 与 pg_restore](https://www.postgresql.org/docs/16/backup-dump.html) 跨平台逻辑迁移，单独处理角色、权限、编码及排序规则。同步备份 uploads、凭据加密密钥、JWT 配置和必要的 Broker 状态。先隔离恢复，对照 Flyway、资产、链路、图纸和固件校验值。避免直接复制数据库数据目录。
4. 每个现场只允许一个正式 Backend 消费和控制设备。核验后再切换 Web、Broker、Trap 和固件入口。若失败，停新端写入，保留增量和设备执行记录，恢复同一备份点的旧程序、数据库、文件与配置，对账后再恢复旧入口。

## Linux 实施记录与证据

- M1 已完成。两种架构使用同一 Temurin 17 Noble 运行层。实测两端均自带 wget、setpriv、时区及 CA，Dockerfile 构建时校验，无需再从 apt 下载。旧 amd64 Alpine 镜像按原命令建用户后实测为 100:101，新镜像固定相同 UID/GID。入口继续检查目录并按需修正目录权限，使用 setpriv 降权并 exec Java，保留原参数、挂载和探针。
- M2 已完成。[构建脚本](../../scripts/build-and-redeploy.sh)与[离线安装](../../scripts/deploy-offline.sh)共用启动等待和版本核对。[离线打包](../../scripts/package-offline.sh)从 Git 提取提交内容，按 Docker 服务端架构构建，业务标签带版本和架构，以归档校验值和镜像层摘要核验。CAD 增加可选构建源，保留二进制和哈希限制。使用方法见[部署手册](../DEPLOYMENT.md#offline)。
- M3 本地验证通过，下述证据来自隔离 Ubuntu 26.04 ARM64 虚拟机，Docker 29.1.3、Compose 2.40.3。测试用 Git 快照仅在隔离环境生成，非交付提交。新增[手动双架构回归](../../.github/workflows/linux-platforms.yml)，保留原 CI 五项作业。未触发远端构建或发布镜像。

| 检查范围 | 实测结果 |
|---|---|
| x86 升级兼容 | QEMU 执行 amd64 旧镜像创建受限历史文件，使用本地 Maven 打包 JAR 与新版 Dockerfile 的 amd64 运行层，验证非 root 读写、31 项迁移、MQTT 连接、健康检查与管理员登录。依赖服务运行于 ARM64。原生 ARM64 运行层接管同一隔离数据通过。两平台只读根目录无法创建指定路径时均失败退出。 |
| ARM64 源码部署 | 默认 PyPI 下载慢，切换可信镜像源完成 22 项依赖安装。原命令构建并运行，六服务健康，Nginx 两个版本探针一致。外置 Broker 和 Trap 覆盖文件通过 Compose 配置解析。 |
| CAD | 原生编译 LibreDWG 0.13.4，使用其源码包内 example_2007.dwg、sample_2018.dwg，加文本和二进制 DXF 共 4/4 通过。单槽忙 503、取消 409、恢复 200。cgroup v2 检测到 4 CPU、8 GiB 上限。虚拟机为 5 GiB，未完成满载和 OOM 验收。 |
| 离线安装 | 实际打包并移除测试机的六个目标镜像标签，空库加载启动，六个容器健康，31 项迁移、双版本探针和管理员登录通过。篡改校验文件覆盖的架构值、重新计算校验值后模拟错架构，均在加载前拒绝，运行中健康接口仍为 UP。 |
| 未覆盖 | 未运行全量业务测试、原生 x86 整栈、目标 ARM 服务器、生产备份恢复或现场设备验收。Buildx 双平台配置预览通过，未向仓库推送索引。未变更数据库、业务协议与 Windows 部署。 |

<a id="dep04"></a>
## DEP-04 · 预装基础镜像与按需构建

用户确认常用流程为每台服务器预装 PostgreSQL、Redis 和 Mosquitto，再按需无缓存构建本项目镜像。旧入口固定提交三个构建目标，完整离线包也会拉取三个基础镜像。先扩展源码脚本参数和本机检查，再按[操作步骤](../DEPLOYMENT.md#local-images)验证首次部署、跳过 CAD、分步启停和失败拦截。完整离线包与原有无参数入口保持不变。

- 新增 `package-offline.sh --infra-only`，按 Compose 配置打包三个基础服务镜像。源码构建入口新增 `--local`、`--no-cache`、`--skip-cad` 与 `--build-only`，默认命令与原有位置参数保持兼容。手动双架构工作流补充基础包与 CAD 复用检查。
- 隔离 ARM64 Linux、Compose 2.40.3 实测基础包仅含三个预期标签，移除再加载后 ID 一致。缺失基础镜像、缺失 CAD 和错架构分别在构建前拦截。单独无缓存构建前后端未启动容器。首次 CAD 使用独立镜像构建，随后以 `--local --no-cache --skip-cad` 完成部署，构建日志仅有前后端，三个基础服务及 CAD 实际容器的镜像 ID 与部署前完全一致。
- 普通 down 再用 `up -d --no-build --pull never --wait` 恢复，六个容器健康，API 与前端版本一致，Flyway 成功记录 31 条。没有执行删卷。ShellCheck、脚本语法、工作流 YAML 和文档检查通过。源码构建使用联网依赖源。未在原生 x86、生产现场或远端 CI 运行本轮增量测试。

DEP-05 拆分 Broker 后，[分步手册](../DEPLOYMENT.md#step-by-step)按当前五个 SPP 服务列出停机、单独构建 CAD、只构建前后端、本地启动和验收。前述六容器结果为拆分前记录。此次仅核对脚本参数、Compose 服务、命令语法和链接，未重跑部署。
