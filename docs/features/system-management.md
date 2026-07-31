# 系统管理

## 范围与入口

【系统】一级菜单固定展示：系统配置、设备品牌、设备信息管理、设备端口管理、固件升级、用户管理、邮件通知、帮助文档。历史 DTU 管理与通知事件路由仅兼容旧链接，不显示为菜单。

## 当前功能

- 系统配置：维护 Broker URI、客户端 ID、用户、密码、根 Topic、选填的租户 ID 和启用状态，并展示 MQTT 联通状态。客户端 ID 大小写不敏感唯一且不可编辑；密码不返回明文，已配置密码在编辑时显示固定掩码 `********`，不修改直接保存会保留原密码，输入新值才执行替换。租户 ID 留空时数据库保存为 `NULL`，表示 MQTT 连接不绑定单一租户。
- MQTT 配置编辑的空密码参数使用 PostgreSQL 显式 `varchar` 类型，留空保存不得触发参数类型推断错误，也不得清除数据库中的原密码。
- 后端启动时将 `APP_MQTT_*` 环境变量同步到默认数据库配置并设为唯一启用配置；门户启用其他配置时自动停用原配置并触发 MQTT Gateway 重载。`mqtt://`、`mqtts://` 会分别规范化为 Paho 支持的 `tcp://`、`ssl://`。
- MQTT Gateway 始终随 Backend 加载；没有启用配置或 Broker 不可达时保持未连接并记录异常，不影响门户其他功能。Docker Compose 仍通过 `COMPOSE_PROFILES=mqtt-broker` 控制是否启动内置 Mosquitto，留空则使用外部 Broker。
- “测试”操作使用当前记录中的 Broker、客户端 ID、用户和密码执行真实 MQTT 登录，结果记录为正常或异常。租户类型不再展示或由用户编辑，数据库内部值自动维护。
- 设备品牌：维护唯一品牌编号和唯一品牌名称，支持新增、编辑、删除。
- 设备信息管理：维护设备型号主数据，不表示机柜设备实例；设备型号和设备名称分别唯一，类型仅允许交换机、配线架、DTU设备，并关联品牌与 U 高度。
- 设备端口管理：为既有设备型号上传 JPG/JPEG/PNG 样张、维护端口数量、识别/编辑/删除端口坐标并保存。端口名称可通过双击图片热区或表格名称编辑。
- 固件升级：见 [DTU 监控与固件升级](dtu-monitoring-and-ota.md)。
- 用户管理：固定超级管理员 `admin` 维护普通管理员；新建或重置密码后首次登录强制改密。
- 帮助文档：只读展示完整协议，发布副本为 `frontend/public/docs/mqtt-protocol.md`。

## 权限与结果

- 写操作仅对 `SUPER_ADMIN/ADMIN` 开放；用户维护仅超级管理员可执行。
- 前端按钮可见性和后端 `@PreAuthorize` 必须同时校验。
- 唯一性冲突返回明确冲突信息；失败写操作必须回滚，不能出现数据库已写入但页面提示登录失效。
- 前端只有真实 HTTP 401 才提示登录失效，403、409、428 和 5xx 分别展示对应错误。

## 主要入口

- 前端：`frontend/src/layout/AdminLayout.vue`、`frontend/src/pages/SystemConfigPage.vue`、`DeviceTemplatePage.vue`、`FirmwareUpgradePage.vue`、`HelpDocumentPage.vue`
- 后端：`DeviceBrandController`、`SystemMqttConfigController`、`DeviceTemplateActionController`、`UserController`
- 数据：`device_brands`、`device_models`、`mqtt_client_configs`、用户表及设备模板/端口表

## 相关记录

- [MQTT 系统配置环境同步与联通测试](../changes/2026-07-29-mqtt-system-config-runtime.md)
- [MQTT 配置编辑密码掩码](../changes/2026-07-31-mqtt-password-edit-mask.md)
- [MQTT 配置租户 ID 改为选填](../changes/2026-07-31-mqtt-config-optional-customer-id.md)
- [系统资源管理集中交付](../changes/2026-07-23-system-resource-management.md)
- [系统设备与 OTA 回归](../regression/system-device-and-ota.md)
