# smart-patch-panel 项目核心文档

> 本文档是 Mac 与 Windows 两台设备使用 Codex 继续开发时的统一入口。它记录稳定的项目上下文、已实现能力、不可丢失的工程边界和设备切换流程。具体协议以 `线架系统功能需求与MQTT协议设计.md` 为准，完整运行说明以根目录 `README.md` 为准。

## 1. 唯一信息源与优先级

项目通过 GitHub 仓库 `git@github.com:ttonghao-thao/thao.git` 同步，默认分支为 `main`；本地仓库根目录统一命名为 `smart-patch-panel`，`backend`、`frontend`、`docs` 和 `.git` 直接位于根目录，不再嵌套 `thao`。同一个 Codex 账号不会自动让两台设备共享对话上下文或本地文件，因此任何影响后续开发的信息都必须提交到 Git。

发生信息冲突时按以下优先级判断：

1. `docs/线架系统功能需求与MQTT协议设计.md`：DTU、配线架、MQTT Topic、字段、状态机和控制指令的最高依据。
2. `docs/DECISIONS.md` 的 `Current Decisions Summary`：已经确认的架构和产品决定。
3. `AGENTS.md`：Codex 在本项目中的工作流程和验证约束。
4. 本文档：跨设备协作入口、当前系统边界和模块索引。
5. `README.md`：已实现功能、接口、配置、运行和部署说明。
6. `docs/FEATURES.md` 与 `docs/features/`：当前功能事实和模块边界。
7. `docs/changes/`、`docs/decisions/`、`docs/regression/`：单次变更、长期决定和重点回归。
8. `docs/TASK_BOARD.md`：近期完成项、修复记录和已经执行的验证。
9. `docs/superpowers/`：历史设计和实施过程，仅在当前任务相关时查阅，不能覆盖上述已确认规则。

功能工作簿 `docs/smart-patch-panel功能描述表-v1.xlsx` 和 `docs/smart-patch-panel功能描述表-all.xlsx` 是辅助清单，不替代源码和上述 Markdown 文档。

## 2. 两台设备之间同步什么

Git 会同步：

- 前后端源码、测试、数据库迁移、Docker 配置和脚本。
- `AGENTS.md`、README、核心协议、项目决策、任务板和本文档。
- 已明确纳入版本控制的模板与功能清单。

Git 不会同步：

- Codex 任务/聊天历史和某台设备上的临时上下文。
- `.env`、密码、Token、证书、SSH 私钥等敏感配置。
- `node_modules`、Maven 缓存、构建产物和 IDE 配置。
- `data/`、`uploads/`、`logs/`、本地 PostgreSQL/Redis/MinIO/MQTT 数据。
- 浏览器登录状态和本地运行中的服务状态。

因此，新的业务约束不能只留在 Codex 对话里；数据库结构变化必须通过运行中的 Flyway 基线/迁移脚本交付；新环境变量必须同步更新 `.env.example` 和 README；本地测试数据如需共享，应使用迁移、种子脚本或脱敏样例。

## 3. 设备切换标准流程

### 3.1 新设备首次接入

Mac 和 Windows 分别配置自己的 GitHub SSH key；私钥只保存在本机，不能通过仓库复制。随后执行：

```text
git clone git@github.com:ttonghao-thao/thao.git smart-patch-panel
cd smart-patch-panel
git status --short --branch
git log -1 --oneline
```

根据 `.env.example` 在本机创建 `.env`，再按 README 安装依赖；Windows 工具链和权限处理见 `docs/WINDOWS_SETUP.md`。Docker 只在需要完整本地基础设施或部署时按需安装，不是编译和单元测试前置条件。不要把另一台设备的 `.env`、数据库目录或 SSH 私钥直接提交到 Git。

### 3.2 开始编码前

Mac（zsh）和 Windows（PowerShell）均在仓库根目录执行：

```text
git status --short --branch
git fetch origin
git pull --ff-only origin main
git log -1 --oneline
```

只有在工作区干净且本地 `main` 已与 `origin/main` 同步后才开始新任务。若存在未提交改动，先确认改动来源并完成提交，不能用覆盖或强制拉取丢弃另一台设备的工作。

每个任务开始时，Codex 必须先读取 `AGENTS.md`、本文档、核心协议相关章节、当前决策摘要、任务板、功能索引和相关回归清单，再检查对应源码调用链。

### 3.3 结束编码或准备换设备前

```text
git status --short
git diff --check
git add <本次任务文件>
git commit -m "简短且明确的提交说明"
git push origin main
git status --short --branch
```

推送后确认本地显示 `main...origin/main` 且没有未提交文件。另一台设备必须重新执行开始编码前的四条命令。

同一时间只允许一台设备直接修改 `main`。确实需要两台设备并行时，分别使用独立分支，完成验证后再合并；不能让两台设备持有不同的未推送 `main` 改动。

### 3.4 每次交接必须落盘的信息

- 当前有效功能行为更新到 `docs/features/`，每次需求或修复建立 `docs/changes/` 独立记录。
- 高风险、跨模块或反复修改点更新到 `docs/regression/`。
- 已完成内容和验证结果摘要写入 `docs/TASK_BOARD.md`。
- 新的长期架构或产品决定建立 ADR，并更新 `docs/DECISIONS.md` 摘要。
- 核心模块、同步流程或稳定边界发生变化时更新本文档。
- MQTT Topic、字段或行为改变时必须先更新核心协议，再同步代码、README 和测试。
- 不确定或尚未完成的事项明确写为待办，不以 Codex 对话作为唯一记录。

具体多人协作、分支、Pull Request、Flyway 迁移和交接规则见根目录 `CONTRIBUTING.md`。多人或多终端并行时必须使用独立分支；直接修改 `main` 只适用于明确串行的单终端工作。

## 4. 当前工程基线

- 前端：Vue 3、TypeScript、Vite、Element Plus、Pinia、Vue Router。
- 后端：Spring Boot 3、Java 17、MyBatis-Plus、Spring Security、JWT、Flyway。
- 数据与基础设施：PostgreSQL、Redis、MinIO、Mosquitto、Docker Compose。
- 可视化：ECharts、Three.js、OpenLayers。
- 前端目录：`frontend/src/pages`、`frontend/src/components`、`frontend/src/api`、`frontend/src/router`。
- 后端目录：`backend/src/main/java/com/smartpatch/panel/controller`、`service`、`mqtt`、`nms`、`rack`、`resource`。
- 数据库运行基线：`backend/src/main/resources/db/final-schema/V1__final_schema.sql`。全新零数据环境启动时只扫描该目录；首次发布后只可在该目录追加递增 Flyway migration，不能依赖手工修改数据库。`backend/src/main/resources/db/migration` 是 V1～V44 历史演进参考，不参与运行，也不能作为旧库升级方案。
- 前端锁文件：`frontend/package-lock.json`，安装依赖优先使用 `npm ci`。

## 5. 已实现功能与模块入口

| 模块 | 当前已实现能力 | 主要代码入口 |
| --- | --- | --- |
| 账号与系统配置 | 固定超级管理员 admin、普通管理员、首次改密、CORS、上传限制、启动时同步环境变量且支持联通性测试的 MQTT 客户端配置、7.10 控制接口测试，以及完整接口帮助文档 | Security、用户与系统配置 controller/page、`/system/control-interface-test`、`/system/help` |
| 楼栋资源 | 楼栋、楼层、房间、户型图标记、信息点、二维码、导入导出和扫码巡检 | `backend/.../resource`、`frontend/src/pages` |
| 设备型号与端口 | 在设备型号管理中统一维护品牌、型号主数据、标准前面板、端口识别和坐标持久化 | `/system/device-info`、`DeviceModelManagementService`、`backend/.../rack` |
| 机柜工作台 | U 位安装校验、设备编辑、比例缩放、端口热区、规划链路联合核验、生产映射同步和实时更新 | `frontend/src/components/rack`、`backend/.../rack`、`NmsMappingSyncService` |
| NMS | 交换机、配线架、端口关联、SNMP、MAC、VCT、RS-485 拓扑、关联分析 | `backend/.../nms`、`service/snmp` |
| 智能跳线 | 连接、断开、移动、非法事件、静态/动态链路比对、告警和指令 | MQTT processor、NMS 服务、机柜页面 |
| 运维闭环 | SPP 运维、告警、工单和报表；运维健康不再作为产品页面 | 对应 controller/service/page |
| DTU 管理 | 注册/心跳、硬件与固件版本、环境、RS-485 和位置台账 | `/system/dtus`、`NmsDtuPortalController` |
| 固件升级 | 与监控大屏共用 DTU 身份、ZIP 解析校验、单台/批量 OTA、进度/响应/错误码闭环 | `/system/firmware-upgrade`、`NmsDtuPortalController` |
| 综合运维大屏 | DTU 选择、实时快照、状态指标、环境温湿度、7 天趋势和命令刷新 | `/system/ops-monitor`、`OpsMonitorController` |
| 综合运营大屏 | 单楼栋切换、程序化 3D 楼层/机柜、八类资产概览、与 DTU监控一致的在线状态、端口、告警和最新事件 | `/screen`、`ScreenController`、`OperationsDigitalTwin.vue` |

README 的“已实现功能”和“MQTT 接口与协议实现”是更完整的功能说明；任务板记录最新增量，不能仅根据历史设计稿判断实现状态。

## 6. 不可破坏的业务和架构边界

### 6.1 设备型号、端口识别与机柜

- `rackFrontImageUrl` 是机柜统一使用的前面板图；标准宽度为1000像素，高度为 `120 × u_height`，当前产品只允许1U `1000x120`和2U `1000x240`，数据库保留更高U位的结构能力。
- 端口坐标统一为 `xRatio`、`yRatio`、`widthRatio`、`heightRatio`，范围 `0~1`。
- 端口识别页和机柜页不能共用图片 CSS：识别页等比例不变形，机柜页随 U 位同比例缩放。
- 机柜端口 overlay 必须与图片位于同一个设备图片容器，并使用比例坐标；链路线基于当前端口 DOM 中心点重新计算。
- `device_models` 只描述型号、类型、品牌、端口数量、样张和 U 高度，不保存设备实例名称；交换机、DTU、配线架、理线架上架实例也不保存设备名称或别名，只使用区分大小写、全局唯一且最长 32 字符的 `devices.device_id` 业务设备ID。数据库 `devices.id` 只用于内部关联。
- 型号与型号端口只允许在【设备型号管理】同一工作台完成：新增先写入 `DRAFT`；理线架上传或选择对应高度样张、提交空端口列表即可 `READY`，内置 `CABLE-1U` 仅提供1U样张，2U需上传。其他设备新增时的端口数量只是草稿预设且不得限制识别数量；识别仅生成 `save=false` 预览，样张与全部已确认端口经一次事务保存后，以确认列表数量更新 `port_count` 并转为 `READY`。下游设备创建、型号分配和上架候选不得使用 `DRAFT`。重复识别和端口同步必须保留仍对应的 `device_model_ports.id` 与实例 `ports.id`。
- 设备 U 高度只来自设备型号主数据。DTU、配线架只能由 MQTT 同步创建，设备管理补齐同类型型号和可选 IP；配线架 IP 只是页面一致性的资产资料，不参与 MQTT。配线架型号以 DTU 的组级默认型号统一维护，批量更新活动子设备，后续 MQTT 新配线架自动继承；不允许单台配线架改型号。交换机可手工创建且必须提供 SNMP 版本和团体字；理线架 `CABLE_MANAGER` 可手工创建，仅按型号1U/2U占位，无端口及网络配置。机柜空 U 位只选择已有、已完善型号且未上架的设备。
- 设备实例端口必须通过 `ports.model_port_id` 稳定关联型号端口，机柜坐标优先按该关联读取，不得依赖数据库 ID 或实例端口插入顺序推断交换机端口位置。`ports.port_id` 是设备内唯一正整数端口序号，`ports.port_name` 是可读端口标识；`ports.id` 只用于内部关联。
- 机柜规划链路只允许交换机端口连接配线架端口，DTU 和配线架到配线架均不参与。`MANUAL` 可只创建两个空闲端口之间的链路，信息点可后续补充；`STATIC` 保持 18 列与信息点全部必填。两类来源共用真实资源、端口类型和占用校验；仅手动规划允许拖动端点，静态导入规划只读。规划链路由配线架 RFID 与规划交换机端口 SNMP 联合核验，连线按状态着色；不生成精确实际链路。楼栋信息点详情以静态链路为期望基线，只有对应规划的联合核验通过时显示绿色。详见 ADR-016。
- 系统不得创建默认 DTU、配线架、交换机、机柜、上架设备或信息点，也不得预填默认机柜编号；这些业务资产必须由用户操作或真实 MQTT REGISTER 按现场资源创建，内置设备型号模板不属于设备资产。

### 6.2 MQTT、DTU 与数据边界

- MQTT Broker 只负责传输；业务主数据、命令状态和历史记录保存在 PostgreSQL。
- Compose 内置 Mosquitto 是可选基础设施：`COMPOSE_PROFILES=mqtt-broker` 启动容器，留空则使用外部 Broker；Backend 中的 MQTT Gateway 始终加载。
- 前端不能直接连接 MQTT 或 DTU，所有查询和控制必须经过后端 API。
- `mqtt_client_configs.customer_id` 为选填；`NULL` 表示该 MQTT 连接不绑定单一租户，7.14 发现广播使用空字符串发现所有租户。该规则不改变业务数据的租户隔离。
- DTU 身份为 `customer_id + dtu_id`；综合运维大屏中的设备编号就是 `dtu_id`，不存在 SN 码。
- DTU 和配线架只能由 MQTT 同步创建；DTU监控大屏只读，型号、可选 IP 和安装位置在设备管理维护。历史未注册自定义 DTU 归档隐藏，详见 ADR-010。
- MQTT 历史、设备状态和指标查询必须按 `customer_id + dtu_id` 隔离。
- 运行时只允许一条 `mqtt_client_configs` 配置启用；启用新配置必须事务性停用旧配置。租户范围只取当前运行配置：绑定 `customer_id` 时仅允许该租户，为 `NULL` 时允许当前 Broker 下所有租户，不得汇总其他配置的租户。
- MQTT 入站原始消息必须先进入独立可靠收件箱；未知 DTU 上行按精确、大小写敏感的 `customer_id + dtu_id` 等待 REGISTER 后重放。绑定租户的 MQTT 配置必须拒绝其他租户上行；`dtu_id` 不强制大写，但 Topic、Payload 和后续所有报文格式必须完全一致。
- Backend 业务包 `com.smartpatch.panel` 默认使用 DEBUG，MQTT 主动发布和被动接收必须记录 Topic、QoS、retained/duplicate、消息大小及完整 JSON；第三方根日志保持 INFO，可通过 `BACKEND_LOG_LEVEL` 覆盖。完整 Payload 仅用于当前调试阶段，生产环境必须降为 INFO。
- 综合运维大屏刷新下发 `QUERY_DTU_STATUS` 和 `QUERY_ENV_SENSOR`，并展示后端返回的真实命令号。
- 【系统 > 控制接口测试】只支持 7.10 中除 `OTA_UPGRADE` 外的八种命令。页面 DTU、配线架和端口必须来自未归档 REGISTER 台账、`dtu_panels` 和真实端口记录，后端必须复核归属；`OTA_UPGRADE` 继续只由固件升级页面处理。
- 生产映射同步从【资源台账 > 机柜管理 > 规划链路】进入：管理员可基于当前 RFID UID 下发单端口 `SYNC_PORT_MAPPING`、清除期望映射，或按 DTU 下发 `SYNC_ALL_MAPPING`；状态必须经过 7.11 response 确认。控制接口测试菜单继续保留为协议联调工具，7.5/7.6/7.7/7.8 不自动建立期望映射。
- 7.10命令必须按协议逐条处理响应主题：只有标为 `response` 的命令走7.11；`READ_PANEL_STATUS`、`QUERY_JUMPER_STATUS`、`QUERY_ENV_SENSOR`、`QUERY_DTU_STATUS` 由对应状态主题完成。上行端口事件/状态先保存为配线架 RFID 原始观测；系统跳线只允许交换机端口到配线架端口，不得由两个配线架端口的 UID 推导实际链路。规划链路使用 RFID + SNMP 联合核验，详见 ADR-013、ADR-016。
- DTU监控大屏自动轮询只读取数据库：最新快照每 5 秒刷新，历史趋势每 60 秒刷新；切换 DTU 时加载两者，切换趋势范围只立即加载趋势，主动查询等待上报后再加载两者。
- OTA 通过 `OTA_UPGRADE` 下发；固件必须是后端可提供的 HTTP/HTTPS 地址，禁止使用浏览器 `blob:` URL。
- 固件升级页与 DTU监控大屏必须共同使用 `/api/ops-monitor/dtus` 中的 `customer_id + dtu_id`，不得建立另一套设备身份或前端假数据。
- 环境温湿度存入 `dtu_env_readings`；CPU、内存、硬件温度存入 `dtu_status_metric_readings`；两类历史数据保留最近 7 天。

### 6.3 权限与真实操作

- JWT 请求只短时缓存数据库用户详情，默认 TTL 为 15 秒；用户新增、编辑、启停、重置密码、删除和本人改密成功后必须立即清除相关用户名缓存，不得仅依赖 JWT 中的长期角色或账号状态。
- 【系统】一级菜单仅展示【系统配置、设备品牌、设备型号管理、控制接口测试、固件升级、用户管理、邮件通知、帮助文档】八个入口；历史设备端口路由重定向到设备型号管理，DTU 管理和通知事件路由仅保留兼容，不再显示为菜单。
- 【帮助文档】只读展示 `docs/线架系统功能需求与MQTT协议设计.md` 的完整接口定义；`frontend/public/docs/mqtt-protocol.md` 是其随前端发布的等内容副本，协议调整时必须同步更新。
- 新增菜单、页面和写操作按钮必须验证登录、角色、前端可见性、后端 `@PreAuthorize` 和接口结果。
- 【资源台账 > CAD图纸识别】只处理选择已有楼栋后的整栋多层 ASCII DXF。上传/解析只生成候选，`SUPER_ADMIN/ADMIN` 复核楼层、主户型图、房间和点位归属后一次事务发布；不得恢复通用 GIS/CAD 历史模块，不得从 CAD 自动创建楼栋或覆盖已有人工坐标。详见 ADR-028。
- 后台侧栏固定为 4 个业务分组、19 个主入口；【运维闭环】下包含【SPP 运维】【服务中心】【报表中心】。服务中心模块导航顺序固定为【指令管理、告警管理、工单管理】；指令管理是受 `SUPER_ADMIN/ADMIN/OPERATOR` 保护的只读生产查询页，汇总真实 DTU/交换机操作，不替代【系统 > 控制接口测试】下保留的测试指令记录。SPP 模块导航只保留交换机运维、真实 SNMP MAC 扫描、MAC 监控和 VCT。运维健康不再作为产品页面，历史路由重定向交换机运维；链路/空间扩展、巡检、智能分析、系统集成、核心闭环、高级台账和遗留批量运维已删除；信息点、静态链路和指令导出由正式业务页面承接；详见 ADR-019、ADR-022、ADR-024。
- 数据写接口返回失败时不得保留部分写入；包含新增后查询、批量写入或多条 SQL 的提交链必须使用事务，前端只能在真实 HTTP 401 时提示登录失效。
- 页面上的提交、刷新、发现、升级、删除等按钮必须调用真实后端接口，不能使用假数据或只显示“成功”。
- VCT 必须使用 ADR-025 的受控 CLI/SSH 厂商适配器和异步任务，不得再按 MIB 文本声明生成固定正常结果。SSH 密码只以 AES-GCM 密文入库，主机密钥固定校验 SHA-256 指纹；任务请求成功不等于检测完成，且执行前必须确认目标电口可能短暂中断。
- 后端接口成功不等于 DTU 命令执行成功；需要保留命令号，并通过 MQTT response/status 闭环确认结果。

## 7. Mac 与 Windows 环境约定

- 仓库文本由 `.gitattributes` 统一为 LF；Windows 的 `.bat`、`.cmd`、`.ps1` 使用 CRLF。不要让编辑器批量重写全仓库换行。
- Mac 可直接使用 `scripts/*.sh`。Windows 推荐通过 Git Bash 或 WSL 运行 Shell 脚本；纯 PowerShell 环境按 README 和 `docs/WINDOWS_SETUP.md` 中的 Maven、npm 命令执行，Docker Compose 仅在已安装且确有基础设施需求时使用。
- 两台设备分别从 `.env.example` 创建自己的 `.env`，不要提交真实密码、IP、Token 或证书。
- Java 使用 17，Maven 使用稳定的 3.x 版本，Node.js/npm 版本应保持兼容 `frontend/package-lock.json`；版本升级属于独立任务，不能在普通功能开发中顺手升级。
- 本地数据库和上传文件不随 Git 同步。需要复现实例数据时使用 migration、导入模板或脱敏数据包。

## 8. 验证基线

后端完整测试：

```text
cd backend
mvn test
```

前端完整测试与构建：

```text
cd frontend
npm ci
npm test
npm run build
```

涉及 DTU/MQTT 时优先检查：

- `MqttMessageProcessorTest`
- `CommandMqttServiceTest`
- `NmsDtuPortalControllerTest`
- `OpsMonitorControllerTest`
- `dtuFirmware.test.ts`
- `opsMonitor.test.ts`

仅修改 Markdown 文档时至少执行 `git diff --check` 并检查文档引用；修改 Docker 配置时增加 `docker compose config`；修改数据库时检查运行目录的 Flyway 版本顺序、最终基线不含历史演进语句，并运行后端测试。

仓库资料、敏感文件、Flyway 版本和协议发布副本统一检查：

```text
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/check-repository-governance.ps1
```

## 9. Codex 每次任务的最小交付格式

任务开始前：说明需求理解、已读取文档、影响模块和实施计划。

任务完成后必须说明：

1. 修改了什么以及为什么。
2. 主要影响文件或模块。
3. 执行了哪些测试、构建或运行验证。
4. 未验证内容、剩余风险或待办事项。
5. 是否已更新任务板；只有新决定出现时才更新决策文档。

切换设备前，最后再确认一次：代码已提交、提交已推送、工作区干净、任务板已更新、没有关键结论只存在于当前 Codex 对话中。
