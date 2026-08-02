# Decisions

## Current Decisions Summary

- GitHub 仓库是 Mac 与 Windows 两台开发设备之间唯一的项目同步来源；Codex 对话、本地 `.env`、数据库、上传文件和运行目录不视为已同步的项目记忆。`smart-patch-panel` 是统一的本地仓库根目录，禁止再嵌套 `thao`；重新克隆时必须显式指定目标目录。
- Windows 开发基线为 JDK 17、Maven 3 和兼容锁文件的 Node.js/npm；Docker 只用于按需基础设施或部署，不是本地编译和单元测试前置条件。
- Docker Compose 服务统一使用 `APP_TIME_ZONE` 指定 IANA 时区，默认 `Asia/Shanghai`；Backend JVM 必须使用相同时区显示日志。该设置只影响本地时间展示，协议 `timestamp` 仍为 UTC Unix 毫秒。详见 ADR-007。
- `docs/PROJECT_CORE.md` 是跨设备开发的核心入口；稳定约束写入该文件或 `AGENTS.md`，架构/产品决定写入本文件，完成记录和当前验证写入 `docs/TASK_BOARD.md`。
- 项目知识按四层维护：`docs/features/` 保存当前功能，`docs/changes/` 保存每次变化，`docs/decisions/` 保存长期决定，`docs/regression/` 保存高风险回归；README、核心文档、决策摘要和任务板只承担入口或近期摘要。详见 ADR-002。
- GitHub 是多人多终端协作的唯一共享事实源；并行工作必须使用独立分支和 Pull Request，直接修改 `main` 仅限明确串行的单终端工作。详见 ADR-001 和 `CONTRIBUTING.md`。
- 设备切换前必须提交并推送当前工作，切换后的设备必须先执行 `git pull --ff-only`；禁止两台设备在未同步的情况下同时直接修改 `main`。
- 核心功能和 MQTT 协议约束以 `docs/线架系统功能需求与MQTT协议设计.md` 为准。
- Backend 业务包 `com.smartpatch.panel` 默认日志级别为 DEBUG，第三方框架根日志保持 INFO；MQTT 上下行 DEBUG 日志记录完整 JSON 以满足当前调试追踪，生产部署必须通过 `BACKEND_LOG_LEVEL=INFO` 关闭完整报文日志。
- 【设备型号管理】是 `device_models` 型号主数据，只保存型号、类型、品牌、端口数量、样张和 U 高度，不保存设备名称；设备名称和设备编号属于机柜中的 `devices` 实例，均必填且最长 32 个字符。【设备端口管理】只为已存在的型号维护样张、端口数量和坐标，不展示设备名称。详见 ADR-008。
- 【系统配置】通过专用 `/api/system/mqtt-configs` 接口维护 MQTT 客户端；后端每次启动先将 `APP_MQTT_*` 同步到默认数据库配置，再由数据库配置驱动运行连接。客户端 ID 以环境变量为准、大小写不敏感唯一且不可编辑；Broker、用户、密码、根 Topic、选填的租户 ID 和启用状态可编辑并触发连接重载。MQTT 配置的空租户在数据库保存为 `NULL`，表示连接不绑定单一租户；7.14 发现广播以空字符串表示所有租户，但 DTU 业务身份和定向控制仍必须使用具体 `customer_id + dtu_id`。租户类型不再作为门户字段，数据库内部值自动维护。
- 账号角色本期仅保留固定超级管理员 `admin` 和普通管理员 `ADMIN`；普通管理员由超级管理员维护，`SUPER_ADMIN` 继承当前 `ADMIN/OPERATOR` 能力，本期不做分权分域。
- JWT 认证不得长期只信任令牌中的角色和账号状态；Backend 使用默认 15 秒的进程内用户详情短缓存，并在用户新增、编辑/启停、重置密码、删除及本人改密成功后按用户名立即失效。多实例之间最多容忍一个 TTL 窗口，详见 ADR-006。
- “工作台”固定包含“首页工作台”“DTU监控大屏”“综合运营大屏”三个入口；综合运营大屏采用“左右指标面板 + 中部单楼栋程序化 Three.js 数字孪生”布局，当前楼栋可切换，底部核心指标固定为 DTU 在线率；资产、DTU、配线架端口、信息点、活跃告警和最新事件统一从业务数据库实时聚合，禁止前端填充模拟运营数据。
- 综合运维大屏中的设备标识为 MQTT Topic 和信封中的 `dtu_id`，对应数据库 `dtu_controllers.code`；系统不存在 SN 码作为该页面设备标识。
- DTU 台账按 `record_source` 区分生命周期：Web/API 创建及迁移前记录为 `CUSTOM`，可在【DTU监控大屏】新增、更新、删除；带 7.14 `discovery_request_id` 的 REGISTER 将同一 DTU 单向标记为 `DISCOVERED`，前后端均禁止更新和删除。详见 ADR-003。
- MQTT 入站采用独立可靠收件箱：原始消息先提交，未知 DTU 消息按精确且大小写敏感的 `customer_id + dtu_id` 等待 REGISTER 后重放；绑定租户的运行配置拒绝非允许租户上行。`dtu_id` 不强制大写，但 Topic 与 Payload 及后续各类报文必须保持完全一致。发现广播记录请求、响应和超时。详见 ADR-004。
- MQTT Gateway 始终随 Backend 装配，不使用全局启停环境变量；运行时最多一条 Broker 配置启用，切换时事务性停用旧配置。租户范围只来自当前运行配置，空租户表示当前 Broker 下所有租户；内置 Mosquitto 仍由 `COMPOSE_PROFILES=mqtt-broker` 独立控制。详见 ADR-005。
- DTU 环境温度和湿度继续存储在 `dtu_env_readings`。
- DTU 状态报文中的 CPU、内存和硬件温度存储在 `dtu_status_metric_readings`，与环境传感器数据分表保存，避免硬件温度和环境温度语义混淆。
- DTU 状态指标和环境传感器历史数据只保留最近 7 天，由定时老化任务清理。
- 综合运维大屏的刷新动作通过后端发布 `QUERY_DTU_STATUS` 和 `QUERY_ENV_SENSOR`，下发 Topic 为 `线架系统/{customer_id}/dtu/{dtu_id}/control`。
- DTU 固件升级包由后端解析 ZIP 并校验 checksum，固件 `.bin` 存储为 `/uploads/firmware/*.bin` 形式的 HTTP/HTTPS 可下载地址；前端不能把浏览器临时 `blob:` 地址作为 `OTA_UPGRADE.firmware_url` 下发给 DTU。
- 【系统 > 固件升级】是 DTU OTA 的独立运维入口；设备列表必须复用【DTU监控大屏】的 `/api/ops-monitor/dtus`，以同一 `customer_id + dtu_id` 聚合 status/response，指令下发成功不等于最终升级成功。
- 【系统】一级菜单固定只展示【系统配置、设备品牌、设备型号管理、设备端口管理、固件升级、用户管理、邮件通知、帮助文档】；原【DTU 管理】与【通知事件】入口从菜单移除，但历史路由暂时保留以兼容已有链接。
- 【系统 > 帮助文档】为只读接口手册，完整展示 `docs/线架系统功能需求与MQTT协议设计.md`；前端发布副本 `frontend/public/docs/mqtt-protocol.md` 必须与协议源文件保持一致。
- 【资源台账】只保留单一【楼栋管理】入口，由原楼栋工作台统一管理楼栋、楼层、房间和楼层图标；楼层底图仅支持 JPG/JPEG/PNG，替换底图不得删除业务数据或图标坐标；房间只能是普通房间或配线间其中一种，普通房间、配线间和信息点图标都必须可拖动并持久化坐标。
- 楼栋户型图的标记上下文以资源树当前选中房间为唯一来源；普通房间和配线间都可包含多个信息点，但同一房间只能存在一个普通房间或配线间类型标记，禁止以切换标记类型绕过唯一性。
- 信息点以全局唯一的“信息点ID”为业务标识，字符集固定为英文字母、数字和短横线，不再存在“信息点名称”属性；主机名称作为独立可选资料保留。信息点位置必须关联既有楼栋、楼层和房间，房间类型由房间数据自动确定；可通过模板导入、信息点管理新增或楼栋地图落点三种方式创建。
- 楼栋地图双击信息点时，上部线路图只以静态链路数据展示“交换机—配线架—信息点”；没有静态链路时只展示通用设备标识，不显示任何推测的设备ID或端口。
- 机柜的直接归属对象是配线间，一个配线间可包含多个机柜，普通房间不得创建机柜；机柜内设备实例仅允许引用【设备型号管理】中的交换机、配线架或 DTU 型号，设备型号 U 高度作为上架占位的唯一来源。实例端口必须稳定关联型号端口，机柜坐标不得依赖数据库 ID 或插入顺序推断。
