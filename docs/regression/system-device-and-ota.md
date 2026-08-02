# 系统设备与 OTA 回归

## 设备品牌与型号

- [ ] 品牌编号、品牌名称分别唯一；新增、编辑冲突返回 409 且不残留写入。
- [ ] 菜单名称为“设备型号管理”；型号只保存型号、类型、品牌、端口数量、样张和 U 高度，不展示、提交或查询设备名称。
- [ ] 设备型号唯一；类型只允许交换机、配线架、DTU设备，U 高度、端口数量和品牌关联保存后刷新保持。
- [ ] 新增成功后页面显示成功；后端 500 不被误提示为 token 失效。

## 设备端口

- [ ] 只能选择既有设备型号，不可在端口页自由创建型号，页面不展示设备名称属性。
- [ ] 样张仅接受 JPG/JPEG/PNG，端口数量必填。
- [ ] 普通网络和代理环境均可执行识别。
- [ ] 双击图片热区或表格端口名称可编辑，例如 AUX1 改为 24。
- [ ] 坐标修改、删除、保存后刷新保持，图片与热区等比例对齐。

## MQTT 配置与用户

- [ ] 使用 `docker compose --env-file .env up -d --force-recreate backend` 后，Broker URI、客户端 ID、用户、密码配置状态、根 Topic和租户 ID 与 `APP_MQTT_*` 一致，默认记录成为唯一启用配置。
- [ ] `COMPOSE_PROFILES=mqtt-broker` 时普通 `docker compose up -d` 创建 `smart-patch-mosquitto`；`COMPOSE_PROFILES=` 时不创建该容器，Backend 仍可启动并连接 `APP_MQTT_BROKER_URI` 指向的外部 Broker。
- [ ] `COMPOSE_PROFILES` 只控制内置 Broker 容器；MQTT Gateway 始终装配，不存在 `APP_MQTT_ENABLED` 全局关闭开关。
- [ ] `MQTT_PORT` 只改变内置 Mosquitto 的宿主机映射，不覆盖外部 `APP_MQTT_BROKER_URI` 端口。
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

- [ ] 未注册 DTU 的 status/env/panel/response 原始消息先进入 `mqtt_inbound_inbox` 并标记 `WAITING_DTU`，不得因业务事务回滚而丢失。
- [ ] 相同且大小写完全一致的 `customer_id + dtu_id` REGISTER 成功后按接收顺序重放等待消息；不同租户或不同大小写不得互相认领。
- [ ] Topic 与 Payload 的 `dtu_id` 必须完全一致；不强制大写，大小写不一致时拒绝并记录错误。
- [ ] 当前唯一启用配置绑定租户时拒绝其他租户上行并保留失败记录；未绑定租户时允许当前 Broker 下所有租户，停用配置的租户不得进入白名单。
- [ ] “刷新”必须要求先选择 DTU，并只向该 DTU 的 `{customer_id}/dtu/{dtu_id}/control` 下发 `QUERY_DTU_STATUS(target=dtu)` 与 `QUERY_ENV_SENSOR(target=all)`。
- [ ] “刷新”成功提示展示两个真实命令号，不将“已下发”提示为 DTU 已执行成功。
- [ ] DTU监控大屏自动刷新只查询数据库：快照每 5 秒、趋势每 60 秒；切换 DTU 立即加载两者，切换趋势范围只加载趋势，主动刷新等待上报后加载两者。
- [ ] “DTU发现”位于顶部“刷新”旁，只对 `SUPER_ADMIN/ADMIN/OPERATOR` 可见，并调用真实 `/api/mqtt/broadcast/discover` 接口。
- [ ] “DTU发现”使用已启用 MQTT 配置中的 `customer_id`；配置未绑定租户时发送 `customer_id: ""` 并发现所有租户，没有任何已登记 DTU 时仍可发布首次发现。
- [ ] 广播发布成功展示真实 `msgId`，等待覆盖 DTU 最多 3 秒随机延迟的 5 秒平台窗口后自动刷新 DTU 列表和当前监控数据。
- [ ] 发现请求状态接口按 requestId 返回响应数量、设备列表和 5 秒超时状态；页面不得把“已发布”提示为“DTU 已响应”。
- [ ] 未启用 MQTT 配置时不发布广播并给出明确提示；已启用但未配置 `customer_id` 时允许发布全租户发现广播。
- [ ] “新增DTU”写入 `CUSTOM` 来源；保存后回读真实记录，默认 `DTU-001` 和迁移前已有记录仍可编辑。
- [ ] 自定义 DTU 可更新名称、IP、租户和备注，编码不可修改；删除前二次确认，成功后列表和监控数据同步刷新。
- [ ] 携带 `discovery_request_id` 的 REGISTER 将 DTU 单向标记为 `DISCOVERED`；后续普通 REGISTER 不得恢复为 `CUSTOM`。
- [ ] 7.14 同步 DTU 显示来源，编辑/删除按钮禁用；直接 PUT/DELETE `/api/dtus/{id}` 均返回 `409`，刷新和控制功能仍可用。
- [ ] 默认配置下，MQTT 主动发布 DEBUG 日志包含 Topic、QoS、retained、消息大小和完整 JSON；Paho 接受后输出确认日志。
- [ ] MQTT 被动接收 DEBUG 日志包含 Topic、QoS、retained、duplicate、消息大小和完整 JSON；处理完成后包含协议 `msgId`、类型和重复状态。
- [ ] MQTT 未连接、发布异常和接收处理异常使用 ERROR；设置 `BACKEND_LOG_LEVEL=INFO` 后不再输出完整 MQTT Payload。

## OTA

- [ ] 页面可下载文件名为 `manifest.yml` 的模板，内容包含 `firmware_version`、`checksum`、`checksum_type`、`force_upgrade` 及 checksum 生成说明。
- [ ] ZIP 缺少标准 manifest、包含多个 manifest/多个 BIN、解压后超限、非法 `force_upgrade`、checksum 位数或实际值错误时均返回明确错误，且不落盘固件。
- [ ] 【系统配置】页面不显示 `APP_MQTT_*` 启动同步与 Gateway 单运行配置提示，配置维护和“测试”操作仍可正常使用。
- [ ] 【固件升级】不显示“支持 .zip”标签、升级闭环说明或总设备/待升级/升级中/已升级/升级失败汇总卡。
- [ ] “刷新状态”与“搜索 DTU / customer_id / 版本”处于同一工具栏，点击后仍调用真实 `/api/ops-monitor/dtus`，状态单选筛选和 5 秒自动刷新保持有效。
- [ ] DTU 列表与监控大屏的 `customer_id + dtu_id` 一致。
- [ ] ZIP 校验 manifest、固件、文件大小和 checksum，返回 HTTP/HTTPS 地址。
- [ ] 无权限账号无法上传或升级。
- [ ] 单台/批量下发显示真实命令号；“已下发”不显示为“升级完成”。
- [ ] 正确展示 DOWNLOADING/VERIFYING/FLASHING/SUCCESS/FAILED 及 1021~1025。
- [ ] 新 OTA 下发后只读取发布时间之后、目标版本一致的 status，并只读取 `original_msg_id` 等于最新命令号的 response；旧任务消息不得污染状态。
- [ ] `response.success=true`、`restart_required=true` 或 `ota_status=SUCCESS` 时仍显示等待重启确认，命令不提前完成；重启后 register 新版本与目标版本一致才确认最终成功。
- [ ] 1021~1025 分别提示无需升级、校验值、下载地址/网络、固件写入和存储空间处理建议；FAILED 缺少错误码时也不得显示为 `-`。
