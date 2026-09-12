# MQTT 规范与 WEB 门户 API 最终核对记录

> **历史核对记录，不是当前接口契约。** 当前 REST/MQTT 契约统一见 [INTERFACES.md](../../INTERFACES.md) 和 [MQTT协议源](../../线架系统功能需求与MQTT协议设计.md)。本文件中的“最终”仅指当时检查结论，不能覆盖后续迁移、命令闭环、身份规则或退役接口。

日期：2026-06-23

## MQTT 规范实现核对

依据：`docs/线架系统功能需求与MQTT协议设计.md`

### 已核对并补齐

- Topic 根路径、客户空间、DTU、patchpanel、jumper、env、broadcast 路径已按规范解析。
- MQTT 信封校验已覆盖 `msg_id`、`timestamp`、`dtu_id`、`type`，并保留 LWT 状态消息可省略 `msg_id` / `timestamp` 的规则。
- PatchPanel 主题中的 `{panel_id}` 必须与 payload `panel_id` 一致。
- UID 规则已覆盖：
  - `jumper_uid` 必须为 16 位大写十六进制。
  - 全 0 UID 视为 `null`。
  - 禁止使用 `"UNKNOWN"` 作为 UID。
  - `panel_uid` 必须为 24 位大写十六进制。
- 注册 payload 已校验：
  - `network_type` 只允许 `ethernet`、`wifi`、`4g`、`5g`。
  - `panel_count` 必须等于 `panels` 数组长度。
  - `address` 范围 `1~247`。
  - `position` 范围 `1~128`。
- DTU 状态 payload 已校验：
  - `network_status` 只允许 `online`、`offline`、`weak`。
  - `rs485_status` 只允许 `normal`、`error`、`busy`。
  - `panel_online` / `panel_offline` 范围 `0~128`。
- 端口事件已校验：
  - 只允许 `CONNECT`、`DISCONNECT`、`MOVE`。
  - 三种事件的 `jumper_uid` / `previous_jumper_uid` 组合符合规范。
- 非法告警已校验：
  - 只允许 `ILLEGAL_CONNECT`、`ILLEGAL_DISCONNECT`。
  - `severity` 只允许 `WARNING`、`CRITICAL`。
- 配线架状态与跳线汇总已校验端口状态、端口号和 UID。
- 控制指令已校验：
  - `SET_PORT_LED`、`READ_PANEL_STATUS`、`QUERY_JUMPER_STATUS`、`QUERY_ENV_SENSOR`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`QUERY_DTU_STATUS`、`OTA_UPGRADE`、`REBOOT`。
  - `OTA_UPGRADE` 已补齐 `firmware_url`、`firmware_version`、`file_size`、`checksum`、`checksum_type`、`force_upgrade` 校验。
- 指令响应已校验并回写 `commands`，同时新增 `command_logs`。
- 后端 MQTT consumer 明确拒收 `control` 主题，防止业务系统误消费自身下发指令。
- 广播配置已校验：
  - `customer_id`、`config_version`、`items`。
  - `force_apply` 必须为布尔值。
  - 配置项取值范围符合规范。

## WEB 门户 API 契约补齐

依据：`docs/LinkPanel_NMS_前端WEB门户_Codex执行设计文档.md`

### 本次新增/补齐 API

- `GET /api/dashboard/trends`
- `POST /api/files/upload`
- `GET /api/buildings/{buildingId}/floors`
- `GET /api/floors/{floorId}/rooms`
- `GET /api/floors/{floorId}/map`
- `POST /api/floors/{floorId}/map`
- `GET /api/floors/{floorId}/map-objects`
- `PUT /api/info-points/{id}/position`
- `PUT /api/info-points/positions/batch`
- `GET /api/info-points/{id}/link`
- `GET /api/info-points/{id}/qrcode`
- `GET /api/info-points/qrcodes/download`
- `GET /api/wiring-rooms/{roomId}/cabinets`
- `GET /api/cabinets`
- `POST /api/cabinets`
- `PUT /api/cabinets/{id}`
- `DELETE /api/cabinets/{id}`
- `GET /api/cabinets/{id}/rack-view`
- `PUT /api/devices/{id}/rack-position`
- `POST /api/relations/{id}/sync-to-dtu`
- `GET /api/relations/{id}/topology`
- `GET /api/alarms?status=ACTIVE&limit=10`

### 已有并确认可用于门户的 API

- `POST /api/auth/login`
- `GET /api/auth/me`
- `GET /api/dashboard/summary`
- 基础 CRUD：楼栋、楼层、房间、机柜、设备、端口、信息点。
- DTU：列表、详情、RS-485 链路、状态查询、跳线查询。
- 电子配线架：详情、端口、LED 指令、端口事件、端口告警。
- 交换机：列表、发现、采集、端口、MAC 表、VCT 检测。
- 端口关系：CRUD、重算、同步到 DTU、拓扑。
- 告警：列表、详情、确认、忽略、恢复、定位、建议。
- 全局搜索：`GET /api/search?q=...`

## 验证命令

- `mvn -q test`
- `npm run build`
- `git diff --check`
