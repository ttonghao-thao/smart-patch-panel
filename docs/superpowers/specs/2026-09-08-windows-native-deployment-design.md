# Windows 原生部署最小改动设计

状态：待确认设计，未实施。日期：2026-09-08。

## 1. 目标与范围

用户确认：全部服务必须能够在 Windows 原生运行，不使用 WSL、Linux 虚拟机或容器。本方案按单台 Windows x64 主机、单 Backend 实例设计；具体 Windows 版本、资源规模及软件授权在实施前核对。

用户进一步确认的交付目标：运维人员统一通过浏览器访问服务。部署在 Windows 时，本机通过 127.0.0.1 访问，远端通过 Windows 主机 IP 访问；部署在 Linux 时，远端通过 Linux 主机 IP 访问。桌面客户端、Electron/WebView2 外壳不属于本次需求。Windows 可以提供服务安装程序及启停工具，但业务界面仍是现有 Web 门户。

保持现有 Spring Boot、Vue、PostgreSQL、MQTT、SNMP、SSH/VCT 和 CAD 业务边界。新增 Windows 部署入口，现有 Linux Docker Compose 部署继续保留。本次只提交设计文档，不修改业务代码、数据库、协议或既有运行配置。

已查阅：AGENTS.md、PROJECT_CORE.md、核心协议的架构/MQTT 章节、DECISIONS.md 当前决策摘要、TASK_BOARD.md、FEATURES.md、README 部署章节、WINDOWS_SETUP.md、deployment-runtime 功能文档、container-timezone 回归，以及初始系统设计的架构章节；结论同时核对当前源码。

### 1.1 统一访问约定

默认沿用现有 Web 端口 8088，端口允许通过部署配置调整：

| 部署位置 | 访问位置 | 浏览器地址 |
| --- | --- | --- |
| Windows | Windows 本机 | http://127.0.0.1:8088 |
| Windows | 可路由到该主机的其他电脑 | http://<Windows主机IP>:8088 |
| Linux | 可路由到该主机的其他电脑 | http://<Linux主机IP>:8088 |

Windows Web 入口监听 0.0.0.0:8088，防火墙放行所需网络范围；0.0.0.0 是监听配置，不作为浏览器访问地址。Backend、CAD、数据库和缓存继续通过本机地址内部通信。Linux 继续由 Compose 把宿主机 8088 映射到 Frontend/Nginx 容器的 80，内部调用维持 Compose 服务名。

前端沿用相对 /api、/uploads 和同站实时连接，禁止把浏览器侧请求写死为 127.0.0.1:8080，否则远端浏览器会错误访问运维电脑自身。同一门户地址同时提供页面和 API；保留现有认证。APP_CORS_ALLOWED_ORIGINS 按部署环境列出实际允许入口，Windows 包含所需的本机与主机 IP 地址，不为适配远程访问扩大到任意来源。

从本机 127.0.0.1 门户上传固件时，面向 DTU 的 firmware_url 仍必须使用 DTU 可达的主机 IP/域名与端口。应利用既有 publicBaseUrl 能力明确传入并核验，不把浏览器地址直接视为设备下载地址。

浏览器关闭、Windows 用户注销后服务继续运行。两种系统部署是同一套应用的可选运行位置，不新增 Windows/Linux 数据库双写或自动同步；若两台主机同时部署，对同一现场仍需保持唯一正式 Backend。

### 1.2 访问验收

- Windows 本机 127.0.0.1 与另一台电脑使用 Windows 主机 IP 均能登录、访问同一实例数据、上传下载及接收实时状态。
- Linux 远端浏览器使用 Linux 主机 IP，现有登录、上传、实时状态及现场控制行为保持一致。
- 在远端浏览器检查请求，确认 API、图片和 SSE 没有错误指向运维电脑的 localhost；另从真实 DTU 网络核验固件 URL。
- 防火墙和跨网段路由满足实际访问范围；IP 示例不代表任意公网客户端都可直接连接。

## 2. 当前实现与原生组件选型

| 层 | 当前实现证据 | Windows 设计 |
| --- | --- | --- |
| Backend | Java 17、Spring Boot 3.3.5，可执行 JAR | 同一 JAR，通过 WinSW 托管为 Windows Service |
| Frontend | Vue/Vite 构建，Nginx 提供 dist 和反向代理 | 复用 dist，Windows 使用 Caddy 原生进程并托管为服务 |
| PostgreSQL | Compose 使用 PostgreSQL 16；Flyway 扫描 db/final-schema | Windows 原生 PostgreSQL 16，维持相同主版本与 Schema |
| Redis | Spring Cache，dashboard 缓存及 CRUD 缓存失效；未检出直接 RedisTemplate 调用 | Memurai 生产版本，维持 Redis 协议和既有 Spring Cache 配置 |
| MQTT | Paho 客户端，Broker 可以外置 | 本机 Mosquitto Windows Service；允许外置时也可沿用既有 Broker |
| CAD | Python 3.12 标准库转换器，Backend 支持 HTTP 调用 | 原生 Python 3.12 + app.py，WinSW 托管，监听 127.0.0.1:8090 |
| 文件 | LocalStorageService 是唯一实际 Bean；当前没有 MinIO 服务或配置 | 本地 NTFS 数据目录，不安装 MinIO |
| 交换机通信 | SNMP4J 发起 UDP 请求，SSHJ 建立 SSH 会话 | 沿用 Java 实现，无需安装 snmpwalk 或 ssh 命令行工具 |

生产机只接收 JAR、dist、转换脚本及固定版本运行时；Maven、Node/npm 可保留在构建机，不作为生产运行依赖。前后端包记录同一发布版本，并生成现有 build-info.json 对应信息。

### Web 服务取舍

Nginx Windows 可最大程度复用现有配置，但官方标记为 beta，且有性能和 worker 限制。因此生产建议只替换 Windows 部署中的代理程序，采用 Caddy；Linux 继续使用现有 Nginx。这只涉及部署配置，不修改 Vue/API 架构。

Caddy 配置必须逐项保留：

- 静态文件、Vue history 回退与 /screen 等深层链接刷新。
- /api/*、/uploads/*、/ws/* 原路径代理到 127.0.0.1:8080，不剥离路径前缀。
- /api/port-overview/events 的 SSE 实时流与长连接，WebSocket Upgrade。
- Authorization、Host 与转发协议信息；验证非默认端口下 OTA 公网/局域网下载地址。
- CAD 单文件 256 MiB、请求上限 260 MiB；保持原有资源缓存及 index.html/build-info.json 不缓存行为。
- 默认保留 HTTP 8088；现场已有 TLS 时配置对应证书和入口地址。

### Redis 取舍

首选 Memurai 的生产授权版本，以减少应用修改。开发版禁止用于生产，且有连续运行限制，不能作为长期运行的交付依赖。

若项目要求免商业授权：可另外批准 Windows 单实例使用 Caffeine 的小范围方案，保持现有缓存注解、5 分钟 TTL 和写后失效，但缓存变成进程内状态，不能默认等同于共享 Redis。该替代方案不是本设计已确认内容；不得静默删除缓存或采用停止维护的 Redis Windows 旧移植版。

## 3. 最小改动范围

### 必需部署文件

新增 deploy/windows 下的 Caddyfile、服务配置模板和应用配置示例，以及 scripts/windows 下的安装、启动/停止/状态、升级和备份脚本。脚本应复用一个运行目录与配置读取入口，避免各自解析配置产生差异。

Windows Service 由服务管理器启动，不依赖用户登录、终端窗口或当前目录。WinSW 设置固定 executable、workingdirectory、服务账户、启动依赖、退出重启、停止超时及日志轮转。PostgreSQL、Memurai、Mosquitto 使用各自原生服务能力。

服务安装不代表依赖已可用：启动流程检查 PostgreSQL、缓存、CAD 健康，再启动 Backend、检查 API，最后检查 Web 入口。Backend 在基础设施短时启动失败后可恢复；服务退出码、健康失败不能被脚本忽略。

现有 .env 由 Compose/Bash 消费，Windows 的 java -jar 不会自动加载它。Windows 脚本明确生成或注入服务环境配置，禁止把文件内容当 PowerShell 代码执行；秘密只保存在部署目录并限制 ACL，不进入发布包或 Git。

### 应用代码预计仅需一处路径规范化

WebConfig 当前用字符串拼接 file: 和上传目录。拟统一用 Path.toAbsolutePath().normalize().toUri() 构造资源地址并保证目录尾斜杠，验证 Windows 盘符、空格和中文路径，同时回归 Linux 路径。当前未证明其在 Windows 一定失败，这是一处明确的跨平台兼容检查与小改动候选。

其余业务模块先保持不变；只有 Windows 实机测试发现具体不兼容时才追加针对性修复，不预先进行大范围重构。

## 4. CAD、目录与配置

建议部署目录分离程序与数据，例如：

```text
D:/SmartPatchPanel/
  releases/<version>/   JAR、dist、app.py
  runtime/              Java、Python、Caddy、WinSW
  config/               服务配置与应用秘密
  data/postgres/
  data/uploads/
  data/mqtt/
  logs/
  backups/
```

发布切换不覆盖 data、config 和 backups。通过 NTFS ACL 给对应服务账户授予所需读写权限，不照搬 chmod/chown。使用固定磁盘路径，避免用户映射网络盘和用户登录目录。

主要环境配置关系：

| 配置 | Windows 值或要求 |
| --- | --- |
| SPRING_DATASOURCE_URL | jdbc:postgresql://127.0.0.1:5432/smart_patch_panel |
| SPRING_REDIS_HOST / SPRING_REDIS_PORT | 127.0.0.1 / 6379，并设置实际认证 |
| APP_UPLOAD_DIR | D:/SmartPatchPanel/data/uploads |
| CAD_CONVERTER_URL | http://127.0.0.1:8090 |
| CAD_UPLOAD_ROOT | 与 APP_UPLOAD_DIR 指向同一目录，注入 Python 服务 |
| PYTHONUTF8 / PYTHONIOENCODING | 1 / utf-8，确保转换子进程中文 JSON 与 UTF-8 读取一致 |
| APP_MQTT_BROKER_URI | 本机 tcp://127.0.0.1:1883，或实际 Broker 地址 |
| APP_CORS_ALLOWED_ORIGINS | 实际门户地址，包含使用的协议和端口 |
| LOGGING_FILE_PATH | D:/SmartPatchPanel/logs/backend |
| LOGGING_LEVEL_COM_SMARTPATCH_PANEL | INFO；不能仅设置 Compose 包装变量 BACKEND_LOG_LEVEL |
| JVM 参数 | -Duser.timezone=Asia/Shanghai -Dfile.encoding=UTF-8 |

CAD 采用既有 HTTP 模式。虽然 Backend embedded 模式写死 python3，但 HTTP 服务内使用 sys.executable 启动解析子进程，Windows 可以复用，不需要为了本次部署修改 Java 的 embedded 模式。Python 服务显式使用 --host 127.0.0.1，并继承 UTF-8 环境。

Windows 原生进程没有 Compose 中 CAD 的 2 GiB 内存/2 CPU 限制。先保留现有两并发和 10 分钟超时，实测大 DXF 峰值并留足整机资源；若必须硬隔离，单独补充 Windows Job Object 等资源控制方案，不能把现有容器限制视为已迁移。

## 5. 网络和现场边界

- 浏览器到 Windows Web 入口：8088，或现场 TLS 端口。
- DTU 到 Mosquitto：实际 MQTT 监听端口；远端 DTU 使用 Windows 主机可达地址，不能使用 localhost。
- Backend 到交换机：UDP 161（SNMP）、TCP 22 或设备配置的 SSH 端口；更新交换机来源 IP ACL。
- Backend、CAD、数据库和缓存尽量只监听本机；防火墙按实际入站/出站方向配置。
- DTU 必须能从 firmware_url 下载文件；使用现场可达域名/IP 和实际端口，核验代理头或显式 publicBaseUrl。
- MQTT 的发现广播是 Broker Topic 广播，不需要替换成 Windows 局域网 UDP 广播。

## 6. 数据迁移与回退

全新部署使用现有 final-schema Flyway 正常初始化。迁移现有生产库时，先核对源版本、flyway_schema_history 和目标发布版本，使用 PostgreSQL 逻辑备份/恢复，不跨操作系统直接复制 PGDATA。

切换流程：预演恢复及离线验收 → 停止旧 Backend 写入和现场消费 → 最终数据库及上传文件备份 → 恢复 Windows → 校验关键台账、历史记录与文件 → 切换唯一 Backend/MQTT 接入 → 现场验收。

上传目录按原相对结构迁移；CAD、图片和固件 URL 继续使用 /uploads/...。保留对应加密秘密，特别是 APP_NMS_VCT_CREDENTIAL_KEY；核对启动 APP_MQTT_*，避免环境同步覆盖正确的数据库配置。

禁止新旧 Backend 同时连接正式现场并写入两个数据库，包括使用不同 MQTT client_id 的情况。测试阶段隔离正式 MQTT 和交换机自动采集。

回退需要同时协调数据库、上传文件、应用包和入口：新库尚无业务写入时可以退回冻结旧系统；一旦已有新写入，先评估并迁回增量，不能仅切回旧 JAR/旧库而丢失数据。主机重启或虚拟磁盘快照不替代逻辑备份和恢复演练。

## 7. 实施里程碑与验收

1. 确认目标 Windows 版本、是否物理机、资源规模、Memurai 授权及停机窗口；建立 Windows 配置和服务目录。
2. 部署 PostgreSQL/缓存/MQTT、Java/Python，复用同一 JAR/dist，完成文件 URI 兼容检查和 Caddy 路由配置。
3. 验证登录/改密、缓存查询和写后失效、图片上传下载、中文路径、DXF 解析/复核/发布、SSE/WebSocket、OTA 地址及权限行为。
4. 在维护窗口验证真实 MQTT REGISTER/状态/命令响应、SNMP、MAC/VCT，确认实际设备结果。
5. 完成无用户登录重启、自恢复、日志轮转、大文件峰值、数据备份/恢复与升级回退演练；同步 TASK_BOARD、部署功能文档、变更记录和回归清单。设计批准后新增相应 ADR。

单元测试或健康接口成功不能替代 Windows Service、PostgreSQL/Flyway、浏览器及现场设备验收。本轮只做源码与官方资料分析，未运行 Windows 部署或上述验收。

## 8. 官方依据（2026-09-08 查询）

- [PostgreSQL Windows 安装包](https://www.postgresql.org/download/windows/)：原生安装路径。
- [Mosquitto Windows 服务说明](https://github.com/eclipse-mosquitto/mosquitto/blob/master/README-windows.txt)：原生服务运行。
- [Redis 官方 Memurai 原生 Windows 说明](https://redis.io/tutorials/howtos/how-to-run-redis-on-windows-natively-with-memurai/)：Redis 协议兼容选项。
- [Memurai 版本用途与限制](https://www.memurai.com/get-memurai)：生产版与开发版区别。
- [Nginx Windows 官方限制](https://nginx.org/en/docs/windows.html)：beta、worker 及运行方式限制。
- [Caddy 服务运行](https://caddyserver.com/docs/running)与[反向代理](https://caddyserver.com/docs/caddyfile/directives/reverse_proxy)：Windows 服务、SSE/WebSocket 等行为。
- [WinSW](https://github.com/winsw/winsw)：可执行程序的 Windows Service 托管。
