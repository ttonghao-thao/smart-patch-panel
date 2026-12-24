# Compose 环境变量配置手册

与 [.env.example](../.env.example) 同序。表中为复制示例后的值，缺省回退以 [Compose](../docker-compose.yml) 为准。部署及 Trap 网络设置见[部署手册](DEPLOYMENT.md#trap)。同名 shell 变量优先。布尔值用 `true` 或 `false`，时长保留单位，标为秒、毫秒、字节的数字只填数值。路径相对 Compose 项目目录解析。

升级时保留原环境文件和密钥，仅对照补齐所需项。旧 `APP_NMS_CORRELATION_FIXED_DELAY_MS` 没有调度消费者，已移除，可从旧配置删除。修改后用部署脚本重建，单纯 restart 不会加载新的环境变量。

## 首次部署必填

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `JWT_SECRET` | 留空 | JWT 签名密钥，使用独立随机值，至少 32 字节，轮换会使旧令牌失效 |
| `POSTGRES_PASSWORD` | 留空 | PostgreSQL 初始化密码，使用独立强密码，已有库需先同步修改数据库账号 |
| `APP_BOOTSTRAP_ADMIN_PASSWORD` | 留空 | 初始管理员密码，启用初始化时至少 8 字符，建议随机长密码，已有 admin 不会重置 |

## 登录与浏览器访问

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_BOOTSTRAP_ADMIN_ENABLED` | `true` | 是否在缺少 admin 时创建账号，已有管理员后可关闭 |
| `APP_BOOTSTRAP_ADMIN_PASSWORD_CHANGE_REQUIRED` | `true` | 是否强制新管理员首次改密，生产保留 true |
| `JWT_EXPIRATION_MS` | `604800000` | 令牌有效毫秒数，示例为 7 天，公共工作站宜缩短 |
| `APP_SECURITY_USER_CACHE_TTL` | `15s` | 用户信息缓存时长，权限变化要求快速生效时缩短 |
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:8088` | 允许的浏览器 Origin，逗号分隔，生产仅保留实际协议、域名和端口 |

## 访问端口与数据库

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `NGINX_HTTP_PORT` | `8088` | Nginx 宿主 HTTP 端口，按反向代理或防火墙调整 |
| `BACKEND_BIND_ADDRESS` | `127.0.0.1` | Backend 宿主绑定地址，默认只供本机诊断 |
| `BACKEND_HTTP_PORT` | `8080` | Backend 宿主端口，冲突时调整，容器仍用 8080 |
| `POSTGRES_DB` | `smart_patch_panel` | 初始化数据库名，已有数据时保留原名 |
| `POSTGRES_USER` | `smart_patch` | 初始化数据库用户，已有库按实际账号填写 |
| `POSTGRES_BIND_ADDRESS` | `127.0.0.1` | PostgreSQL 宿主绑定地址，建议仅回环 |
| `POSTGRES_PORT` | `5432` | PostgreSQL 宿主端口，冲突时调整，容器仍用 5432 |
| `REDIS_BIND_ADDRESS` | `127.0.0.1` | Redis 宿主绑定地址，保持回环并隔离未授权访问 |
| `REDIS_PORT` | `6379` | Redis 宿主端口，冲突时调整，容器仍用 6379 |

## 运行、镜像和日志

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_TIME_ZONE` | `Asia/Shanghai` | 容器及 JVM 的 IANA 时区，统一设置，已有墙上时间数据切换前先迁移 |
| `APP_BUILD_VERSION` | 留空 | 构建标识，留空让部署脚本从 Git 或源码包读取 |
| `BACKEND_IMAGE` | `smart-patch-panel-backend:latest` | 后端镜像标签，发布时使用可追溯的版本标签 |
| `FRONTEND_IMAGE` | `smart-patch-panel-frontend:latest` | 前端镜像标签，与后端同版本构建 |
| `CAD_CONVERTER_IMAGE` | `smart-patch-panel-cad-converter:latest` | 转换器镜像标签，与当前 CAD 契约配套构建 |
| `CAD_PIP_INDEX_URL` | `https://pypi.org/simple` | 仅用于 CAD 镜像构建。可填写可信的 HTTPS Python simple 索引，不能包含凭据。保留二进制包及哈希校验。 |
| `BACKEND_LOG_LEVEL` | `INFO` | 业务包日志级别，生产 INFO，临时 DEBUG 可能暴露 MQTT 载荷 |
| `BACKEND_LOGGING_FILE_PATH` | `/app/logs` | 后端容器内日志路径，与宿主挂载对应，建议保留 |
| `APP_UPLOAD_DIR` | `/app/uploads` | 后端和 CAD 容器共享上传路径，必须一致且可写 |

## 宿主持久化目录

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `HOST_POSTGRES_DATA_DIR` | `./data/postgres` | PostgreSQL 数据，使用可靠磁盘，按数据库备份流程备份 |
| `HOST_REDIS_DATA_DIR` | `./data/redis` | Redis 数据，预留持久化空间 |
| `HOST_UPLOAD_DIR` | `./data/uploads` | 上传文件，和数据库配套备份，保证后端及转换器可读写 |
| `HOST_BACKEND_LOG_DIR` | `./logs/backend` | 后端日志，设置磁盘告警和轮转 |
| `HOST_FRONTEND_LOG_DIR` | `./logs/frontend` | Nginx 日志，按访问量规划轮转 |

## MQTT

[独立服务模板](../mosquitto/.env.example) 复制到 mosquitto/.env。仅该子目录使用下表，路径相对 mosquitto 解析。

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_TIME_ZONE` | Asia/Shanghai | Broker 容器时区 |
| `MQTT_BIND_ADDRESS` | 0.0.0.0 | 匿名监听仅限隔离网，限定网卡时检查客户端可达性 |
| `MQTT_PORT` | 1883 | 宿主端口，内部固定 1883 |
| `HOST_MQTT_DATA_DIR` | ../data/mosquitto | 持久化目录 |
| `HOST_MQTT_LOG_DIR` | ../logs/mosquitto | 日志挂载目录，默认配置输出到 stdout |

根目录 .env 维护 SPP 客户端。默认 mosquitto 指向 Docker 宿主机，端口与 Broker 对齐，详见[迁移步骤](DEPLOYMENT.md#broker)。

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_MQTT_BROKER_URI` | `tcp://mosquitto:1883` | 后端连接 URI，支持 tcp/mqtt、ssl/mqtts、ws、wss，外部服务建议使用 TLS |
| `APP_MQTT_CLIENT_ID` | `smart-patch-panel-nms` | 客户端标识，同一 Broker 上必须唯一，避免互相踢线 |
| `APP_MQTT_USERNAME` | 留空 | 外部 Broker 用户名，按授权配置 |
| `APP_MQTT_PASSWORD` | 留空 | 外部 Broker 密码，和账号配对，限制环境文件读取权限 |
| `APP_MQTT_ROOT_TOPIC` | `线架系统` | MQTT 根主题，须与 DTU 一致，保留中文编码 |
| `APP_MQTT_DEFAULT_CUSTOMER_ID` | `CUST_001` | 默认客户标识，按现场租户填写，显式留空表示不限定单一租户 |
| `APP_MQTT_QOS` | `1` | 消息 QoS，可选 0、1、2，建议 1 并核对设备支持 |

## SNMP 主动采集

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_CAPWAP_HOST` | 空 | 单个 AC 管理地址。默认关闭，独立于交换机轮询开关。仅用于授权管理网的 SNMP v2c UDP 161，需能读取 [RFC 5833](https://www.rfc-editor.org/rfc/rfc5833.html) 的 capwapBaseStationWtpId |
| `APP_CAPWAP_COMMUNITY` | 空 | AC 只读团体字，仅写入部署环境。地址已填而此项为空时提示配置不完整，不发送请求。沿用下方 SNMP 超时、重试及预算 |
| `APP_NMS_SNMP_ENABLED` | `false` | 周期轮询开关，先单台验证再开启，自动 Trap 复查依赖此开关 |
| `APP_NMS_LINK_WINDOW_SECONDS` | `10` | RFID 设备事件时钟与 Trap 接收时钟的前后窗口秒数，整数，最低按 1 执行。仅影响关联取证 |
| `APP_NMS_SNMP_FIXED_DELAY_MS` | `300000` | 默认轮询周期毫秒，最低按 30000 执行，单台周期优先 |
| `APP_NMS_SNMP_TIMEOUT_MS` | `3000` | 单次请求超时毫秒，实际限制在 250 至 10000，按管理网延迟设置 |
| `APP_NMS_SNMP_RETRIES` | `1` | 超时重试次数，范围 0 至 3，0 表示不重试，增加会延长故障等待 |
| `APP_NMS_SNMP_BUDGET_MS` | `90000` | 遍历预算毫秒，最低 5000，按大表耗时调整，发下一次 GETNEXT 前检查 |
| `APP_NMS_SNMP_OFFLINE_THRESHOLD` | `3` | 连续不可达判离线次数，按轮询周期评估发现延迟 |
| `APP_NMS_SNMP_EXTRA_SECONDS` | `60` | 追加复查距上次采集的最短秒数，最低按 10 秒执行，限制突发负载 |

## Trap 接收

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `COMPOSE_FILE` | 默认注释 | Linux 启用映射才填 `docker-compose.yml:compose.trap.yml`，已有覆盖文件须合并保留 |
| `APP_NMS_TRAP_HOST_IP` | 留空 | 仅 [Trap 覆盖文件](../compose.trap.yml) 使用，填宿主机管理网 IPv4，禁止通配或公网地址 |
| `APP_NMS_TRAP_BIND` | 原生部署留空关闭 | 原生进程可填管理网私有 IP 或回环地址。Compose 覆盖文件自动设为 container，用户无需设置 |
| `APP_NMS_TRAP_PORT` | `1162` | 监听 UDP 端口，建议保留 1162，设备指向映射后的宿主端口 |
| `APP_NMS_TRAP_RATE` | `100` | 每秒全局接收上限，超限丢弃，按峰值和数据库吞吐调整 |
| `APP_NMS_TRAP_DEDUP` | `10` | 去重秒数，0 关闭合并，逐包明细仍保存 |
| `APP_NMS_TRAP_WINDOW` | `300` | 列表聚合桶秒数，建议 300，只影响展示 |
| `APP_NMS_TRAP_DELAY` | `10` | 已知事件复查延迟秒数，至少 1 秒，实际时间还受轮询调度影响 |
| `APP_NMS_TRAP_PRIVATE_OIDS` | 留空 | 可选的私有通知精确分类映射，默认留空，仅在核实厂商定义后填写，见部署手册 |

## 告警、时效与历史

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_NMS_RULES_REPEAT_SECONDS` | `300` | 同键同类通知抑制秒数，按值班通知频率调整 |
| `APP_NMS_RULES_DOWN_SECONDS` | `30` | 重要端口持续 Down 秒数，至少两次有效观测，结合采集周期配置 |
| `APP_NMS_RULES_CHANGES` | `6` | 五分钟内端口变化次数阈值，按采样频率调整 |
| `APP_NMS_RULES_UTILIZATION` | `85` | 带宽利用率阈值，填百分数 1 至 100，根据链路容量调整 |
| `APP_NMS_RULES_BUSY_SECONDS` | `900` | 高利用率持续秒数，建议跨多个采样周期 |
| `APP_NMS_RULES_ERRORS_PER_SEC` | `1` | 每秒错误增量阈值，按链路质量基线调整 |
| `APP_PORT_OVERVIEW_SNMP_STALE_AFTER` | `5m` | 端口总览 SNMP 诊断有效时长，建议覆盖轮询周期及正常抖动 |
| `APP_LINK_VERIFICATION_PANEL_STALE_AFTER` | `5m` | 配线架 RFID 核验有效时长，按实际成功上报间隔留余量 |
| `APP_NMS_METRICS_DAYS` | `30` | 交换机指标、端口样本和面板变化保留天数，按采样规模估算空间 |
| `APP_NMS_TRAP_DAYS` | `30` | Trap 汇总和明细保留天数，原始参数可能敏感，按容量与审计要求缩短 |
| `APP_NMS_MAC_DAYS` | `30` | MAC 快照保留天数，清理保留最近成功样本，按排障窗口调整 |

## VCT

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_NMS_VCT_CREDENTIAL_KEY` | 留空 | SSH / Telnet 密码 AES-GCM 密钥，Base64 编码的 32 字节随机值，使用 openssl rand -base64 32，切勿随意轮换 |
| `APP_NMS_VCT_MAX_OUTPUT_CHARS` | `50000` | VCT 命令输出字符上限，按设备输出规模调整 |

## 普通上传与 Excel 导入

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `APP_UPLOAD_MAX_FILE_SIZE_BYTES` | `20971520` | 普通文件上限字节，示例为 20 MiB，同时受网关及 Spring 限制 |
| `APP_FIRMWARE_MAX_FILE_SIZE_BYTES` | `67108864` | DTU 固件包（`.tar.gz`）单独上限字节，示例为 64 MiB；超过返回 400 且不落盘，仍受网关及 Spring 的 256 MB 限制 |
| `APP_IMPORT_PREVIEW_TTL` | `30m` | 预览有效时长，按人工确认时间调整 |
| `APP_IMPORT_PREVIEW_MAX_ENTRIES` | `100` | 进程内预览缓存条目上限，内存紧张时降低 |
| `APP_IMPORT_PREVIEW_MAX_ROWS` | `50000` | 预览行数限制，按内存预算控制大表 |
| `APP_IMPORT_PREVIEW_CLEANUP_DELAY_MS` | `60000` | 过期预览清理间隔毫秒，保留默认可每分钟清理 |

## CAD 转换

| 变量 | 示例值 | 作用与配置建议 |
|---|---|---|
| `CAD_CONVERTER_URL` | `http://cad-converter:8090` | 后端访问转换器的内网 URL，Compose 内保留服务名 |
| `CAD_IMPORT_MAX_FILE_SIZE_BYTES` | `268435456` | CAD 上传上限字节，默认 256 MiB，勿单独调高 |
| `CAD_IMPORT_QUEUE_CAPACITY` | `20` | 等待队列容量，计算并发为 1，控制排队时间 |
| `CAD_PARSE_TIMEOUT_SECONDS` | `600` | 解析超时秒数，为后端 660 秒读取超时预留余量 |
| `CAD_MAX_WORK_DIR_MB` | `2048` | 每任务工作目录上限 MiB，按临时磁盘容量调整 |
| `CAD_MAX_PROCESS_MEMORY_MB` | `3584` | 进程组内存保护值 MiB，低于容器内存上限并预留系统开销 |
| `CAD_CONVERTER_MEMORY_LIMIT` | `8g` | 转换器容器内存上限，按主机余量配置，给数据库和后端留空间 |
| `CAD_CONVERTER_CPUS` | `4` | 转换器 CPU 上限，按主机核数与并发负载调整 |

## 接入设备只读采集

`APP_ACCESS_CREDENTIAL_KEY` 默认留空，无法写入采集配置。启用时用 `openssl rand -base64 32` 生成一次，独立备份，所有实例保持一致。更换或丢失后需重新填写团体字。仅允许受信管理网使用 SNMP v2c。重启后在设备管理的接入设备入口逐台配置。一个地址只启用一个来源。由全局 AC 迁移时先停用同址 APP_CAPWAP_HOST 与 APP_CAPWAP_COMMUNITY 并重建后端，核对新源有效记录。回退先停新来源，再恢复原全局参数。采集任务和状态见[接口说明](INTERFACES.md#v23-信息点接入)。
