# 系统设备与 OTA 回归

## Broker 启动故障恢复

- [ ] Broker 不可达时启动 Backend，门户仍可使用，MQTT 显示异常；恢复 Broker 后等待下一次重试（默认 30 秒调度，另计连接时间），应自动连接并恢复全部 Topic 订阅，无需重启或保存配置。
- [ ] 已连接后停止并恢复 Broker，应由 Gateway 按 30 秒间隔重连，不产生并行活动客户端；验证真实 DTU 上报入库及命令响应。
- [ ] 首次连接持续失败期间切换 Broker，后续只连接新配置；停用全部配置或关闭 Backend 后不得继续连接。

## 全新数据库初始化

- [ ] 对一个空 PostgreSQL 数据库启动 Backend，确认 Flyway先执行 `db/final-schema/V1__final_schema.sql` 最终基线，再依次执行该目录已发布的 V2～V15 增量；不得扫描历史 `db/migration/`。
- [ ] 确认最终结构已创建 MQTT、设备、NMS、链路、运维等所需表、索引、触发器和 `nms_relation_status_view`，且未执行 `db/migration/` 的 V1～V44。
- [ ] 确认 `notification_configs` 的 `default-mail`、角色权限和五个系统设备型号模板存在；新增 `SW-2U` 为系统默认品牌、交换机、48口、2U并使用 `default-sw-2u-48-front.png`，客户、楼宇、机柜、DTU、信息点、链路及其他业务资产均为空。
- [ ] 确认 `APP_BOOTSTRAP_ADMIN_PASSWORD` 创建初始管理员，`APP_MQTT_*` 同步默认 MQTT 配置；两者不依赖任何历史种子记录。

## 业务列表

- [ ] 对照[三档桌面与触屏回归](../../frontend/e2e/table-layout.pw.ts)，用长中文名称、英文编码、空备注和多条记录复核排序、状态、名称与操作列。设备类型两类配线架行高一致，编辑可查 RFID 能力，类型名称与原记录一致。
- [ ] 只读用户无写入口，横向滚动及长文本查看可用。离线 DTU 同时有四项操作时从「更多」进入机柜或打开删除确认，取消后资产保留。固件升级页应能查看完整设备名称。

## 设备品牌与型号

- [ ] 品牌编号、品牌名称分别唯一；新增、编辑冲突返回 409 且不残留写入。
- [ ] 系统只显示“设备型号管理”菜单，不显示独立“设备端口管理”；访问 `/system/device-ports`、`/phase2/device-models` 或 `/phase2/device-templates` 均跳转到 `/system/device-info`。
- [ ] 设备型号唯一；类型只允许交换机、配线架、DTU、理线架，一个品牌可被多类型多型号复用；U 高度、端口数量和品牌关联保存后刷新保持，不展示、提交或查询设备名称。
- [ ] 交换机、配线架、DTU、理线架的页面和写接口支持 1U、2U、4U，通用型号支持 1–42U。型号列表依次展示设备型号、品牌、类型、端口数量、设备高度、状态。
- [ ] 新增型号先进入 `DRAFT`，不能用于设备创建、型号分配或机柜候选；样张和全部端口（理线架为空列表）原子保存成功后进入 `READY`，版本冲突返回 409 且型号/端口均不残留部分写入。
- [ ] 新增成功后页面显示成功；后端 500 不被误提示为 token 失效。

## 型号端口与识别

- [ ] 型号基础资料、样张、端口识别和最终保存均在设备型号管理同一页面完成。
- [ ] 样张仅接受 JPG/JPEG/PNG，带端口设备的端口数量必填。
- [ ] 默认正面样张按类型和 U 高度精确过滤。新上传正背面图自动拉伸铺满画布，输出 1U `3200×300`、2U `3200×600`、4U `3200×1200`。正面识别与编辑均以实际画布为坐标基准，设备按型号高度占用连续 U 位。重复上传在提交前保留已发布样张。
- [ ] 获授权普通管理员可维护型号和端口，只读用户不能修改样张、端口或型号；前后端均拒绝越权。
- [ ] 上传目录样张使用 `{imageUrl}` JSON、内置样张使用 `{imageUrl,imageData}` JSON 调用识别，两者均明确 `save=false`、超时 120 秒；普通网络和代理环境均不重新提交 multipart 识别请求。
- [ ] 识别失败不得改写数据库；识别成功只更新页面预览，双击热区/名称可改名，端口类型可选或自定义，坐标可调整并可手工增删。
- [ ] 四张内置样张核对丝印与框位置。交换机业务口按面板奇偶排列，2U 的 25 位于上排，1U 的 27 位于右侧 SFP 区。DTU 中部 Console/SFP 使用 `AUX*`，普通端口编号覆盖 1～16。检查 4U 自定义图的上下边缘候选。
- [ ] 放大并横向滚动后连续框选新增两个端口。旧 P27 占位框显示待定位，重画后保留其已保存 ID。改表格 X 后热区同步，保存刷新后保持像素及归一化坐标。
- [ ] 新增型号弹窗明确“端口数量预设”只用于 `DRAFT` 草稿；识别请求和返回列表不得按该值截断。最终保存允许确认数量与预设不同，并以确认端口列表数量覆盖 `device_models.port_count`。例如预设 28、确认 50 后，型号列表和编辑区刷新均显示 50；名称、类型、坐标和图片热区等比例保持。
- [ ] 对已完成型号重新识别，校准同名或明显重叠的端口沿用原 `device_model_ports.id`，未匹配的原端口留待人工处理。实例 `ports.id`、规划链路引用稳定，端口顺序互换不触发设备内端口唯一键冲突。
- [ ] 删除一个已有型号端口时只提交该端口ID，后端只删除指定记录；请求遗漏其他既有ID但未显式声明删除时整体拒绝，不连带删除其他端口。

## MQTT 配置与用户

- [ ] 使用 `docker compose --env-file .env up -d --force-recreate backend` 后，Broker URI、客户端 ID、用户、密码配置状态、根 Topic和租户 ID 与 `APP_MQTT_*` 一致，默认记录成为唯一启用配置。
- [ ] Broker 缺失时 SPP 可正常启动。独立启动 Broker 后核对长期订阅，SPP down 不改变 Broker 容器及 DTU 连接。
- [ ] 启动失败和运行中断线均最多重试 10 次。耗尽后点击启用行测试恢复订阅，停用行测试不改变活动连接，状态互不覆盖。
- [ ] 修改 mosquitto/.env 的 MQTT_PORT 后同步配置 Backend 和 DTU 的宿主端口。
- [ ] `mqtt://host:port` 在页面显示并运行时使用等效 `tcp://host:port`；`mqtts://` 等效为 `ssl://`。
- [ ] 客户端 ID 唯一且创建/编辑不可修改；租户类型不在列表和编辑窗口出现。
- [ ] 租户 ID 为选填；页面留空可保存，接口返回 `customer_id = null`，数据库 `mqtt_client_configs.customer_id` 不再有 `NOT NULL` 约束。
- [ ] 用户和密码可编辑；密码不返回明文，已有密码打开编辑弹窗显示固定掩码 `********`，不修改掩码直接保存保留原密码，输入新密码才执行替换。
- [ ] 编辑 MQTT 配置时密码留空可在 PostgreSQL 正常保存，不出现 `could not determine data type of parameter`，原密码继续保留。
- [ ] 点击“测试”后使用当前记录真实连接 Broker，页面状态更新为正常或异常；异常 Broker 不影响门户和其他后端功能启动。
- [ ] 编辑 MQTT 配置后运行连接自动重载，新配置无需再次重启后端即可生效。
- [ ] 同一时间最多一条 MQTT 配置为启用；启用新配置自动停用旧配置，并发写入由数据库唯一索引兜底。
- [ ] `admin` 可维护普通管理员，普通管理员不能维护管理员账号。
- [ ] 登录页副标题为“智能布线管理系统”，页面不显示“初始密码由部署环境配置，首次登录后需要修改”。
- [ ] 新建或重置密码后首次登录强制改密，完成后不再提醒。
- [ ] 默认 `APP_SECURITY_USER_CACHE_TTL=15s` 时，同一用户名的连续 JWT 请求复用用户详情；并发缓存未命中只查询一次。用户编辑、启停、重置密码、删除及本人改密成功后，下一请求立即重新读取数据库状态；设置 `0s` 时不复用。

## DTU 监控与发现

- [ ] 全新部署和已有数据库升级后均不存在 V3 内置的 `DTU-001 / 默认 DTU 控制器`；V43 只删除从未 REGISTER 且完整匹配种子特征的记录，真实同名 DTU 不受影响。
- [ ] 系统不创建默认 DTU、配线架、交换机、机柜或信息点资产；设备型号模板仍保留为主数据。
- [ ] 环境传感器上报缺少 `sensor_update_time` 或该字段为 `null` 时，即使温湿度有值，也只记录 INFO，不新增 `dtu_env_readings`；采样时间有效时正常入库，温度或湿度允许为空。

- [ ] 未注册 DTU 的 status/env/panel/response 原始消息先进入 `mqtt_inbound_inbox` 并标记 `WAITING_DTU`，不得因业务事务回滚而丢失。
- [ ] 相同且大小写完全一致的 `customer_id + dtu_id` REGISTER 成功后按接收顺序重放等待消息；不同租户或不同大小写不得互相认领。
- [ ] Topic 与 Payload 的 `dtu_id` 必须完全一致；不强制大写，大小写不一致时拒绝并记录错误。
- [ ] 当前唯一启用配置绑定租户时拒绝其他租户上行并保留失败记录；未绑定租户时允许当前 Broker 下所有租户，停用配置的租户不得进入白名单。
- [ ] “刷新”必须要求先选择 DTU，并只向该 DTU 的 `{customer_id}/dtu/{dtu_id}/control` 下发 `QUERY_DTU_STATUS(target=dtu)` 与 `QUERY_ENV_SENSOR(target=all)`。
- [ ] “刷新”成功提示展示两个真实命令号，不将“已下发”提示为 DTU 已执行成功。
- [ ] DTU监控大屏自动刷新只查询数据库：快照每 5 秒、趋势每 60 秒（回看历史窗口时趋势轮询暂停，快照继续）；切换 DTU 立即加载两者并回到最新窗口，切换趋势范围只加载趋势并回到最新窗口，主动刷新等待上报后加载两者。
- [ ] “最后心跳”依据 7.4 状态/心跳：只要收到 DTU 真实上报的 `dtu/{dtu_id}/status`（携带 `timestamp`）即刷新 `heartbeat_time`，不依赖 online/offline 参数；LWT（无 `timestamp`）不刷新心跳。
- [ ] “最后心跳”按浏览器本地时区显示为 `YYYY-MM-DD HH:mm:ss`，不得原样显示后端 UTC ISO 字符串（带 `Z`）导致与系统时间相差数小时。
- [ ] 趋势历史窗口导航：1 小时每步 30 分钟、24 小时每步 24 小时、7 天不支持滚动；左滚不超过 7 天前、右端不超过现在；回看时显示窗口标签与“回到最新”，前进到最新时 ▶ 禁用。前后滚动按钮只显示箭头图标（带 `title`/`aria-label` 文字提示），不含「后退/前进」正文文字。
- [ ] 新增 MQTT 客户端配置：客户端 ID 全局唯一取自环境变量 `APP_MQTT_CLIENT_ID`，新增与编辑均只读、忽略请求体中的值；同一客户端 ID 可配置多个不同 Broker URI，唯一性由 `(lower(client_id), broker_uri)` 联合保证（同 client_id+同 broker 撞 409「该 Broker URI 已存在相同客户端 ID 的配置」、同 client_id+不同 broker 可并存）。新增时「是否启用」默认关闭且不自动停用其他配置；保存后再启用才会停用原活动配置，满足「同时只能启用一条」。手动新增写入 `customer_type=1`（不得占用环境默认的 `customer_type=0`），租户 ID 可空（多个 broker 配置均可留空）。
- [ ] “DTU发现”位于顶部“刷新”旁，只对 `SUPER_ADMIN/ADMIN` 可见，并调用真实 `/api/mqtt/broadcast/discover` 接口。
- [ ] “DTU发现”使用已启用 MQTT 配置中的 `customer_id`；配置未绑定租户时发送 `customer_id: ""` 并发现所有租户，没有任何已登记 DTU 时仍可发布首次发现。
- [ ] 广播发布成功展示真实 `msgId`，等待覆盖 DTU 最多 3 秒随机延迟的 5 秒平台窗口后自动刷新 DTU 列表和当前监控数据。
- [ ] 发现请求状态接口按 requestId 返回响应数量、设备列表和 5 秒超时状态；页面不得把“已发布”提示为“DTU 已响应”。
- [ ] 未启用 MQTT 配置时不发布广播并给出明确提示；已启用但未配置 `customer_id` 时允许发布全租户发现广播。
- [ ] 【系统配置】配置广播按 v3 5.2 提交，不显示“控制”标签、单台验证 DTU、`APPLY_DTU_CONFIG` 按钮或广播结果说明文案；表单直接提交 `CONFIG`，保留 `config_version`、`force_apply` 和六项 `items`。
- [ ] 【DTU 参数】“下发对象”只有“全部 DTU（按租户广播）”一项，没有指定 DTU 的入口；页面提示 Modbus 超时、MQTT 保活、事件防抖三项在当前固件只保存不生效。直接调用接口时 `scope=SELECTED` 返回 400，`retry-preview` 和 `retry` 返回 409；历史页的重试按钮置灰并有提示，历史指定范围的任务和尝试记录仍可查看。
- [ ] v3 固件 DTU 对同版本、非强制的配置广播回 `success=true`、`error_code=1011`：平台接收该回包，对应目标记未知并在任务详情保留错误码 1011，不记成功，须人工核查。
- [ ] “租户ID”是必选下拉，选项来自 DTU REGISTER 写入的未归档 `dtu_controllers`（`record_source = MQTT`）中的非空去重 `customer_id`；无选项时不能提交，手工篡改为空或未注册租户由后端拒绝。
- [ ] 选择 DTU批量配置广播的租户ID后点击页面空白处，下拉菜单关闭但已选 `customer_id` 文字仍完整可见；发布按钮继续读取同一表单值，选择框不得被同行参数压缩到只剩箭头。
- [ ] 发布成功后写入 `mqtt_broadcast_operations`，页面按消息 ID 查询每台 DTU 的 3.8 `BROADCAST_CONFIG` response、成功/失败、错误信息和超时状态；不把发布结果冒充设备已应用。
- [ ] MQTT 客户端配置表的“测试”“编辑”“删除”在同一操作行显示，操作列宽度足够，不发生换行。
- [ ] DTU监控大屏不出现新增、编辑、删除、DTU名称和数据来源；选择框只显示 `dtu_id`，刷新与发现保持可用。
- [ ] `POST/PUT/DELETE /api/dtus` 均拒绝台账写入；从未 REGISTER 的历史自定义 DTU 归档且不出现在监控列表。
- [ ] REGISTER 为 DTU及其 panels 创建 `PENDING_MODEL` 设备资产，缺少型号不阻断上报；设备管理只能分配同类型型号。
- [ ] REGISTER `uptime=60542000` 显示为 `0天 16小时 49分钟 2秒`；明显的 Unix 毫秒时间戳被协议校验拒绝。
- [ ] 配线架显示满足“总数=在线+离线”；LWT或180秒超时后在线为0、离线等于最后 REGISTER 总数。
- [ ] 趋势分别返回60个分钟桶、24个小时桶和168个小时桶，无采样的桶返回空值而不是0。
- [ ] 默认配置下，MQTT 主动发布 DEBUG 日志包含 Topic、QoS、retained、消息大小和完整 JSON；Paho 接受后输出确认日志。
- [ ] MQTT 被动接收 DEBUG 日志包含 Topic、QoS、retained、duplicate、消息大小和完整 JSON；处理完成后包含协议 `msgId`、类型和重复状态。
- [ ] MQTT 未连接、发布异常和接收处理异常使用 ERROR；设置 `BACKEND_LOG_LEVEL=INFO` 后不再输出完整 MQTT Payload。

## 设备管理关系与批量型号

- [ ] 打开【设备管理】调用 GET /api/devices/management-overview 时，位置查询使用 floors.floor_no 与 floors.name；不得引用最终 Schema 中不存在的 floors.code，无设备记录时也应正常返回空读模型。
- [ ] 【设备管理】默认“设备关系”视图按真实 `dtu_controllers → dtu_panels → devices` 展示 DTU 与配线架，配线架按 MQTT `position` 排序，显示 `address`、活动/非活动、在线状态和所属 DTU；交换机不混入 DTU 树。
- [ ] 同一 DTU、资产主键和 `panel_id` 同时存在有地址和无地址关系时，台账、总数和在线筛选以有地址行为准。独立的历史资产关系仍可见。查询跳线汇总以及以相同地址重新注册后，核对资产 ID、型号、安装位置、端口和链路仍沿用原记录，跳线回包可审计，`dtu-panels` 未新增无地址行。
- [ ] DTU 行的“设备 / 归属”仅单行显示 `dtu_id · customer_id`，配线架子行仅显示配线架设备ID；型号列不再追加“配线架型号 · 型号已统一”第二行，列名为“配线架”和“配置”。
- [ ] 设备关系、交换机和机柜位置主表的内容均为单行；超长文本显示省略号且鼠标悬浮可查看完整值。操作列固定在右侧，DTU 行同时出现编辑/统一配线架型号/查看机柜时三个操作完整显示且不换行、不裁剪；交换机的编辑/查看机柜/删除也遵守同一原则。
- [ ] 安装位置只显示一次 U 位；`locationLabel` 已包含 `U41` 时，下方不得再出现第二个 `U41`。交换机表也遵守同一规则。
- [ ] 切换“机柜位置”视图后，设备按楼栋、楼层、配线间、机柜分组并按 U 位排序；未上架设备单独显示，机柜跳转进入既有机柜工作台。
- [ ] MQTT DTU/配线架仍不能手工新增或删除，设备ID、类型和租户只读；仅交换机可新增/删除，所有写按钮只对 `SUPER_ADMIN/ADMIN` 可见且后端拒绝越权请求。
- [ ] 新增或编辑交换机填写 SNMP 版本和团体字（如 `public`）后保存并刷新设备管理；再次打开编辑弹窗仍显示原团体字，`devices.snmp_community` 与 `nms_switches.snmp_community` 保持一致。
- [ ] 在 DTU 行设置配线架型号时，只能选择 `ELECTRONIC_PATCH_PANEL` 型号，所有活动子配线架的型号、U 高度、端口和 NMS 镜像在一个事务中更新；任一失败不保留部分更新。
- [ ] 设置后下一次 REGISTER 或配线架状态新增的该 DTU 配线架自动继承组级型号。跳线汇总刷新已有的活动配线架。无组级策略的设备保持 `PENDING_MODEL`，MQTT 上报可继续处理。
- [ ] 配线架单台编辑不能修改型号；已有不一致历史数据显式显示“型号不一致”，不能静默选择其中一个型号。
- [ ] 批量改型号后若 U 高度导致越界/冲突，或型号端口数减少且端口已有活动规划链路，接口返回明确错误、数据库不改变。

## OTA

- [ ] 【固件升级】和 DTU 管理页直接上传 `.tar.gz` 应用包（内含 `firmware/firmware.json`、`backend/**`、`frontend/dist/**`），页面不再提供 manifest 模板下载，也不接受 `.zip`。
- [ ] 包内缺少 `firmware/firmware.json`、JSON 非法或没有版本字段、超过 `APP_FIRMWARE_MAX_FILE_SIZE_BYTES`、扩展名不是 `.tar.gz` 时均返回明确错误，且不落盘固件；成功时返回包内版本、字节数和整包 SHA-256。
- [ ] 【系统配置】页面不显示 `APP_MQTT_*` 启动同步与 Gateway 单运行配置提示，配置维护和“测试”操作仍可正常使用。
- [ ] 【固件升级】不显示“支持 .zip”标签、升级闭环说明或总设备/待升级/升级中/已升级/升级失败汇总卡。
- [ ] “刷新状态”与“搜索 DTU / customer_id / 版本”处于同一工具栏，点击后仍调用真实 `/api/ops-monitor/dtus`，状态单选筛选和 5 秒自动刷新保持有效。
- [ ] DTU 列表与监控大屏的 `customer_id + dtu_id` 一致。
- [ ] 上传返回可访问的 HTTP/HTTPS 地址，不能是浏览器 blob 地址；`ota-upgrade` 接受 MD5、SHA1、SHA256，校验值位数不符返回 400。
- [ ] 无权限账号无法上传或升级。
- [ ] 单台/批量下发显示真实命令号；“已下发”不显示为“升级完成”。
- [ ] 正确展示 DOWNLOADING/VERIFYING/FLASHING/SUCCESS/FAILED 及 1021~1025、9999。
- [ ] 新 OTA 下发后只读取发布时间之后、目标版本一致的 status，并只读取 `original_msg_id` 等于最新命令号的 response；旧任务消息不得污染状态。
- [ ] `response.success=true`、`restart_required=true` 或 `ota_status=SUCCESS` 时仍显示等待重启确认，命令不提前完成；重启后 register 新版本与目标版本一致才确认最终成功。
- [ ] 1021~1025 分别提示无需升级、校验值、下载地址/网络、固件写入和存储空间处理建议；FAILED 缺少错误码时也不得显示为 `-`。

<a id="710-控制接口测试"></a>
## 控制接口测试（v3 第 4 章）

- [ ] 【系统】菜单向 `SUPER_ADMIN/ADMIN` 展示“控制接口测试”，其他角色不可见且直接访问路由或接口不能下发命令。
- [ ] 页面 command 只包含 `SET_PORT_LED`、`READ_PANEL_STATUS`、`QUERY_JUMPER_STATUS`、`QUERY_ENV_SENSOR`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`QUERY_DTU_STATUS`、`REBOOT`；不得出现 `OTA_UPGRADE`。
- [ ] DTU 下拉只读取未归档 `dtu_controllers`；配线架只读取所选 DTU 的活动 `dtu_panels`；端口只来自该配线架统一设备端口、`dtu_port_states` 或 `nms_patch_panel_ports`，页面和接口不得生成 1~24 模拟端口。
- [ ] 手工篡改请求中的 DTU、panel_id 或 port_id 时，后端拒绝不属于当前真实拓扑的数据，且不得发布 MQTT。
- [ ] 每种命令的 target/params 与 v3 第 4 章一致；`READ_PANEL_STATUS` 支持单配线架或 `all`，`SYNC_ALL_MAPPING` 每项必须选择真实 panel_id 和 port_id，空 jumper_uid 明确转换为 `null`，卡号可填 12 位或 16 位。
- [ ] `REBOOT` 下发前有二次确认；发布成功展示真实 commandNo、mqttMsgId 和 MQTT Topic，并明确“已发布”不等于 DTU 已执行成功。
- [ ] 成功或发布失败写入 `nms_operation_logs`，action 为 `MQTT_CONTROL_TEST`；命令本身继续写入 `commands` 和 `command_logs`，通过 response/status 确认最终结果。
- [ ] `SET_PORT_LED`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`REBOOT` 只通过 3.8 `response` 主题结束命令；不得把状态主题当作这些命令的成功响应。
- [ ] `READ_PANEL_STATUS`、`QUERY_JUMPER_STATUS`、`QUERY_ENV_SENSOR`、`QUERY_DTU_STATUS` 分别只通过 v3 第 4 章规定的 `patchpanel/.../status`、`jumper/{dtu_id}/status`、`env/{dtu_id}/sensor`、`dtu/{dtu_id}/status` 结束命令，不等待 3.8 response；同一 DTU 同种查询不能并发等待，`READ_PANEL_STATUS(all)` 必须等待下发时活动配线架的全部状态。
- [ ] v3 固件把 `READ_PANEL_STATUS` 回包发在面板状态主题（`type=RESPONSE`）：回包列入结果区并写入命令日志，但不改变端口状态，也不提前完成查询。
- [ ] 下发成功后结果区每 2 秒轮询 `GET /api/system/control-interface-test/commands/{commandId}`，展示最终 `success/failed/timeout` 状态、`resultMessage`、`errorCode`、`errorMessage`、响应/完成时间及 `command_logs` 时间线；到达终态或离开页面后停止轮询。
- [ ] 结果区打印已关联上行报文的实际 Topic 和完整 JSON。3.8 成功回包可读 `payload.result`，失败回包可读错误详情，其 `result` 可为空对象、`error_code` 可缺省。状态查询可查看对应状态数据，查询全部配线架时按收到的顺序逐条显示，包括等待其余配线架期间收到的回包。
- [ ] DTU 未在 60 秒内上报规定的 response/status 主题时，命令记录为 `timeout`，页面停止轮询并提示“等待响应超时”，可通过「查询结果」按钮或【指令管理】继续确认。
- [ ] 切换命令、切换 DTU 或重新下发时，上一次轮询立即停止并清空旧结果，不出现多条结果并存。
- [ ] 无权限账号不能访问命令状态查询接口（沿用 `SUPER_ADMIN/ADMIN`）。

## 理线架

- [ ] 空库/已有V14数据库升级V15，确认 `CABLE-1U` 为系统默认品牌、1U、READY、端口数0；无型号端口或新增设备实例。
- [ ] 管理员可手工新增、编辑、删除理线架；只读用户无法执行资产写操作。
- [ ] 理线架 1U 默认样张可直接保存完成。2U 和 4U 上传对应实物图，后端拒绝使用 1U 内置图。
- [ ] 理线架不显示端口识别、新增端口或端口编辑表格；后端拒绝非空端口保存及旧识别/生成/导入端口接口。
- [ ] 获授权普通管理员可保存既有理线架样张及维护型号；刷新后正确回显零端口。
- [ ] 理线架关系标签页和机柜视图均可查询，计入数量和占U位，无IP、SNMP、在线/离线状态或DTU绑定。

## MR-01

- [ ] DTU 安装与实控分柜、纯人工和多域默认。离线不清关系，移除人工不删自动。检查级联缺报、时间、疑似边界及恢复。核对全量映射跨柜、未上架和清除数，按设备回包验收。
