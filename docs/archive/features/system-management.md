# 系统管理

## 范围与入口

【系统】一级菜单固定展示：系统配置、设备品牌、设备型号管理、控制接口测试、固件升级、用户管理、邮件通知、帮助文档。原设备端口管理、DTU 管理与通知事件不再显示；设备端口历史路由跳转到设备型号管理，其余历史路由仅兼容旧链接。

## 当前功能

- MQTT 首次连接失败后保持 Gateway 生命周期启动，每 30 秒调度重试（`app.mqtt.connect-retry-ms` 可调整）；恢复后自动连接并订阅协议 Topic，无需重启或重新保存配置。已建立连接的运行中断线继续由 Paho 自动重连；无启用配置时不连接，停止 Gateway 后不再重试，配置重载串行关闭旧客户端并使用最新配置。生命周期启动不代表 Broker 已连接，下发仍检查真实连接状态。

- 登录页展示“智能布线管理系统”，不展示初始密码来源或首次改密提示；账号被标记为 `passwordChangeRequired` 时，登录后仍必须进入修改密码页面，完成改密前不能访问其他后台页面。
- JWT 认证使用默认 15 秒的进程内用户详情缓存，同一用户名在 TTL 内不重复查询数据库；并发首次加载合并为一次查询。用户新增、编辑/启停、重置密码、删除和本人改密成功后立即清除旧用户名及当前用户名缓存，缓存过期后也会自动重新查询；`APP_SECURITY_USER_CACHE_TTL=0s` 可关闭复用。
- 系统配置：页面直接展示 MQTT 客户端配置，不再重复展示顶部“配置 MQTT 客户端配置”组合标题、环境同步与单运行配置说明；可维护 Broker URI、客户端 ID、用户、密码、根 Topic、选填的租户 ID 和启用状态，并展示 MQTT 联通状态。MQTT 配置表的测试、编辑、删除按钮在同一操作列中等宽分布。客户端 ID 全局唯一取自环境变量 `APP_MQTT_CLIENT_ID`（本系统只有一个），新增与编辑均只读；同一客户端 ID 可配置多个 Broker URI，唯一性由 `(lower(client_id), broker_uri)` 联合保证——同一 Broker 在同一客户端 ID 下不可重复，不同 Broker 可并存。密码不返回明文，已配置密码在编辑时显示固定掩码 `********`，不修改直接保存会保留原密码，输入新值才执行替换。租户 ID 留空时数据库保存为 `NULL`，表示该 Broker 连接不绑定单一租户；多个 Broker 配置可同时留空租户 ID。
- 系统配置同时提供管理员 DTU批量配置广播入口。页面按 DTU REGISTER 写入的未归档 DTU `customer_id` 提供必选“租户ID”下拉；选择框使用标准双向绑定和固定宽度，选择后点击页面空白处只关闭下拉菜单，已选租户值及其显示文字均保持可见，直接发布目标租户配置，不存在单台验证 DTU 场景。广播写入 `mqtt_broadcast_operations`，每个 DTU 的 7.11 `BROADCAST_CONFIG` response 写入明细并在页面显示响应数、失败原因和超时状态。后端拒绝空租户或未注册租户，配置项仍按协议范围校验。
- MQTT 配置编辑的空密码参数使用 PostgreSQL 显式 `varchar` 类型，留空保存不得触发参数类型推断错误，也不得清除数据库中的原密码。
- 后端启动时将 `APP_MQTT_*` 环境变量同步到默认数据库配置并设为唯一启用配置；门户启用其他配置时自动停用原配置并触发 MQTT Gateway 重载。`mqtt://`、`mqtts://` 会分别规范化为 Paho 支持的 `tcp://`、`ssl://`。新增 MQTT 配置时「是否启用」默认关闭——新增的是备用/待启用配置，不应自动顶掉当前活动配置；同时只能启用一条运行配置由数据库部分唯一索引（`uk_mqtt_client_configs_single_active`）与应用层停用逻辑双重保障。手动新增的配置写入 `customer_type=1`（用户配置），`customer_type=0` 仅由环境同步保留给唯一的环境默认配置（`uk_mqtt_client_configs_single_default` 部分唯一索引）。
- MQTT Gateway 始终随 Backend 加载；没有启用配置或 Broker 不可达时保持未连接并记录异常，不影响门户其他功能。Docker Compose 仍通过 `COMPOSE_PROFILES=mqtt-broker` 控制是否启动内置 Mosquitto，留空则使用外部 Broker。
- “测试”操作使用当前记录中的 Broker、客户端 ID、用户和密码执行真实 MQTT 登录，结果记录为正常或异常。租户类型不再展示或由用户编辑，数据库内部值自动维护。
- 设备品牌：维护唯一品牌编号和唯一品牌名称，支持新增、编辑、删除。
- 设备型号管理：列表按设备型号、品牌、类型、端口数量、设备高度、状态展示；在同一工作台维护唯一型号编码、设备类型、品牌、端口数量、样张、U高度和型号端口，不表示机柜设备实例，也不保存设备名称。类型允许交换机、配线架、DTU、理线架，当前产品只允许1U/2U。理线架端口数固定0，不显示端口识别、新增及端口编辑表格，只配置样张并保存完成；内置1U理线架使用 `CABLE-1U.png`，2U需上传对应样张。新型号先保存为 `DRAFT`，带端口型号此时填写的端口数量只是草稿预设，不参与识别数量限制；最终保存以已确认端口列表为权威更新型号端口数量并转为 `READY`。
- 设备样张：默认样张按类型和U高度精确过滤；运维人员可选择默认样张或上传JPG/JPEG/PNG。后端从型号读取高度并把上传图片强制拉伸为1U `1000×120`或2U `1000×240` PNG，标准化图片用于识别、编辑和机柜展示。`OPERATOR`可配置样张和型号端口，但不能修改型号、品牌、类型、U高度或删除型号。
- 端口识别：上传目录样张由后端按受限路径读取；内置样张由浏览器转为受限 JSON Data URL，均使用 `save=false` 和 120 秒超时，避免代理环境重复提交 multipart。检测覆盖标准面板有效全宽，保留左侧首端口及右侧 Console、RS485、SFP/SFP+ 的完整热区，并按面板端口布局区分普通与辅助端口。重复识别按端口顺序继承原型号端口 ID，最终事务保存后再同步设备实例端口。
- 控制接口测试：选择未归档真实 DTU、MQTT 注册配线架和已配置或已上报的真实端口，测试 `SET_PORT_LED`、`READ_PANEL_STATUS`、`QUERY_JUMPER_STATUS`、`QUERY_ENV_SENSOR`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`QUERY_DTU_STATUS`、`REBOOT`。页面预览 Topic/Payload，发布后展示真实命令号和 Topic；`OTA_UPGRADE` 不在此页出现，继续由固件升级处理。`SET_PORT_LED`、`SYNC_*`、`REBOOT` 通过7.11 `response` 结束命令；四种查询命令严格按7.10规定的状态主题结束命令，60秒未匹配状态主题则记录 `timeout`；结果区展示状态主题/response的命令日志时间线，提供「查询结果」按钮手动刷新。该页面保留为协议联调工具；生产日常映射配置从机柜规划链路执行。
- 测试指令记录：从控制接口测试上方的模块导航进入，保留既有运行、取消、命令和日志页面，且明确只用于测试/协议联调；路由与控制接口测试共同限制为 `SUPER_ADMIN/ADMIN/OPERATOR`。生产环境的 DTU/交换机指令查询位于【服务中心 > 指令管理】。
- 固件升级：见 [DTU 监控与固件升级](dtu-monitoring-and-ota.md)。
- 用户管理：固定超级管理员 `admin` 维护普通管理员；新建或重置密码后首次登录强制改密。
- 帮助文档：模块导航包含【接口规范、系统操作手册】。接口规范只读展示完整协议，发布副本为 `frontend/public/docs/mqtt-protocol.md`；系统操作手册发布副本为 `frontend/public/docs/system-operation-manual.md`，按“系统通信配置 → 品牌与设备型号 → 空间与机柜 → 设备接入与上架 → 信息点与链路规划 → 日常运维”的真实前置关系编排，并分别说明执行角色、阶段完成标准、配置变更复核和结果确认边界。两个页面共用固定工具栏、搜索、独立目录和正文滚动；历史 `/system/help` 地址继续打开接口规范。

## 权限与结果

- 常规系统配置写操作仅对 `SUPER_ADMIN/ADMIN` 开放；设备型号样张和端口配置、控制接口测试对 `SUPER_ADMIN/ADMIN/OPERATOR` 开放，型号主数据仍仅管理员可写，用户维护仅超级管理员可执行。
- 前端按钮可见性和后端 `@PreAuthorize` 必须同时校验。
- 唯一性冲突返回明确冲突信息；失败写操作必须回滚，不能出现数据库已写入但页面提示登录失效。
- 前端只有真实 HTTP 401 才提示登录失效，403、409、428 和 5xx 分别展示对应错误。

## 主要入口

- 前端：`frontend/src/layout/AdminLayout.vue`、`frontend/src/pages/SystemConfigPage.vue`、`DeviceTemplatePage.vue`、`ControlInterfaceTestPage.vue`、`FirmwareUpgradePage.vue`、`HelpDocumentPage.vue`
- 生产映射同步入口：`frontend/src/components/rack/RackLinkPlanningPanel.vue`、`backend/src/main/java/com/smartpatch/panel/service/NmsMappingSyncService.java`
- 后端：`DeviceBrandController`、`DeviceModelManagementController`、`DeviceModelManagementService`、`DeviceTemplateActionController`、`SystemMqttConfigController`、`ControlInterfaceTestController`、`UserController`
- 数据：`device_brands`、`device_models`、`mqtt_client_configs`、用户表及设备模板/端口表

## 相关记录

- [系统操作手册流程重构](../../changes/2026-08-22-system-operation-manual-workflow.md)
- [DTU批量配置广播租户显示修复](../../changes/2026-08-18-dtu-broadcast-customer-label-visibility.md)
- [7.10 控制接口测试入口](../../changes/2026-08-05-control-interface-test.md)
- [控制接口测试展示 DTU 响应结果](../../changes/2026-08-07-control-interface-test-response.md)
- [设备型号与机柜设备实例边界](../../changes/2026-08-02-device-model-rack-instance-port-alignment.md)
- [设备型号与端口管理合并](../../changes/2026-08-12-device-model-port-management-integration.md)
- [型号端口数量以最终确认结果为准](../../changes/2026-08-13-device-model-confirmed-port-count.md)
- [设备样张标准化与2U默认型号](../../changes/2026-08-16-device-panel-samples-and-2u-model.md)
- [设备样张边缘与辅助端口识别修复](../../changes/2026-08-16-device-panel-edge-port-detection.md)
- [系统配置与固件升级页面精简](../../changes/2026-08-02-system-config-firmware-page-cleanup.md)
- [登录页系统名称与提示精简](../../changes/2026-08-01-login-page-copy.md)
- [认证用户短缓存与 DTU 监控分频刷新](../../changes/2026-08-01-auth-cache-monitor-refresh.md)
- [后台菜单与帮助文档独立滚动](../../changes/2026-08-01-independent-navigation-help-scroll.md)
- [MQTT 系统配置环境同步与联通测试](../../changes/2026-07-29-mqtt-system-config-runtime.md)
- [MQTT 配置编辑密码掩码](../../changes/2026-07-31-mqtt-password-edit-mask.md)
- [MQTT 配置租户 ID 改为选填](../../changes/2026-07-31-mqtt-config-optional-customer-id.md)
- [系统资源管理集中交付](../../changes/2026-07-23-system-resource-management.md)
- [服务中心指令查询与测试指令边界](../../changes/2026-08-14-service-command-query-center.md)
- [系统设备与 OTA 回归](../../regression/system-device-and-ota.md)
