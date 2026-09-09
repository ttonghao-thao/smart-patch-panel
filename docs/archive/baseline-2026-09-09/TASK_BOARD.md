# Task Board

## Done

- 2026-09-07: 修复 CAD 识别部署回归：独立转换器请求显式携带 JSON `Content-Length`，避免未超过 256 MiB 的 DXF 被内部 64 KiB 参数保护误判；失败保留已到达的解析进度并提取转换器业务错误。任务详情支持“查看/收起”，重新解析增加 loading、错误反馈、列表立即刷新和后续轮询。Backend 414 项、Frontend 136 项与构建、Converter 12 项通过；实际 23.66 MiB DXF HTTP 转换得到 5 层/10 图/553 点位。部署浏览器和容器内 Backend→converter 链路仍待复验，详见 [变更记录](../../changes/2026-09-07-cad-import-retry-and-converter-request.md)。

- 2026-09-07: 完成 CAD P0/P1 优化：追加 V16，解析批次/复核版本保护，多图保留及地下层标题修正，属性块来源、三点坐标配准、确认阻断、重复合并、图上纠错及人工图框重解析。Backend 411 项、Frontend 136 项与构建、Converter 12 项及实际 HTTP 样例通过；真实 PostgreSQL/Flyway、容器与浏览器验收待部署执行。详见 [变更记录](../../changes/2026-09-07-cad-recognition-hardening.md)。

- 2026-09-07: 修复 MQTT 首次连接失败后无法自动恢复：默认每 30 秒调度重试，保留运行中 Paho 自动重连，停止/配置切换与重试串行，恢复后自动订阅。后端全量测试通过；真实 Broker/DTU 故障恢复待部署验收。详见 [变更记录](../../changes/2026-09-07-mqtt-startup-retry.md)。

- 2026-09-06: 新增理线架 `CABLE_MANAGER` 无端口设备类型，支持1U/2U型号、手工资产增删改查、机柜真实样张及U位占用；内置1U `CABLE-1U.png` 和V15零端口默认型号，2U需上传样张。后端394项、前端136项测试、类型检查、生产构建和差异检查通过；真实PostgreSQL/Flyway、后端启动及浏览器验收待部署执行。详见 [变更记录](../../changes/2026-09-06-cable-manager-device-type.md)。

- 2026-08-29: 完成整栋多层 DXF 识别与楼栋资源发布：新增【资源台账 > CAD图纸识别】、256 MiB ASCII DXF 上传、异步任务状态、独立转换器、递归块参照、图框/图签/楼层/专业图识别、SVG 缩放预览、楼层/房间/信息点候选复核、阻断校验、管理员权限、操作审计和事务发布；楼栋管理可直接选择 `[CAD]` SVG 并缩放，历史通用 GIS/CAD 模块不恢复。实际附件识别 AC1021/毫米、5 层、10 张专业图、553 个点位文字候选，二层 2 个异常候选原样进入复核；一层 SVG 已渲染为 PNG 人工检查，图框、文字和主体平面可见。Backend 全量 383 项通过；Frontend 18 个测试文件/133 项、`npx vue-tsc --noEmit` 和生产构建通过，保留既有 VueUse PURE 注释和大包体积警告；转换器 2 项单元测试、语法、实际附件转换、部署脚本语法和 `git diff --check` 通过。本机无 Docker，Compose 配置、真实 PostgreSQL/Flyway、共享卷/256 MiB 代理上传、浏览器权限/交互和事务发布仍待部署环境验收。

- 2026-08-23: 修复【机柜管理 > 链路台账】多处文案和操作被右边界裁切：右侧检查器按实际中文筛选/操作宽度由 360px 提升为 468px，机柜区与检查器最小总宽约束改由工作台整体承接；筛选框固定完整展示“全部核验状态/全部来源”，五个选中链路操作缩小间距后保持同一行，DTU 映射说明允许自然换行，移除检查器内部隐蔽横向滚动。前端 18 个测试文件/132 项、`npx vue-tsc --noEmit` 和生产构建通过；仅保留既有 VueUse PURE 注释及大包体积警告。部署浏览器视觉待发布环境验收。

- 2026-08-23: 完成【机柜管理】视图模式语义优化：原折叠已上架设备视图改名为默认“设备布局”，原完整 U 位立面改名为“显示机柜”，删除“只显示有设备 U 位”和折叠说明文案；管理员在设备布局和显示机柜选中设备后，均可从“当前对象”编辑或从机柜移除，双击编辑保持一致，空 U 位上架仅在显示机柜开放。未改变后端接口、资产保留语义、链路规划权限或数据模型。前端 18 个测试文件/131 项、`npx vue-tsc --noEmit` 和生产构建通过；仅保留既有 VueUse PURE 注释及大包体积警告。浏览器部署视觉、管理员/普通用户真实操作结果待发布环境验收。

- 2026-08-23: 完成【机柜管理】显示与映射操作优化：比例删除“适应高度”并默认标准，操作模式删除“查看”并默认设备布局，新增折叠空 U 位且保留真实编号/多 U 连续占位的紧凑模式；链路显示只保留全部/隐藏，规划中当前选中端口不再被占用态透明度压淡。DTU 全量映射改为带真实影响预检的“DTU 期望映射下发”，确认前展示全 DTU 配线架/端口、非空期望、空值清除、在线状态和当前机柜外范围，发布后仍等待 7.11 response；未改变 Schema、MQTT 协议、联合核验或管理员权限。后端 379 项、前端 18 个测试文件/131 项、类型检查、生产构建和 `git diff --check` 通过；真实 PostgreSQL、22U/37U/42U 浏览器视觉、管理员/非管理员交互及 MQTT Broker/DTU 7.11 现场闭环待部署环境验收。

- 2026-08-22: 完成【机柜管理】工作台与链路规划易用性优化：页面重构为机柜导航、机柜立面、对象/链路检查器三栏布局，增加查看/设备布局/链路规划模式和自适应高度总览；链路规划支持立面端点高亮选择、下拉兜底、可筛选紧凑台账与选中链路线联动。机柜列表补真实链路健康摘要，信息点补后端关键字搜索，删除机柜先展示真实影响；有 RFID 映射的链路支持等待 7.11 清除成功后再移除，或明确保留设备侧映射仅移除规划。未改变数据库 Schema、MQTT 协议、联合核验口径和角色权限；后端 377 项、前端 18 个测试文件/130 项、类型检查、生产构建和 `git diff --check` 通过，真实 PostgreSQL、浏览器、MQTT Broker/DTU 与 7.11 现场闭环待部署环境验收。

- 2026-08-22: 重构【系统 → 帮助文档 → 系统操作手册】操作路径：将初始化顺序统一为“系统通信配置 → 品牌与设备型号 → 空间与机柜”，并继续串联设备接入与上架、信息点、规划链路、端口管理、SPP运维和服务中心；补充角色职责、阶段完成标准、初始化检查、分角色操作、配置变更复核与常见问题，明确MQTT测试、配置保存、消息发布或任务创建均不等于现场执行成功。同步帮助文档契约测试、系统管理功能事实、帮助页回归清单和独立变更记录；前端测试、类型检查、生产构建与文档差异检查结果见本次变更记录，浏览器目录/搜索/窄屏视觉待运行环境人工验收。

- 2026-08-19: 分离交换机配置端口与 SNMP 观测接口：交换机运维离线仍展示型号生成的实例端口，并独立统计采集/绑定/未匹配接口；SNMP 新增 `ifType` 物理接口识别并移除 `IF_INDEX_EXACT`，MAC 策略改绑稳定实例端口，VCT 仅允许已唯一绑定且确认的物理电口。帮助文档新增【接口规范、系统操作手册】模块导航，旧地址兼容；操作手册覆盖当前生产操作闭环。后端全量 362 项、前端全量 18 个测试文件/130 项、`vue-tsc --noEmit`、生产构建和 `git diff --check` 通过；真实 PostgreSQL/Flyway、离线 24 口页面视觉、真实交换机 SNMP/接口命名、CLI/VCT 与现场链路验收待部署环境执行。

- 2026-08-19: 优化【SPP 运维 > MAC 监控】看板汇总区：活跃 MAC、未关闭事件、漂移类事件、超限事件、监控交换机和基线端口由无边界文本改为六张独立状态卡片，统一标题/数值层级、圆角边框和左侧状态色；宽屏单行六列，中屏三列、小屏两列/单列，监控交换机继续展示在线数/配置总数，不改变任何指标口径或后端数据。

- 2026-08-19: 优化【服务中心 > 指令管理】展示语义：表格正文、状态和指令号统一 14px，指令号不再使用偏小等宽字体；对象列和详情只展示真实目标，不再重复“DTU广播/交换机指令”等类型标签。详情将创建、发布、响应、完成合并为“时间记录”分段展示但保留四个独立事实和筛选维度。DTU 广播把“已响应/预期”修正为“响应进度：已响应/目标 DTU”，目标数明确为广播创建时该租户已注册且未归档的 MQTT DTU 快照，并展示成功/失败响应数；交换机审计没有目标数量，继续展示真实执行结果。

- 2026-08-19: 完成【端口管理】设备导航层级化：配线架按真实活动 DTU 归属折叠，交换机固定按机柜折叠且不提供“按规划关联 DTU”模式；交换机叶子仅展示由有效规划链路、活动配线架绑定和未归档 DTU 汇总的“规划关联”摘要。搜索覆盖设备、位置、DTU 归属与规划关联并自动展开命中路径，选择仍同步 URL `deviceId`。Backend 使用单次批量关联查询且不读取废弃 `actual_port_links`；自动化验证和部署环境待验项见本次变更记录。

- 2026-08-18: 优化【设备管理】表格单行展示：DTU 设备ID与租户合并为单行，配线架子行仅显示自身设备ID；型号列删除重复的组级型号状态，列名统一为“配线架”和“配置”；安装位置不再重复追加 U 位。三类主表均使用单行省略与悬浮完整值；依据浏览器截图复核后，关系表操作列增至 320px、交换机操作列增至 240px，并禁止按钮收缩，保证所有操作同一行完整展示。自动化验证结果见本次变更记录。

- 2026-08-18: 修复【系统配置】DTU批量配置广播租户ID“值仍存在但失焦后文字不可见”：租户下拉恢复标准 `v-model`，移除无效的最近值手动回填与单选 `reserve-keyword`，并用固定 240px flex 宽度防止同行参数把选择框压缩到只剩箭头；同步更新系统管理功能说明、回归清单和前端契约测试。自动化验证结果见本次变更记录。

- 2026-08-17: 修复【系统配置】DTU批量配置广播：移除标题左侧“控制”标签，标题统一为“DTU批量配置广播”；租户ID下拉改为受控更新，点击页面空白或组件发出空值更新时保持已选择的有效 `customer_id`。前端定向测试、类型检查、全量测试和生产构建结果见本次变更记录。

- 2026-08-17: 完成【楼栋管理/信息点管理】信息点标记闭环：删除选中信息点标记改走真实信息点删除接口并同步移除信息点台账，普通房间/配线间标记删除逻辑保持独立；信息点类型扩展为数据、语音、门禁、监控、AP、打印机、其他，后端/API 使用稳定编码并同步列表、地图详情、规划弹窗及 Excel 导入导出；移除【快速查询】侧栏菜单并保留历史路由兼容直达。`mvn -q test`、前端 16 个测试文件/121 项、`vue-tsc --noEmit`、生产构建及 `git diff --check` 已通过；真实数据库、浏览器权限和视觉验收待部署环境执行。

- 2026-08-17: 优化【系统配置】与【固件升级】页面：删除系统配置顶部重复的“配置 MQTT 客户端配置”组合标题，MQTT 配置操作列的测试/编辑/删除按钮等宽分布；租户下拉失焦后保持已选值；固件列表移除算法列、等待升级辅助文字和最近结果列，详情弹窗仍保留校验算法与 OTA 结果。新增前端回归契约；前端测试、类型检查、生产构建及浏览器视觉/真实 MQTT、DTU 验收结果见本次交付说明。

- 2026-08-16: 【机柜管理】三类已上架设备统一支持“从机柜移除”，只清理机柜/U位和本机柜规划链路，保留设备资产与端口；删除机柜也改为卸载设备而非删除资产。配线架上架/编辑新增真实控制 DTU 下拉框，当前机柜 DTU 优先并同步 `dtu_panels`/NMS 关系。`mvn -q test`、前端全量 16 个测试文件/118 项、`vue-tsc`、生产构建和 `git diff --check` 已通过；真实 PostgreSQL、MQTT 多 DTU、浏览器和现场验收待执行。

- 2026-08-16: 修复设备样张端口识别的固定横向裁剪：标准检测区由 `x=120..2050` 调整为覆盖完整面板有效宽度，物理1号/25号端口不再因贴近左侧被漏掉，右侧 Console、RS485、SFP/SFP+ 不再只识别半幅；辅助端口按右侧独立区或多行共同业务端口边界编号，DTU 中部 Console/SFP 不再误编号为普通端口。新增型号弹窗明确端口数量仅为草稿预设，识别结果不按预设截断，最终仍由“保存并完成型号”的确认列表更新 `port_count`。自动化验证与部署环境浏览器验收结果见本次交付说明。

- 2026-08-16: 【设备型号管理】补齐设备高度列、按类型+U高度过滤的四张默认样张和运维样张配置权限；上传图片由后端按型号高度强制拉伸为1U `1000×120`或2U `1000×240`。新增系统默认 `SW-2U`（系统默认品牌、交换机、48口、2U）和最终Schema V12，删除旧三张样张。端口识别算法保持不变并用四张新图回归；端口删除改为单行对象删除和服务端精确 `removed_port_ids` 契约，防止连带删除。自动化与部署验收结果见本次交付说明。

- 2026-08-14: 信息点管理与楼层图定位语义对齐：信息点管理可在未上传楼层图时独立新增；上传楼层图后既有未定位点自动分散落图，已有楼层图时新增点自动获得分散初始坐标并可拖动。两个菜单共用同一 `info_points`，信息点列表不增加定位状态列。自动化与浏览器验收结果以本次交付说明为准。

- 2026-08-14: 新增配线架 MQTT 不可变事件事实、EVENT/ALARM 关联和相邻端口 `SUSPECTED_MOVE` 证据、告警时间线与告警转工单幂等约束；告警中心和端口详情均可展示真实时间线。未新增任何 Mock Controller、页面或固定成功结果。自动化构建结果和真实 PostgreSQL/MQTT/DTU/邮件验收以本次交付说明为准。

- 2026-08-14: 完成【SPP 运维 > VCT 检测】CLI/SSH 真实执行：删除固定 `28.5m`/四线对正常模拟值，新增 Huawei VRP、H3C Comware、Cisco IOS 受控适配器、SSHJ 交互执行、AES-256-GCM 密码加密、SHA-256 主机指纹固定校验、连接测试、同交换机串行异步任务和中断恢复；页面改为真实交换机/电口选择、影响确认、任务轮询、四线对/长度/故障距离/原始回显。新增最终 Schema V10 和 ADR-025。后端全量 347 项、前端全量 117 项、`vue-tsc --noEmit`、生产构建及 `git diff --check` 通过；本机无 Docker，未执行 Compose 配置，真实 PostgreSQL/Flyway、目标交换机 SSH/固件/权限、浏览器视觉和现场维护窗口验收待执行。

- 2026-08-14: 完成【SPP 运维 > MAC 监控】真实基线与事件闭环：分析改用当前规划链路 `planned_port_links` 和信息点登记 MAC，记录 `MAC_NEW/MAC_CHANGE/MAC_MOVED/MAC_DRIFT/MAC_FLAPPING/MAC_OVER_LIMIT/MAC_LOST`，按交换机在线及采集新鲜度抑制丢失误报，增加自动恢复和操作员关闭；看板补充采集/分析时间、交换机覆盖和基线端口指标，时间线支持 MAC/类型/状态筛选。SNMP 扫描成功后自动触发分析；本次不修改 VCT 方案。后端定向测试、前端测试和类型检查通过；真实数据库、交换机 FDB 老化/聚合口和浏览器部署验收待执行。

- 2026-08-14: 修复交换机 SNMP 团体字保存后回显为空：设备管理读模型补回 `devices.snmp_community`，编辑弹窗可稳定回显并供 NMS SNMP 绑定复用。后台顶部标题改为模块内导航优先，SPP 运维主入口保持高亮，而交换机运维和 SNMP MAC 扫描分别显示当前页面标题。已补充功能/变更/回归记录与自动化覆盖；真实数据库、浏览器和 SNMP 设备验收待部署环境执行。

- 2026-08-14: 新建【服务中心 > 指令管理】只读生产查询页，服务中心模块导航顺序固定为指令管理、告警管理、工单管理。查询统一覆盖真实 DTU 下行、7.15 广播、7.14 发现和交换机发现/采集/VCT 审计，并支持位置、类型、状态、时间维度筛选；交换机发现/采集补写操作审计。原【系统 > 控制接口测试】保留并将“指令记录”明确为仅供协议联调的测试指令记录。新增 ADR-024、功能/变更/回归记录；自动化验证结果见本次交付说明，真实数据库、MQTT、SNMP 和浏览器验收待部署环境执行。

- 2026-08-13: 完成 7.15 DTU 批量配置广播页面对齐：移除单台验证和说明文案，改为按已注册 DTU 的非空 `customer_id` 选择租户并直接广播；后端增加租户选项接口和空/未注册租户拒绝，操作列调整为测试/编辑/删除单行展示。协议帮助副本、系统功能、回归清单和 ADR-023 已同步；自动化测试与真实 Broker/DTU、浏览器视觉验收待执行。

- 2026-08-13: 完成生产映射同步入口：机柜规划链路展示 DTU/RFID/期望映射和版本状态，管理员可单端口 `SYNC_PORT_MAPPING`（采用当前 UID或清除）或按 DTU `SYNC_ALL_MAPPING`，统一以 7.11 response 闭环并写入 `NMS_MAPPING_SYNC` 审计；【系统 > 控制接口测试】保留为协议联调工具。新增 ADR-021、功能/变更/回归记录。后端映射专项测试与编译、前端生产构建通过；真实 DTU/MQTT/浏览器验收待部署环境执行。

- 2026-08-13: 修复端口管理 SSE 客户端断线后的错误收尾：发送失败时移除失效连接并交由 Servlet 容器完成异步错误处理，不再重复调用 `completeWithError`；Spring Security 放行 `ASYNC/ERROR` 内部 dispatch，初始 SSE 请求仍要求登录。新增断线回归测试；定向及完整 Backend 测试通过，部署环境断线/重连验收待执行。

- 2026-08-13: 完成运维闭环菜单整合与交换机运维双表优化：将【SPP 运维】【服务中心】【报表中心】合并到【运维闭环】一级菜单，删除运维健康页面/菜单/Controller并保留内部健康记录；交换机运维改为当前交换机同时展示端口状态和MAC地址表，增加设备摘要、状态指标、空态与响应式布局。前端全量111项测试、`vue-tsc --noEmit`、生产构建和后端全量331项测试通过；浏览器视觉、真实 SNMP 和部署环境验收待执行。

- 2026-08-13: 删除遗留【批量运维】菜单、页面、`/phase2/imports` 路由和通用导入/模板接口；保留信息点 15 列 XLSX 导出、指令 CSV 导出、正式信息点/静态链路导入及二维码接口，数据库历史导入任务表不做破坏性删除。`mvn -q test`、前端全量 16 个测试文件/115 项、`vue-tsc --noEmit`、`npm run build` 和 `git diff --check` 通过；浏览器视觉、真实数据库和外部旧 API 访问审计未执行。
- 2026-08-13: 完成 P2 产品范围收敛与真实 SNMP MAC 扫描：侧栏由7组22项进一步收敛为6组20项，【NMS运维】更名【SPP运维】，删除链路工作台、GIS/CAD/3D/光缆、巡检、智能分析、系统集成、核心闭环和高级台账页面/API/资源注册；保留机柜规划与18列静态导入、RFID+SNMP联合核验、楼栋底图定位、告警工单和报表。SNMP扫描改为起止IPv4异步任务，只采集设备管理中显式配置v1/v2c与团体字的启用交换机，无响应和未配置IP不写结果；新增最终Schema V8、ADR-019、功能/变更/回归记录。后端331项、前端111项测试及前端生产构建通过；真实交换机、PostgreSQL迁移和浏览器部署验收待现场执行。
- 2026-08-13: 完成 P0 MQTT 数据正确性闭环：物理状态、合规状态和活动告警使用独立时钟；端口告警精确绑定统一配线架端口并保存完整证据；7.11 response 限定五种命令并校验租户/DTU/命令/original_msg_id；映射增加 PENDING/PUBLISHED/APPLIED/FAILED 和版本化确认；补齐端口、告警、response、CPU/内存的字段组合校验。
- 2026-08-13: 汇总核心规范实现与菜单审计，新增按需阅读的《线架系统功能完成与优化清单》；修正审计边界，第3、4、6章及8.1～8.2不再作为业务系统缺口，按P0数据正确性、P1业务闭环、P2菜单与历史模块收敛整理已完成项、待优化项和阶段验收条件。清单按当前 `main` 记录菜单已由8组47项收敛为7组22项，后续仅处理模块内Mock、重复CRUD和产品范围待确认页面；本次不修改协议、业务代码、数据库或页面。
- 2026-08-13: 【设备型号管理】明确端口数量语义：新增型号填写的是识别前预设值，型号列表只显示单一端口数量，不再显示“已配置数/预设数”；最终“保存并完成型号”以页面已确认端口列表为权威，在同一事务内将 `device_models.port_count` 更新为确认数量后转为 `READY`。识别 48 个端口可覆盖原 28 端口预设，端口 ID 稳定、版本冲突和实例端口同步规则保持不变。
- 2026-08-13: 后台菜单完成第一阶段清理与业务整合：侧栏由 8 组 47 项收敛为 7 组 22 项，NMS、链路、空间、服务、分析使用业务主入口和页面内导航，NMS 底层资源收纳到“高级台账”；批量运维保留在资源台账，指令记录与通知事件分别归入控制接口测试和邮件通知。原页面、真实 API 及历史路由保持兼容，`/alarms`、`/search` 归一到正式入口，指令记录路由与控制测试使用相同角色范围。新增 ADR-018、功能/变更/回归记录和菜单规模契约测试。
- 2026-08-13: 【端口管理】移除 SSE“实时连接/通知时间/最近变化”技术状态栏、底部实时刷新说明和端口刷新高亮；后台 SSE 认证、断线重连、事件合并及 REST 快照重读保持不变。收窄端口卡和详情标题的业务文本选择器，避免覆盖 Element Plus 深色状态标签文字，修复“空闲/错误”等状态底色与文字难以识别。
- 2026-08-12: 【设备型号管理】合并原【设备端口管理】：在同一页面完成品牌、类型、型号、样张、端口识别/编辑和最终保存，历史型号/端口路由统一重定向；新增 `DRAFT/READY` 与乐观版本，只有样张及声明数量一致的端口原子保存后才允许下游选择。识别保持上传目录与内置样张两条 JSON、`save=false`、120 秒超时，不改检测算法；重复识别保留型号端口 ID，实例端口换序采用事务内两阶段同步以保持端口/链路身份。新增最终 Schema V6、ADR-017、权限与后端事务回归；后端 326 项、前端 107 项测试及前端生产构建通过。
- 2026-08-12: 【端口管理】完成大设备量导航与实时更新：页面改为固定高度主从工作区，左侧支持设备搜索、配线架/交换机分类和独立滚动，右侧只加载当前设备端口，20 个配线架加 20 个交换机不再纵向展开成长页面。新增登录态 SSE 失效通知，DTU 注册/状态、7.5～7.8 Panel/端口上报及规划核验在事务提交后通知浏览器合并重读 REST 权威快照，支持退避重连、页面恢复完整同步和端口变化高亮；启用 `last_payload_timestamp` 防止旧上报覆盖新端口状态。SSE 只传失效 ID，不虚构现有账号模型尚不具备的用户租户映射，也不把 MQTT 原始状态直接当作聚合业务状态。
- 2026-08-12: 修复【端口管理】无操作进入即 500：机柜筛选 SQL 原使用 `SELECT DISTINCT`，却按未出现在选择列中的 `rack.display_order` 排序，被 PostgreSQL 拒绝；改为按机柜字段和显示顺序分组后排序，保持机柜去重及既有顺序，并新增 SQL 结构回归测试。
- 2026-08-12: 【规划链路联合核验】修正“两条规划显示错误 4”和错误实际链路模型：确认系统只允许交换机端口到配线架端口跳线，删除由两个配线架 RFID 端口拼接 `actual_port_links` 的运行路径。新增 `planned_link_verifications`，规划创建/移动先进入 `PENDING` 并在提交后异步采集规划交换机端口 SNMP；7.5/7.6/7.7/7.8 MQTT 上行和周期 SNMP 刷新联合核验。`CORRECT` 仅由新鲜 RFID `CONNECTED+UID` 与新鲜 SNMP `operStatus=UP` 产生；明确断开/非法或 `adminStatus=DOWN` 判错，证据缺失、过期、未绑定及 `operStatus=DOWN` 判未知。机柜按链路统计核验状态，端口和信息点页面移除“实际链路”语义并披露交换机无 UID 导致的交叉跳线识别限制。新增最终结构 V5、ADR-016、功能/变更/回归记录；后端 316 项、前端 105 项测试及前端生产构建通过。

- 2026-08-12: 【端口管理】按确认方案把 `/ports` 通用 CRUD 替换为具体设备实例前面板总览：按楼栋/楼层/配线间/机柜和设备类型/型号筛选，分别展示配线架端口的信息点与规划交换机端口、交换机端口的规划配线架端口。具体端口与关系只读，旧 `/api/ports` 写入口关闭；配线架 LED 作为唯一受控操作保留，校验真实 DTU/Panel/端口、在线状态、租户、角色和协议模式，记录真实操作人并通过 7.11 response 展示最终结果。原 ADR-015 的规划/实际四态聚合已由同日 ADR-016 的 `IDLE/PENDING/CORRECT/ERROR/UNKNOWN` 联合核验模型替代。
- 2026-08-12: 【机柜管理/楼栋管理】按确认样张完成链路规划交互：`MANUAL` 信息点可选且可后补，`STATIC` 保持 18 列和信息点全部必填并只读；支持从交换机或配线架任一空闲端口快速创建，仅手动规划可拖动任一端点且保留另一端与信息点。新增最终 Schema V4、管理员接口、服务端占用/类型/版本校验和 ADR-014；原静态与精确实际端口对比已由同日 ADR-016 的联合核验替代。
- 2026-08-11: 【机柜管理】创建规划弹窗严格按确认样张重构：展示固定楼栋、楼层/房间筛选、交换机 → 配线架 → 信息点三段路径卡、可用信息点数量和单选高亮；选择信息点后同步回填路径卡与底部摘要，右下角保留取消和创建规划。真实接口、管理员权限和后端规划校验保持不变。前端 13 个测试文件、100 项测试，`vue-tsc` 和生产构建均通过；本地服务未运行，真实数据浏览器视觉验收待执行。
- 2026-08-11: 【机柜管理】上架设备改为“设备类型 → 设备型号 → 设备”三级联动；类型、型号和设备均按已完善型号且未上架的真实设备逐级筛选，切换上级条件会清空下级选择，提交前复核三者一致；后端上架、权限和 U 位校验保持不变。前端 13 个测试文件、100 项测试，`vue-tsc` 和生产构建均通过；浏览器实机验收待执行。
- 2026-08-11: 修复【设备管理】读模型引用不存在的 floors.code 导致页面 500；改为最终 Schema 真实的 floors.floor_no，新增专用服务回归测试。
- 2026-08-10: 【机柜管理与7.10控制】机柜缩放只保留默认“标准”和“放大”，链路默认“全部链路”，无链路/未选对象/端点无法定位均有反馈，规划虚线与实际实线可区分；端口状态改为无规划无实际为空闲、规划缺失实际或不一致为错误、离线或无法确认未知。7.10查询命令按协议规定的状态主题完成命令，`response` 类命令继续按7.11处理；新增持久化状态等待项和超时状态。MQTT端口事件/状态仅在同一 UID 唯一解析为两个已上架同机柜端口时更新实际链路，单端或冲突 UID 不推测对端。
- 2026-08-10: 【设备管理】改为“设备关系/机柜位置”双视图：DTU 与配线架按真实 MQTT `dtu_panels` 归属、RS485 position/address 和活动状态展示，交换机保持独立手工资产列表；新增 DTU 组级配线架型号策略与批量事务更新，写入后自动继承到后续 MQTT 同步的配线架。批量更新预检型号类型、机柜 U 位冲突和端口缩减对既有规划/实际链路的影响；配线架不再允许单台改型号。
- 2026-08-09: 【机柜管理】静态链路模板与导入固定为唯一 18 列 XLSX，表头和列数严格一致且全部字段必填；静态导入与手工创建共用规划链路校验和落库，要求位置真实存在、机柜/交换机/配线架/信息点启用、设备资料完善、端口真实可用、信息点同楼栋且未占用，成功导入必建 `source=STATIC` 规划记录并发布机柜事件，冲突不再覆盖既有规划；停用【批量运维】旧 4 列静态链路旁路。
- 2026-08-09: 【信息点管理】“模板”“导出”“导入”统一以确认的 15 列 XLSX 为唯一字段基线；现有 `/api/exports/info-points` 改为导出 Sheet“信息点”的 XLSX，楼栋/楼层/房间字段独立输出并将房间类型、信息点类型、重要程度转换成导入允许的业务值，空台账也保留表头，导出文件可直接重新上传预校验。
- 2026-08-09: 已将本机 `.zcode/plans/plan-sess_5c3473e4-be9b-499e-a0db-b09a4b477306.md` 的近期 MQTT 配置/趋势导航编码记录收敛至正式变更记录；明确该文件的“可填写独立 client_id、无新 migration”是已废弃中间方案，当前 `main` 以 V44 的环境固定 client_id + `(lower(client_id), broker_uri)` 联合唯一模型为准。阶段性数据库重构已实施：全新零数据环境启动只执行 `db/final-schema/V1__final_schema.sql` 的最终 Schema，历史 V1～V44 不再参与运行；无旧库数据迁移、无默认业务资产，仅保留技术参考数据和设备型号模板。
- 2026-08-09: 【系统配置】MQTT 配置模型对齐：同一 client_id 配多个 Broker。client_id 全局唯一取自 `APP_MQTT_CLIENT_ID`（本系统只有一个），新增/编辑只读、忽略请求体值；V44 migration 把唯一约束由 client_id 全局唯一改为 `(lower(client_id), broker_uri)` 联合唯一，并解除 customer_id 全局唯一；`create()` 用 `assertUniqueBroker` 按 (client_id, broker_uri) 校验，`synchronizeEnvironmentConfig()` 匹配现有行条件收窄为 client_id+broker_uri。前端 client_id 字段改回 `readonly: true`，broker_uri 必填可改。
- 2026-08-09: 【系统配置】修复新增 MQTT 配置第二个 400：client_id 放行后 INSERT 撞上 V25 的部分唯一索引 `uk_mqtt_client_configs_single_default`（全局只允许一条 `customer_type=0` 的环境默认配置）；`create()` 的 INSERT 把硬编码的 `customer_type` 由 0 改为 1（手动新增即用户配置），并给 `integrityConflict()` 补 `single_default` 分支映射为清晰 409。`customer_id` 唯一约束保持不变（沿用既有租户 ID 撞 409，留空可新增）。
- 2026-08-09: 【系统配置】修复新增 MQTT 客户端配置 409：`create()` 改为采纳请求 `client_id`（为空回退环境变量）并按请求值唯一校验，使不同 Broker/租户可录入独立客户端 ID；新增默认不启用（`defaults` 的 `enabled` 由 true 改 false），「同时只能启用一条」继续由 V37 部分唯一索引与应用层停用逻辑保障。通用 CRUD 组件新增 `readonlyOnEdit`（新增可编辑、编辑只读），MQTT 客户端 ID 字段改用该选项。
- 2026-08-09: 【DTU监控大屏】指标趋势前后滚动按钮去掉「后退」「前进」正文文字，只保留箭头图标（带 `title`/`aria-label`）；窗口标签与「回到最新」按钮保留。
- 2026-08-09: 【DTU监控大屏】修复“最后心跳”时区显示：心跳时间原样显示后端 UTC ISO 字符串（带 `Z`），与系统时间相差 8 小时；新增 `formatDateTime` 将 ISO 时间按浏览器本地时区格式化为 `YYYY-MM-DD HH:mm:ss`。
- 2026-08-07: 【DTU监控大屏】趋势窗口历史导航与 7.4 心跳更新：1 小时趋势每步后退/前进 30 分钟、24 小时每步 24 小时，7 天不支持滚动；左滚不超过 7 天前、右端不超过现在，回看历史时暂停趋势 60 秒轮询（快照 5 秒继续）；后端 `trend` 接口新增可选 `end` 参数锚定窗口结束时刻（缺省回退 `now()`）。“最后心跳”改为只要收到 DTU 真实上报的 7.4 状态（携带 `timestamp`）即刷新 `heartbeat_time`，不依赖 online/offline 参数；仅 LWT 不刷新。
- 2026-08-07: 【控制接口测试】展示 DTU 真实 response：新增只读命令状态查询接口 `GET /api/system/control-interface-test/commands/{commandId}`，下发成功后页面每 2 秒轮询并展示 success/failed 状态徽标、`result_message`、`error_code`、`error_message`、响应/完成时间及 `command_logs` 响应时间线，60 秒未响应停止轮询并提示超时，提供「查询结果」手动刷新；切换命令/DTU 或重新下发立即停止旧轮询。
- 2026-08-05: 【系统】新增【控制接口测试】，支持 7.10 中除 `OTA_UPGRADE` 外的八种命令；DTU、配线架和端口全部读取真实 MQTT/设备数据，后端复核拓扑归属并复用既有命令发布链路，页面展示真实命令号与 Topic，`REBOOT` 二次确认，操作写入审计日志。
- 2026-08-04: 所有二级页面顶部回退为只显示二级菜单名；删除首页工作台菜单、路由和页面，根路径及首次改密后进入 DTU监控大屏。综合运营大屏资产概览调整为楼栋、楼层、房间、机柜、DTU、交换机、配线架、信息点八项，三类设备统一按 `devices` 统计，DTU 在线状态只统计监控大屏同范围的未归档记录，删除中部底部三项指标。新增 V43 定向清理从未 REGISTER 的内置 `DTU-001`，与 V39/V41 共同保证新系统无默认 DTU、配线架、交换机、机柜和信息点资产。
- 2026-08-04: 调整 7.9 环境传感器入站规则：`temperature`、`humidity`、`sensor_update_time` 均改为非必传，并以 `sensor_update_time` 作为业务入库前置条件；该字段为空或缺失时仅记录 INFO，不新增或更新环境读数。
- 2026-08-04: DTU和配线架改为仅由 MQTT 同步并进入统一设备资产，设备管理只新增交换机；MQTT设备支持待完善型号、型号派生品牌/端口/U高度、可选IP和安装位置，配线架IP仅作页面资产资料。机柜空U位改为选择已有设备上架。DTU监控移除名称/来源/增删改，补齐毫秒运行时长、配线架一致统计、固定分钟/小时趋势桶、LWT与180秒超时离线和乱序保护。
- 2026-08-03: 优化【机柜管理】上架与创建规划：删除型号高度说明，安装 U 位改为选择开始位置并展示连续占用范围，前后端冲突提示精确到具体 U 位；创建规划把楼层/房间与交换机—配线架端点合并为同一行，信息点单选固定在首列，类型显示“数据/语音”，移除标题下说明。新增 V41 定向清理 `IP-001` 及其示例链路，机柜、设备、信息点台账均允许为空。
- 2026-08-03: 统一机柜设备与端口业务身份并重构【链路操作】：交换机、DTU、配线架实例只保留区分大小写的设备ID，端口拆分为正整数端口ID和可读端口名称；手工规划限定交换机端口到配线架端口，并通过配线架同楼栋的必选楼层、可选房间筛选一个未占用信息点。静态导入与手工规划统一展示完整设备ID、端口ID/名称、U位、信息点和来源，支持移除；删除机柜或设备同步清理静态链路。
- 2026-08-02: 修复【机柜管理】右侧设备详情“编辑”按钮把浏览器点击事件误当设备 ID 的问题；按钮改为显式无参调用，编辑入口同时只接受有效数值 ID、否则回退当前选中设备，DTU、配线架和交换机均可正常打开编辑弹窗，删除逻辑不变。
- 2026-08-02: 移除系统内置的 `RACK-001 / 核心机柜`：V39 在已有数据库中定向清理该默认机柜、关联设备/端口/链路及 `INS-001` 默认巡检任务；新部署完成迁移后同样不保留默认机柜，巡检页面不再预填 `RACK-001`，其他用户机柜不受影响。
- 2026-08-02: 统一【楼栋管理】楼层地图标记与底部图例：信息点继续使用蓝色定位图标，普通房间改为绿色“房”图标，配线间改为红色“配”图标，移除普通房间和配线间的无文字色块；计数、点位及交互逻辑不变。
- 2026-08-02: 将【设备信息管理】调整为【设备型号管理】，从 `device_models` 与【设备端口管理】删除设备名称；机柜上架实例改为名称/编号必填且最长 32 字符，类型和型号必选，配线架无 IP、交换机/DTU IP 选填、交换机强制 SNMP，并由型号确定只读 U 高度。新增实例端口到型号端口的稳定关联，修复交换机在机柜中的端口错位/错标；移除 `1U 60px` 提示，楼层信息点图例与地图统一为蓝色定位图标。
- 2026-08-02: 按 MQTT 7.16 全面审计 OTA：固件升级页新增 `manifest.yml` 模板下载，ZIP 严格限制单 manifest/单 BIN、解压大小、布尔值和 checksum；最新 OTA 状态按命令号、发布时间、目标版本关联，`response/SUCCESS` 不再提前判定完成，重启 REGISTER 上报目标版本后才关闭任务，并完善 1021~1025 处理提示。
- 2026-08-02: 调整【首页工作台】和【楼栋管理】操作布局：首页仅保留快速查询、机柜视图、告警处理、工单管理、报表中心、运营大屏六个快捷入口并移至顶部，与改名为“状态刷新”且带刷新图标的原刷新操作同栏；楼栋刷新移动到创建/删除楼栋操作层，数据加载和权限逻辑不变。
- 2026-08-02: 精简【系统配置】与【固件升级】页面：移除系统配置启动同步提示；固件升级移除 `.zip` 标签、升级闭环说明和五项状态汇总卡，将“刷新状态”移动到搜索框同一工具栏，同时保留 ZIP 校验、状态筛选、5 秒自动刷新、真实刷新接口和 OTA 权限控制。
- 2026-08-02: Docker Compose 全部服务统一读取 `APP_TIME_ZONE`（默认 `Asia/Shanghai`）；Backend 同时固定 JVM `user.timezone`，Backend/Frontend Alpine 镜像补充 `tzdata`，使容器命令与 Spring 日志按宿主机所在中国标准时区显示，同时保持 MQTT/业务 Unix 毫秒时间戳的 UTC 语义不变。
- 2026-08-01: 后台桌面布局固定为视口高度，左侧菜单与右侧主工作区分别滚动，主内容上下滚动不再移动菜单；【帮助文档】在工作区内进一步拆分目录与正文滚动，目录跳转仅滚动正文，小屏恢复单列自然布局并保留菜单/目录限高滚动。
- 2026-08-01: JWT 用户详情增加默认 15 秒的进程内短缓存，并合并并发未命中；用户新增、编辑/启停、重置密码、删除及本人改密成功后按用户名主动失效。DTU监控大屏拆分快照与趋势轮询：快照保持 5 秒，趋势改为 60 秒，切换 DTU/范围及主动刷新后按需立即加载。
- 2026-08-01: 登录页副标题由“综合布线资源管理后台”调整为“智能布线管理系统”，移除初始密码来源及首次改密提示文案；登录成功后的 `passwordChangeRequired` 跳转、路由守卫和首次强制改密流程保持不变。
- 2026-08-01: 明确单 Broker 运行模型：移除全局 `APP_MQTT_ENABLED` 和禁用 Gateway 实现，Paho Gateway 始终装配；V37 恢复 MQTT 配置单一启用约束，启用新配置事务性停用旧配置；入站租户范围只依据当前运行配置，空租户仍表示当前 Broker 下所有租户。内置 Mosquitto 的 `mqtt-broker` profile 保持不变。
- 2026-07-31: Docker Compose 内置 Mosquitto 改为可选 `mqtt-broker` profile；`.env` 通过 `COMPOSE_PROFILES=mqtt-broker` 启动 Broker 容器、留空则不创建，后端依赖改为非强制并由 `APP_MQTT_BROKER_URI` 指定内置或外部连接地址。
- 2026-07-31: 完成 MQTT 入站可靠性与发现闭环：V36 新增独立原始消息收件箱、未知 DTU `WAITING_DTU` 暂存及精确身份 REGISTER 后重放、入站租户白名单和大小写敏感 DTU ID 校验；发现广播持久化请求/响应并提供 5 秒超时状态查询，三个发现入口展示真实响应数量或无响应。
- 2026-07-31: 【系统配置】编辑已有密码的 MQTT 配置时显示固定掩码 `********`；掩码仅依据 `password_configured` 在前端生成，未修改直接保存仍提交空值并保留数据库原密码，真实密码不返回前端。
- 2026-07-31: 【系统配置】MQTT `customer_id` 改为选填：V35 允许 `mqtt_client_configs.customer_id` 为 `NULL`，前后端接受空租户且运行配置不再回退环境默认值；未绑定租户时 7.14 发现广播发送空字符串以发现所有租户，定向控制仍强制要求具体租户。
- 2026-07-31: 修复【系统配置】编辑 MQTT 配置且密码留空时 PostgreSQL 无法推断 `$3` 参数类型的问题：密码更新改为 `coalesce(?::varchar, password)` 保留原密码，并同步修复 DTU REGISTER 发现请求号为空时的同类参数类型风险。
- 2026-07-31: 完善 Backend MQTT 双向日志：业务包默认 DEBUG、第三方根日志保持 INFO；主动发布打印 Topic/QoS/retained/大小和完整 JSON，被动接收打印 Topic/QoS/retained/duplicate/大小、完整 JSON及处理结果，发布和处理异常保留 ERROR；Docker 可通过 `BACKEND_LOG_LEVEL` 覆盖，生产环境要求切回 INFO。
- 2026-07-31: 【DTU监控大屏】支持新增、更新和删除自定义 DTU；V34 增加 `CUSTOM/DISCOVERED` 来源，迁移前记录和默认 `DTU-001` 保持可编辑，携带 7.14 `discovery_request_id` 的 REGISTER 将设备单向标记为只读，前端禁用编辑/删除且后端以 `409` 强制保护。
- 2026-07-30: 核对【DTU监控大屏】原“刷新”为 7.10 定向控制链路，仅向当前 `customer_id + dtu_id` 下发 `QUERY_DTU_STATUS` 与 `QUERY_ENV_SENSOR`；在其旁新增“DTU发现”，按已启用 MQTT 配置的 `customer_id` 发布 7.14 `broadcast/dtu/discover`，支持无既有 DTU 的首次发现，并在响应窗口后自动刷新设备列表。
- 2026-07-29: 完成【系统 > 系统配置】MQTT 配置闭环：后端启动将 `APP_MQTT_*` 同步到默认数据库记录，`mqtt://`/`mqtts://` 分别规范化为 Paho 支持的 `tcp://`/`ssl://`；页面新增用户、密码配置状态、MQTT 状态和真实联通性测试，编辑后重载运行连接，租户类型退出门户字段。
- 2026-07-26: 统一二级菜单内容页标题：顶部按现有侧栏分组展示“一级菜单 / 二级菜单”，删除顶部说明；内容卡移除重复的页面级标题与说明并上移原有内容，筛选项、按钮、资源树、表格、地图及业务子卡片保持原样。
- 2026-07-26: 修复【楼栋管理】新增信息点已进入台账但图标和计数不显示的问题：新增事务型“创建并落图”接口及楼层地图专用标记读模型，显式持久化并读取底图和百分比坐标；前端回读确认后以蓝色定位图标展示，同房间已有但无坐标的同 ID 可重试补标。
- 2026-07-26: 新增服务器源码部署 ZIP 脚本，只归档干净工作区的当前 Git 提交，排除 `.git`、依赖、缓存、构建产物、运行数据和真实环境文件；归档携带 commit 标识并输出 SHA256，服务器无 `.git` 时仍可生成可追踪的构建版本。
- 2026-07-25: 重构【工作台 > 综合运营大屏】中央 Three.js 数字孪生：以矩形基座、结构立柱、真实楼层堆叠、屋顶和半透明外立面组成完整楼体；新增楼层状态导航及“整栋 / 剖视 / 重置”，选中楼层可外移查看；机柜按接口返回的坐标与 `width/depth/height` 映射，移除抽象圆环底座，顶部指标改为当前楼栋真实汇总。
- 2026-07-24: 建立多人、多终端项目治理体系：新增当前功能、单次变更、ADR 和重点回归四层文档及模板，补充贡献与交接规范、Issue/PR 模板和 GitHub Actions；治理脚本统一检查必需资料、敏感/临时文件、Flyway 重复版本和 MQTT 协议发布副本。
- 2026-07-23: 完成【信息点管理 / 楼栋管理】信息点闭环：信息点ID全链路仅允许英文字母、数字和短横线并保持全局唯一，取消“信息点名称”，楼栋/楼层/房间位置必选且由后端校验生成，IP、MAC、主机名称、部门、联系人、电话、类型和重要程度均允许为空；列表按完整位置组合展示。
- 2026-07-23: 【楼栋管理】移除当前房间重复展示和既有信息点下拉，选中资源树房间后点击地图仅输入信息点ID即可新增并落图，同一普通房间或配线间可连续新增多个信息点；双击点位可编辑资料，上方只展示静态链路的交换机—配线架—信息点线路，无链路时不泄露动态关系ID或端口。
- 2026-07-22: 修复【设备端口管理】在启用代理的电脑上执行端口识别时 `multipart/form-data` 请求被代理重置的问题；上传目录样张继续由后端按路径直接读取，内置/兼容样张改为受限 JSON Data URL 传输，后端校验 PNG/JPG/JPEG、上传大小、文件签名和图片可解码性，不再由浏览器重新提交 multipart 识别请求。
- 2026-07-22: 完成【楼栋管理】标记优化：标记上下文统一来自资源树所选房间，移除房间二次下拉与配线间 DTU 位置关联；普通房间和配线间均允许连续标记多个信息点，但每个房间最多只有一个房间类型标记，房间及信息点图标继续支持拖动持久化。
- 2026-07-22: 完成【机柜管理】配线间闭环：双击配线间标记按 `roomId` 跳转，无机柜时直接提供新增、已有机柜时自动展示；页面支持楼栋/楼层/配线间筛选、22U/37U/42U 等高度、设备数与已占 U 位，并将机柜归属、设备类型和写操作权限同时落实到前后端及数据库约束。
- 2026-07-21: 修复后端启动时 `PUT /api/info-points/{id}/position` 重复映射导致 `WebSecurityConfiguration` 创建失败的问题；保留具备楼层、地图、坐标和管理员权限校验的正式 `InfoPointController` 接口，移除兼容控制器中的旧重复映射，并新增两类控制器共同注册的路由冲突回归测试。
- 2026-07-21: 完成【资源台账 > 楼栋管理】整合优化：菜单只保留单一楼栋管理入口，原楼栋工作台承接楼栋/楼层/房间资源树和名称、类型搜索；楼栋楼层数严格限制实际楼层，房间固定且只能选择普通房间或配线间一种类型，普通房间双击进入信息点管理、配线间双击进入机柜管理。
- 2026-07-21: 楼层底图仅允许 JPG/JPEG/PNG，替换或删除底图时保留楼层、房间、信息点、链路和原坐标；普通房间、配线间、信息点图标均支持拖动并持久化百分比坐标，写操作统一由前端角色控制与后端 `PreAuthorize` 双重校验。
- 2026-07-21: 信息点导入模板调整为确认的 15 列并同时支持 `.xlsx/.xls`；导入前严格校验楼栋、楼层号/名称、房间号/名称/类型均已存在，每条有效数据使用独立事务提交；信息点详情补充 DTU、配线架及交换机真实关联拓扑。
- 2026-07-21: 按确认样张完成【工作台 > 综合运营大屏】编码：页面采用左右运营指标、中部程序化 Three.js 立体楼栋的三栏布局，支持楼栋切换、楼层/机柜选中、机柜双击跳转、全屏和 30 秒刷新；资产、DTU 在线率、端口使用、信息点、告警和最新事件均来自数据库聚合接口，不使用前端模拟数据，并提供 WebGL 降级及 1180/900/620px 响应式重排。
- 2026-07-21: 修复【设备信息管理】新增记录实际写入数据库后却因 PostgreSQL 返回整行生成键而报错的问题；通用 CRUD 与 GIS 新增统一只读取 `id`，写操作加入事务保证失败回滚，安全链不再把内部 500 错误二次转换为 401，前端提交按钮统一按真实 401/403/428/409/5xx 分类提示。
- 2026-07-21: 【系统】菜单收敛为系统配置、设备品牌、设备信息管理、设备端口管理、固件升级、用户管理、邮件通知、帮助文档八个入口；DTU 管理和通知事件不再显示，历史路由保留兼容。
- 2026-07-21: 新增【系统 > 帮助文档】只读页面，将核心 MQTT 协议文档作为前端静态资源完整发布，并提供目录、搜索和刷新能力。
- 2026-07-21: 【设备端口管理】识别结果支持双击图片端口或表格端口名称进入编辑状态；名称与坐标通过原端口保存接口统一持久化，并继续由前后端双重校验管理员权限。
- 2026-07-20: 修复【系统配置】等通用 CRUD 表格在浏览器缩放或容器宽于固定列宽总和时右侧留白的问题；配置列宽改为最小宽度并启用自适应分配，表格自动平铺容器，窄屏仍保留最小列宽和操作列。
- 2026-07-20: 修复【设备端口管理】端口识别的 multipart `EOFException`；已上传样张改由后端从共享上传目录直接读取，避免浏览器下载后再次上传，内置样张保留兼容 multipart 路径并使用 120 秒超时；Nginx 恢复请求缓冲，防止客户端中断把不完整请求体传给 Tomcat。
- 2026-07-20: 修复后端离线/Windows 构建镜像因 `docker-entrypoint.sh` 为 CRLF 而在 Linux 报 `no such file or directory` 的问题；Dockerfile 在镜像构建阶段强制转换 LF 并设置 `0755` 权限，README 补充重新构建与排障命令。
- 2026-07-20: 新增【系统 > 固件升级】独立 OTA 工作台，参考 `ota-upgrade.html` 实现固件上传区、双版本、统计卡、状态筛选、设备表、单台/批量升级及详情弹窗。
- 2026-07-20: 固件升级与【DTU监控大屏】共同读取 `/api/ops-monitor/dtus`，后端按同一 `customer_id + dtu_id` 聚合最近 OTA status/response；页面展示命令号、进度、重启标识和 `1021~1025` 错误码并每 5 秒刷新。
- 2026-07-20: 固件 ZIP 与 OTA 写操作仅对 `SUPER_ADMIN/ADMIN` 开放，前端隐藏或禁用无权限按钮，后端 `PreAuthorize` 二次校验，并对单台及批量下发结果分别提示。
- 2026-07-20: 在【系统】下完善【设备品牌】与【设备信息管理】；设备信息明确复用 `device_models` 作为型号主数据，设备型号和名称大小写不敏感唯一，类型固定为交换机、配线架、DTU设备，并关联品牌与 U 高度。
- 2026-07-20: 将【自动化 > 设备模板】迁移为【系统 > 设备端口管理】，页面调整为上方设备列表、下方端口识别；设备名称和型号从设备信息管理选择，支持本地样张上传、端口数量、识别结果修改/删除及确认保存，旧路由保留兼容跳转。
- 2026-07-20: 【系统配置】改为专用 MQTT 客户端配置接口，仅维护客户端 ID、Broker URI、根 Topic、租户 ID/类型和启用状态；新增默认读取 `.env`，客户端 ID 大小写不敏感唯一且创建、编辑均不可修改。
- 2026-07-20: 用户体系收敛为固定超级管理员 `admin` 与普通管理员 `ADMIN`；仅超级管理员可维护普通管理员，新建及重置密码后首次登录强制改密，超级管理员继承当前全部后台操作权限。
- 2026-07-20: 新增 V30 迁移，补齐品牌编号、设备型号/名称、MQTT 客户端 ID 和超级管理员约束；写操作同时在页面按钮和后端 `PreAuthorize` 校验，并补充操作结果与冲突提示。
- 2026-07-18: 将实际 Git 仓库从 `smart-patch-panel/thao` 提升到 `smart-patch-panel` 根目录，保留提交历史、远端配置和未提交改动，并移除外层空仓库。
- 2026-07-18: 在 Windows 当前用户目录安装并校验 Microsoft OpenJDK 17.0.19 和 Apache Maven 3.9.16，配置用户级环境变量；明确本机不安装 Docker，并新增工具链与最小权限开启说明。
- 2026-07-18: 修复 `Rj45PortDetectorTest` 对 POSIX 文件权限 API 的 Windows 不兼容问题；所有平台先校验图片可读，仅 POSIX 文件系统继续校验 nginx 所需的组/其他用户读权限。

- 2026-07-18: 重构【工作台】为“首页工作台、DTU监控大屏、综合运营大屏”三个入口，保留旧 DTU 运维路由兼容跳转，并将快速查询、告警中心迁移至对应业务菜单。
- 2026-07-18: 重构综合运营大屏为深色居中资产布局，新增楼栋、楼层、DTU、配线架、交换机、信息点资产统计，以及 DTU 在线率、配线架端口使用、信息点重要性和活跃告警展示；所有数据统一由后端数据库聚合接口提供。
- 2026-07-18: 新增综合运营大屏后端统计测试和前端菜单、路由、权限、数据契约及居中布局测试。
- 2026-07-12: 建立 Mac/Windows 双设备开发的核心文档和 Git 同步流程，统一项目记忆入口，并通过 `.gitattributes` 固定跨平台文本换行规则。
- 2026-07-12: 清理不再维护的历史需求与样张附件，新增跨设备开发用的项目实现快照和功能描述工作簿缓存；README 已补充连续开发入口。
- 2026-07-10: 审计并修复【综合运维大屏】和【DTU 管理】DTU 接口闭环，确保写操作按钮对应真实后端 API、返回可验证命令号，并按 `ADMIN/OPERATOR` 角色开放。
- 2026-07-10: 修复 DTU 管理 MQTT 历史读取的租户隔离问题，注册、心跳和 OTA 状态统一按 `customer_id + dtu_id` 查询。
- 2026-07-10: 修复 OTA 进度状态报文处理，避免缺少配线架在线数字段时覆盖数据库非空字段；前端将 `SUCCESS` OTA 状态识别为已升级。
- 2026-07-09: 改造【DTU 管理】页面为固件版本与升级工作台，展示 DTU 当前硬件版本、固件版本、在线状态和 OTA 状态。
- 2026-07-09: 新增 DTU 固件 ZIP 上传解析接口，后端校验 `manifest.yml`、固件 `.bin`、文件大小和 MD5/SHA256 checksum 后生成 DTU 可下载的 HTTP 固件地址。
- 2026-07-09: 新增 DTU `OTA_UPGRADE` 下发接口，按照 MQTT 协议传递 `firmware_url`、`firmware_version`、`file_size`、`checksum`、`checksum_type` 和 `force_upgrade`。
- 2026-07-09: DTU 管理页面支持单台升级、批量升级、状态查询、固件包解析结果展示、升级进度展示和操作结果提示。
- 2026-07-09: 增加固件包解析服务单测、OTA 下发接口单测和前端固件升级状态工具测试。
- 2026-07-07: 新增【系统 > 综合运维大屏】菜单和页面。
- 2026-07-07: 综合运维大屏支持选择 DTU，设备标识统一显示 `DTU ID`，不使用 SN 码。
- 2026-07-07: 大屏展示 DTU 注册信息、心跳状态、RS-485 状态、配线架在线/离线数量、CPU、内存、硬件温度、环境温度、环境湿度。
- 2026-07-07: 新增大屏刷新接口，下发 `QUERY_DTU_STATUS` 和 `QUERY_ENV_SENSOR` 到 `线架系统/{customer_id}/dtu/{dtu_id}/control`。
- 2026-07-07: 新增 DTU 硬件状态指标历史表，DTU 状态报文中的 CPU、内存和硬件温度会写入历史记录。
- 2026-07-07: 增加 DTU 状态指标和环境传感器记录的 7 天自动老化任务。
- 2026-07-07: 增加后端和前端测试覆盖综合运维大屏接口、指标入库、菜单路由和 DTU ID 显示约束。
- 2026-07-07: 修复综合运维大屏趋势接口 SQL 拼接缺少空格导致 PostgreSQL `selectdate_trunc` 语法错误的问题，并增加回归测试。

## Verified

- 菜单清理与业务入口整合：`npm test -- --run`（15 个测试文件、108 项通过，覆盖 7 组 22 项、模块导航、历史重定向、系统菜单和页面操作契约）；`npm run build` 通过并包含 `vue-tsc --noEmit`，保留既有 VueUse PURE 注释和大包体积警告；`git diff --check` 通过。启动 Vite 后浏览器可正常进入登录页并被未登录守卫拦截；未启动 Backend，无法取得真实登录态，因此侧栏/模块导航视觉、窄屏换行、角色切换及各整合页面的 HTTP/MQTT/SNMP 操作结果仍需按 `docs/regression/page-shell-and-help-scroll.md` 在部署环境验收。
- 端口管理设备导航与实时更新：`mvn -q test`（81 个测试类、322 项通过，0 失败/错误/跳过，覆盖导航/单设备快照、SSE 认证与事务后广播、MQTT 事件及乱序保护）；`npm test -- --run`（15 个测试文件、107 项通过，覆盖主从页面契约和 SSE 分帧）；`npm run build` 通过，保留既有 VueUse PURE 注释和大包体积警告；`git diff --check` 及 MQTT 协议源文件与前端帮助副本一致性检查通过，无 Flyway migration。当前未启动 Backend/Frontend，也未连接真实 PostgreSQL、反向代理、MQTT Broker、DTU 或 20+20 台现场设备；浏览器布局、SSE 长连接/重连和 7.5～7.8 端到端时延需按 `docs/regression/port-management.md` 在部署环境验收。
- 端口管理初始化 SQL 修复：`mvn -Dtest=PortOverviewServiceTest,PortOverviewControllerTest test`（7 项通过）；`mvn test`（315 项通过，0 失败）；`git diff --check` 通过。当前未连接附件报错所在部署数据库，修复后的 `/api/port-overview/options` 需重新构建部署 Backend 后进行一次真实 PostgreSQL 页面验收。
- 端口实例前面板总览与 LED 闭环：`mvn test -q`（312 项通过，覆盖状态聚合、真实配线架端口/在线校验、协议 LED 模式、真实 Principal、接口角色及旧端口写入口关闭）；`npm test -- --run`（14 个测试文件、105 项通过，覆盖独立路由、筛选边界、无模板筛选、只读与 LED 入口）；`vue-tsc --noEmit` 和 `npm run build` 通过，保留既有 Rollup PURE 注释和大包体积警告；`git diff --check` 及协议源文件与前端帮助副本一致性检查通过。未运行真实 PostgreSQL 查询、Backend/Frontend 服务和浏览器视觉验收，也未连接真实 SNMP、MQTT Broker 或 DTU 验证 7.11 response；这些项目按 `docs/regression/port-management.md` 在部署环境验收。
- 机柜链路交互与信息点静态实际拓扑：`mvn test`（303 项通过，覆盖 MANUAL 可空信息点与保留信息点的端点移动、STATIC 必填/只读、信息点静态实际匹配及既有 18 列导入）；`npm test -- --run`（13 个测试文件、101 项通过，其中机柜 25 项、楼栋 8 项）；`vue-tsc --noEmit`、`npm run build`、`git diff --check` 通过，保留现有 Rollup PURE 注释和大包体积警告。本地 Backend/Frontend 未运行，未执行真实 PostgreSQL Flyway、登录权限、浏览器拖动及 MQTT 实际链路现场验收；macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- 设备管理 DTU/配线架关系与组级型号：`mvn test -q`（290 项通过，覆盖最终 Schema V2、DTU 活动配线架批量型号更新、MQTT 同步构造与既有设备回归）；`npm test -- --run`（13 个测试文件、99 项通过，覆盖关系读模型、双视图和组级型号入口）；`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check` 通过。当前未运行本地服务，真实 MQTT REGISTER 与浏览器联调待部署环境验收；macOS 未安装 `pwsh/powershell.exe`，仓库治理脚本待 CI 执行。
- 静态链路导入与规划创建统一：`mvn -Dtest=TemplateExcelImportServiceTest,PortTopologyServiceTest,ImportExportControllerTest,ImportModuleTest test`（21 项通过，覆盖 18 列表头、逐字段非空、额外字段、真实启用资源、同楼栋、统一规划写入、事件及旧入口停用）；`mvn test`（289 项通过）；`npm test -- --run`（12 个测试文件、97 项通过，其中机柜工作台 23 项）；`vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check` 通过，无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- 信息点 15 列模板/导入/导出对齐：`mvn -Dtest=TemplateExcelImportServiceTest,ImportExportControllerTest test`（8 项通过，覆盖表头顺序、空台账、业务值转换、XLSX 响应头及导出文件回送导入预校验）；`mvn test`（283 项通过）；`npm test -- --run`（12 个测试文件、96 项通过）；`vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check` 通过，无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- MQTT 配置模型对齐（同一 client_id 配多个 Broker）：`mvn -Dtest=SystemMqttConfigControllerTest,MqttClientConfigServiceTest test`（16 项通过，覆盖 client_id 恒 env 忽略请求值、同/不同 broker 唯一校验、`client_id_broker` 与 `single_default` 约束映射、启动匹配条件收窄）；`mvn test`（279 项通过）；`npm test -- --run`（12 个测试文件、95 项通过，更新 `deviceCatalog.test.ts` 断言 client_id `readonly: true`）；`vue-tsc --noEmit`、`npm run build` 通过；`git diff --check` 通过，Flyway V1-V44 版本唯一。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- MQTT 新增第二个 400 修复（customer_type）：`mvn -Dtest=SystemMqttConfigControllerTest test`（9 项通过，新增/重写覆盖 INSERT 写 `customer_type=1`、`single_default` 约束映射为清晰 409）；`mvn test`（278 项通过）；`git diff --check` 通过，无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- MQTT 配置新增修复与趋势导航去文字：`mvn -Dtest=SystemMqttConfigControllerTest test`（8 项通过，覆盖请求 client_id 优先、回退环境变量、新增默认不启用、冲突 409、角色校验）；`mvn test`（277 项通过）；`npm test -- --run`（12 个测试文件、95 项通过，更新 `deviceCatalog.test.ts` 断言 `readonlyOnEdit` 与 `isFieldDisabled`）；`vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check` 通过，无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- DTU 监控心跳时区修复：`npm test -- --run`（12 个测试文件、95 项通过，新增 `formatDateTime` 3 项覆盖空值、本地时区格式化与不再带 `Z`）；`vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check` 通过。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- DTU 监控趋势导航与 7.4 心跳更新：`mvn -Dtest=MqttMessageProcessorTest,OpsMonitorControllerTest test`（30 项通过，覆盖真实离线状态刷新心跳、trend `end` 参数 1h/24h/7d 三档与左边界、LWT 不刷新）；`mvn test`（275 项通过）；`npm test -- --run`（12 个测试文件、92 项通过，新增趋势导航工具函数 6 项覆盖步进、对齐、7 天夹紧、回到最新与窗口标签）；`vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check` 通过，无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- 控制接口测试展示 DTU 响应结果：`mvn -Dtest=ControlInterfaceTestServiceTest,ControlInterfaceTestControllerTest test`（12 项通过，覆盖终态/运行态判断、未知命令 404 与既有命令下发）；`mvn test`（271 项通过）；`npm test -- --run`（12 个测试文件、86 项通过，新增 `controlInterface.test.ts` 7 项覆盖状态徽标映射、大小写、超时、轮询常量与结果区渲染）；`vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check` 通过，无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- 7.10 控制接口测试：`mvn test`（267 项通过，覆盖非 OTA 命令列表、真实 DTU/配线架/端口合并、端口归属拒绝、批量映射规范化、权限和操作审计）；`npm test`（11 个测试文件、79 项通过）；`npm run build` 与 `vue-tsc --noEmit` 通过，保留现有 Rollup PURE 注释和大包体积警告；协议源文件与前端帮助副本一致、Flyway V1-V43 版本唯一、`git diff --check` 通过。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。
- 二级标题、首页工作台移除、运营大屏资产与默认 DTU 清理：`mvn test`（259 项通过）；`npm test`（11 个测试文件、78 项通过）；`npx vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；`git diff --check`、Flyway V1-V43 版本唯一性、协议发布副本一致性检查通过。
- 环境传感器可选采样时间回归：`mvn test -q`（258 项通过；覆盖 `sensor_update_time` 为空时仅记录 INFO 且不写环境读数、采样时间有效时允许温湿度单项为空、非法采样时间拒绝）；协议源文档与前端帮助副本内容一致；`git diff --check` 通过。
- MQTT统一设备资产与DTU监控优化：`mvn test -q`（255项通过，覆盖MQTT设备资产迁移、禁止删除MQTT设备、异常uptime、180秒心跳超时、既有MQTT协议与业务回归）；`npm test -- --run`（11个测试文件、77项通过，覆盖只读DTU监控、完整运行时长和已有设备上架）；`npm run build`通过，保留现有Rollup PURE注释和大包体积警告。
- 机柜 U 位、规划弹窗与默认数据回归：`mvn test`（251 项通过，覆盖 3U 连续占位精确冲突和 V41 定向清理）；`npm test -- --run`（11 个测试文件、77 项通过，覆盖 U2/U3/U4 范围、规划单行布局、首列单选、中文类型和说明文案移除）；`npx vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；仓库治理检查通过（41 个 Flyway 版本），`git diff --check` 通过。
- 机柜详情编辑按钮回归：`npm test -- --run`（11 个测试文件、76 项通过，其中机柜工作台 21 项覆盖详情按钮无参调用、有效设备 ID 和当前选中设备回退）；`vue-tsc --noEmit` 与 `npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；仓库治理及 `git diff --check` 通过。
- 默认机柜清理回归：`mvn test`（248 项通过，包含 V39 定向清理范围及既有机柜删除行为）；`npm test -- --run`（11 个测试文件、75 项通过，覆盖巡检页面不预填 `RACK-001` 及楼层图例一致性）；`vue-tsc --noEmit` 与 `npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；仓库治理检查通过（39 个 Flyway 版本），`git diff --check` 通过。
- 楼层地图图例一致性回归：`npm test -- --run`（11 个测试文件、74 项通过，其中楼栋工作台 7 项覆盖信息点/普通房间/配线间图例结构）；`vue-tsc --noEmit` 与 `npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；仓库治理及 `git diff --check` 通过。
- 设备型号与机柜实例边界回归：`mvn test`（247 项通过，覆盖型号无设备名称、设备实例字段/SNMP 规则、型号端口 ID 保留、实例端口稳定关联和机柜坐标映射）；`npm test -- --run`（11 个测试文件、74 项通过，覆盖菜单命名、型号/端口页面、上架弹窗、像素提示移除和信息点图例）；`npm run build` 与 `vue-tsc --noEmit` 通过，保留现有 Rollup PURE 注释和大包体积警告；仓库治理检查通过（495 个跟踪文件、38 个 Flyway 版本）。
- OTA 7.16 审计回归：`mvn test`（242 项通过，覆盖 OTA 字段/checksum、ZIP manifest、response 运行态、REGISTER 最终确认和最新命令关联）；`npm test -- --run`（11 个测试文件、73 项通过，覆盖模板下载、SUCCESS 待确认和 1021~1025 提示）；`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告。
- `npm test -- --run`（11 个测试文件、73 项通过，覆盖系统配置提示移除、固件升级冗余提示/汇总卡移除、首页快捷入口与状态刷新同栏、楼栋刷新与删除操作同层，以及既有 OTA 接口和权限契约）；首页状态刷新图标追加执行页面结构测试 6 项及 `vue-tsc --noEmit`，均通过；`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告；仓库治理检查及 `git diff --check` 通过。
- Compose 时区静态检查通过：6 个服务均注入 `TZ=${APP_TIME_ZONE:-Asia/Shanghai}`，Backend JVM 注入相同 `user.timezone`，Backend/Frontend 运行时镜像均安装 `tzdata`；仓库治理检查通过（487 个跟踪文件、37 个 Flyway 版本），`git diff --check` 通过。当前 Windows 环境无 Docker，Linux 部署机的镜像构建、容器 `date`、JVM 时区和日志偏移待实际验收。
- `mvn test`（232 项通过，覆盖 Gateway 永久装配、默认配置固定启用、单一运行配置切换、仅当前配置租户隔离及既有后端功能）
- `npm test -- --run`（11 个测试文件、68 项通过）；`npx vue-tsc --noEmit`、`npm run build` 通过，保留现有 Rollup PURE 注释和大包体积警告
- 仓库治理检查通过（37 个 Flyway 版本）；MQTT 协议源文档与前端副本逐行一致；Compose 静态检查确认 `mqtt-broker` profile 未改变且已移除 `APP_MQTT_ENABLED`
- SnakeYAML 解析 `docker-compose.yml`（通过：`mqtt-broker` profile 启用时包含 Mosquitto，禁用时排除 Mosquitto，Backend 对 Mosquitto 为非强制依赖；当前 Windows 环境无 Docker，部署机 `docker compose config` 待验收）
- `mvn test`（229 项通过，覆盖未知 DTU 暂存重放、重复 REGISTER 恢复、入站租户隔离、大小写敏感身份、发现请求跟踪及既有后端功能）
- `npm test -- --run`（11 个测试文件、68 项通过，覆盖发现状态查询和超时提示）
- `npx vue-tsc --noEmit`、`npm run build`（通过；保留现有 Rollup PURE 注释和大包体积警告）
- `mvn test`（218 项通过，覆盖 MQTT 配置空租户保存、环境同步、运行范围、7.14 全租户发现及定向命令保护）
- `npm test`（11 个测试文件、68 项通过，覆盖 MQTT 租户 ID 选填、空租户发现入口和编辑密码固定掩码）
- `npx vue-tsc --noEmit`、`npm run build`（通过；保留现有 Rollup PURE 注释和大包体积警告）
- `mvn test`（206 项通过，包含 MQTT 环境同步、URI 规范化、配置接口与现有协议链路）
- `npm test`（11 个测试文件、66 项通过）
- `npm run build`（通过；保留现有 Rollup PURE 注释和大包体积警告）
- `git diff --check`（通过）；Flyway V1-V33 版本无重复
- `nc -vz -w 5 xt.webhq.top 8581`（TCP 端口可达；MQTT 认证待部署后通过页面“测试”验收）
- `npm test`（11 个测试文件、65 项通过，覆盖菜单分组标题、内容卡页面级标题移除及通用 CRUD 标题控制）
- `npx vue-tsc --noEmit`（通过）
- `npm run build`（通过；保留现有 Rollup PURE 注释和大包体积警告）
- `mvn test`（202 项通过）
- `npm test -- --run`（10 个测试文件、62 项通过）
- `npx vue-tsc --noEmit`（通过）
- `npm run build`（通过；保留现有 Rollup PURE 注释和大包体积警告）
- `mvn -Dtest=InfoPointControllerTest,WebPortalCompatibilityControllerTest test`（14 项通过，覆盖信息点创建落图、地图坐标读模型、同房间无坐标数据重试补标、拖动坐标持久化及路由冲突）
- `npm test -- --run src/utils/buildingWorkbench.test.ts`（7 项通过）
- `bash -n scripts/package-deployment.sh scripts/build-and-redeploy.sh`（通过）
- 部署 ZIP 脚本脏工作区拒绝、临时干净仓库归档内容、`.deployment-commit`、禁止路径、体积与 SHA256 验证（通过）
- `git diff --check`（通过）
- `npm test`（10 个测试文件、62 项通过，包含完整楼体、楼层导航、剖视控制、真实机柜尺寸映射及无圆环底座契约）
- `npm run build`（通过；保留现有 Rollup PURE 注释和大包体积警告）
- `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/check-repository-governance.ps1`（通过：32 个 Flyway 版本；协议副本、敏感/临时文件和必需资料检查通过）
- `mvn test`（199 项通过）
- `npm.cmd test`（10 个测试文件、61 项通过）
- `npm.cmd run build`（通过；保留现有 Rollup PURE 注释和大包体积警告）
- GitHub Actions [CI #30074512122](https://github.com/ttonghao-thao/thao/actions/runs/30074512122)（仓库治理、后端测试、前端测试与构建全部通过）
- `mvn test`（全量通过）
- `mvn -Dtest=InfoPointControllerTest,TemplateExcelImportServiceTest test`（11 项通过）
- `npm test -- --run`（10 个测试文件、61 项通过）
- `npm run build`（通过；仅保留现有大包体积告警）
- `mvn -Dtest=DeviceTemplateActionControllerTest,Rj45PortDetectorTest test`（20 项通过，覆盖内置样张 JSON 识别及原 multipart 兼容接口）
- `mvn package`（55 个测试类、197 项测试通过，后端可执行 JAR 打包成功）
- `mvn -DargLine=-Xint -Dtest=FloorControllerTest,RackControllerTest,DevicePlacementServiceTest test`（30 项通过）
- `npm test -- --run`（10 个测试文件、60 项通过）
- `npm run build`（通过；仅保留现有大包体积告警）
- `mvn -DargLine=-Xint package`（192 项测试通过，后端可执行 JAR 打包成功）
- `mvn -DargLine=-Xint -Dtest=WebPortalCompatibilityControllerTest,InfoPointControllerTest test`（11 项通过，正式与兼容控制器共同注册无重复路由）
- `mvn -DargLine=-Xint test`（191 项通过）
- `npm test -- --run`（10 个测试文件、58 项通过）
- `mvn -DargLine=-Xint -Dtest=BuildingControllerTest,FloorControllerTest,RoomControllerTest,MapControllerTest,InfoPointControllerTest,TemplateExcelImportServiceTest test`（40 项通过）
- `npx vue-tsc --noEmit`（通过）
- `npm test -- --run src/utils/buildingWorkbench.test.ts`（5 项通过）
- `npm run build`（通过；仅保留现有大包体积告警）
- `mvn -Dtest=ScreenControllerTest test`（2 项通过）
- `npm test -- --run`（10 个测试文件、55 项通过，其中综合运营大屏与数字孪生 10 项）
- `npm run build`（通过；保留现有大包体积警告）
- 后端 Dockerfile 入口脚本 LF 转换与 `0755` 权限静态检查；`git diff --check` 通过（当前 Windows 环境未安装 Docker，镜像构建及 `docker compose config` 待 Linux 部署机验证）
- `mvn test`（185 项通过）
- `mvn -Dtest=DeviceTemplateActionControllerTest,Rj45PortDetectorTest test`（18 项通过）
- `npm test -- --run`（49 项通过）
- `npm run build`（通过；仅保留现有大包体积告警）
- `npm test`（38 项通过）
- `npm run build`
- Microsoft OpenJDK 17.0.19：`java -version`、`javac -version`
- Apache Maven 3.9.16：`mvn -version`
- `mvn -Dtest=ScreenControllerTest test`（1 项通过）
- `mvn -Dtest=Rj45PortDetectorTest test`（8 项通过）

- `npm test`（35 项通过）
- `npm run build`
- `npm test -- operationsScreen.test.ts opsMonitor.test.ts`
- `mvn test`（168 项通过）
- `mvn -Dtest=MqttMessageProcessorTest,NmsDtuPortalControllerTest,OpsMonitorControllerTest test`
- `npm test -- dtuFirmware.test.ts opsMonitor.test.ts`
- `mvn -Dtest=DtuFirmwarePackageServiceTest,NmsDtuPortalControllerTest test`
- `npm test -- dtuFirmware.test.ts`
- `mvn -Dtest=OpsMonitorControllerTest test`
- 2026-08-13: 完成 MQTT 协议闭环修正：7.15 `BROADCAST_CONFIG` 响应入库与状态查询、OTA 多阶段 response/REGISTER 生命周期、后台统一命令超时与映射超时失败、7.5/7.7/7.8 合规状态自动恢复、无 `sensor_update_time` 的环境响应完成命令，并在系统配置增加批量配置状态展示；真实 Broker/DTU 验收待部署环境执行。
