# DTU 监控与固件升级

## 身份与数据源

DTU 身份固定为 `customer_id + dtu_id`。DTU监控大屏和【系统 > 固件升级】共同读取 `/api/ops-monitor/dtus`，不得创建另一套设备编号或使用前端模拟数据。

DTU 只能由 MQTT REGISTER 同步。REGISTER 同时创建或更新统一设备资产；型号、可选 IP 和安装位置在【设备管理】维护。历史未注册自定义 DTU 归档隐藏，监控页不提供台账增删改。

【系统 > 控制接口测试】复用同一未归档 DTU 身份，并从 `dtu_panels`、统一设备端口和 MQTT/NMS 已上报端口读取真实配线架与端口；不建立测试台账或前端模拟数据。

`dtu_id` 不强制使用大写，但 Topic 和消息信封必须大小写敏感地完全一致；REGISTER、status、env、panel 和 response 必须保持相同格式，系统不会以忽略大小写查询合并设备。

## 监控

- 展示注册、心跳、RS-485、配线架在线数、CPU、内存、硬件温度、环境温湿度和趋势。1小时固定60个分钟桶，24小时固定24个小时桶，7天固定168个小时桶；无数据时间桶为空值。
- “最后心跳”依据 7.4 DTU 状态/心跳（上行）更新：只要平台收到 DTU 真实上报的 `dtu/{dtu_id}/status`（信封携带 `timestamp`），无论 `network_status` 为 online/offline/weak 都刷新 `heartbeat_time`，不依赖 payload 业务参数；仅 Broker 代发的 LWT（`{online:false, reason:CONNECTION_LOST}`，无 `timestamp`，非 DTU 真实心跳）不刷新心跳。
- 趋势支持历史窗口导航：1 小时（分钟桶）每步后退/前进 30 分钟，24 小时（小时桶）每步 24 小时，7 天（小时桶）不支持滚动。左滚不得早于 7 天前（数据库仅保留 7 天数据），右端不得晚于现在；窗口标签实时显示当前时间范围。回看历史期间暂停趋势 60 秒自动轮询（快照 5 秒轮询继续），切换 DTU/范围或点击“回到最新”后恢复。
- 环境传感器上报的 `temperature`、`humidity`、`sensor_update_time` 均为可选字段。处理时先检查 `sensor_update_time`：为空或未传时仅记录 INFO，不写入 `dtu_env_readings`；有有效采样时间时才保存本次温湿度读数，温度或湿度本身可为空。
- 自动轮询只读取 Backend 已持久化的数据，不主动下发 MQTT 命令：当前 DTU 最新快照每 5 秒刷新，历史趋势每 60 秒刷新（回看历史时暂停）。切换 DTU 时立即加载快照和趋势并回到最新窗口，切换 `1h/24h/7d` 范围时只立即重载趋势并回到最新窗口。
- 顶部“刷新”只针对当前选中的 `customer_id + dtu_id`，通过后端下发 `QUERY_DTU_STATUS` 与 `QUERY_ENV_SENSOR`，并展示两个真实命令号。
- 主动“刷新”下发成功后等待 DTU 上报，再立即读取最新快照和趋势；发布成功仍不等于 DTU 已执行成功。
- 顶部“DTU发现”按当前启用 MQTT 配置发布 `broadcast/dtu/discover`；配置绑定租户时使用其 `customer_id`，未绑定租户时发送空字符串并按 7.14 发现所有租户。即使尚无已登记 DTU，也可用于首次部署发现。平台记录发现请求和 REGISTER 响应，页面在 5 秒窗口后展示响应设备数或明确超时，再刷新设备列表。
- 顶部只保留刷新和 DTU发现；选择项只显示 DTU ID，不显示名称或来源。`POST/PUT/DELETE /api/dtus` 拒绝台账写入。
- REGISTER `uptime` 必须是非负毫秒时长，明显为 Unix 毫秒时间戳时拒绝并保留入站错误；页面按“天/小时/分钟/秒”完整展示，并以最后 REGISTER 为在线运行基准。
- 配线架总数来自最后 REGISTER；在线数来自最后有效 STATUS，离线数由总数减在线数。LWT 或180秒心跳超时后在线数为0、离线数等于总数。
- “刷新”与“DTU发现”仅 `SUPER_ADMIN/ADMIN/OPERATOR` 可见，后端接口继续执行角色和租户校验。
- MQTT 历史和状态查询按 `customer_id + dtu_id` 隔离。
- 所有 MQTT 上行先写入独立收件箱；未知 DTU 消息进入 `WAITING_DTU`，相同且大小写完全一致的 REGISTER 入库后自动按接收顺序重放。协议失败保留原始报文和错误原因，不进入业务表。
- MQTT 租户范围只依据当前唯一启用配置：绑定租户时只处理该租户上行，未绑定租户时允许当前 Broker 下所有租户；备用或停用配置不得扩展白名单。
- Backend 业务包默认 DEBUG：每条 MQTT 主动发布和被动接收均记录 Topic、QoS、状态、消息大小和完整 JSON，被动处理完成后追加 `msgId`、类型和重复状态。生产环境通过 `BACKEND_LOG_LEVEL=INFO` 关闭完整报文日志。

## OTA

- 页面提供 `manifest.yml` 模板下载。上传 ZIP 时仅允许一个 `manifest.yml/.yaml` 和一个 `.bin`，后端限制解压后条目大小，严格校验 `force_upgrade` 布尔值、文件大小及 MD5/SHA256 的十六进制长度和实际值。
- `firmware_url` 必须是 DTU 可访问且在授权域名范围内的 HTTP/HTTPS 地址，不能使用浏览器 `blob:` URL。
- 支持单台/批量 `OTA_UPGRADE`、强制升级、进度、响应、重启标识和错误码 1021~1025。
- 列表只关联最新 OTA 命令发布后的 status，并按命令号关联 response，目标版本不匹配的旧消息不得污染新任务。
- `response.success=true` 和 `ota_status=SUCCESS` 均不直接判定最终成功；命令保持运行中，只有重启后 REGISTER 的 `firmware_version` 等于目标版本才关闭任务并显示已升级。
- 1021~1025 分别展示已是目标版本、校验失败、下载失败、写入失败和空间不足，并提供对应检查建议；缺少错误码的 FAILED 也显示明确异常提示。
- 固件升级页面保留状态单选筛选和搜索，不展示独立的状态汇总卡；列表移除技术性的 checksum 算法列、重复的等待升级辅助文字和最近结果列，状态列只保留状态标签与真实进度条；固件包详情和 DTU 详情仍保留校验算法、OTA 阶段、错误码及最近结果。“刷新状态”与 DTU/customer_id/版本搜索框位于同一工具栏，继续调用真实 DTU 状态查询接口。

## 相关记录

- [系统配置与固件升级页面精简](../../changes/2026-08-02-system-config-firmware-page-cleanup.md)
- [OTA 协议闭环审计与 manifest 模板](../../changes/2026-08-02-ota-protocol-audit.md)
- [趋势窗口导航与 7.4 心跳更新](../../changes/2026-08-07-ops-monitor-trend-nav-and-heartbeat.md)

## 权限

固件上传与升级仅 `SUPER_ADMIN/ADMIN` 可执行，前端控制按钮可见性，后端 `@PreAuthorize` 兜底。

## 主要入口

`frontend/src/pages/OpsMonitorPage.vue`、`FirmwareUpgradePage.vue`；后端 `OpsMonitorController`、`NmsDtuPortalController`、MQTT 指令与消息处理服务。

## 相关记录

- [MQTT 入站可靠性、未知 DTU 重放与发现闭环](../../changes/2026-07-31-mqtt-inbound-reliability.md)
- [系统资源管理集中交付](../../changes/2026-07-23-system-resource-management.md)
- [系统设备与 OTA 回归](../../regression/system-device-and-ota.md)
- [7.10 控制接口测试入口](../../changes/2026-08-05-control-interface-test.md)
