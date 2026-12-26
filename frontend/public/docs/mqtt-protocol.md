# 线架系统 DTU ↔ 业务系统（SPP）MQTT 协议定义

> 版本：v3.0（2026-12-24）
> 依据：当前 `backend/app.py` / `backend/config.py` / `backend/modules/mqtt_client.py` 实际实现整理。
> 本文档取代旧文档《线架系统功能需求与MQTT协议设计.md》中的 MQTT 协议章节；若两者不一致，以本文档和代码为准。

---

## 1. 约定与基础概念

### 1.1 主题命名参数

| 参数 | 说明 | 默认值 |
| --- | --- | --- |
| `topic_prefix` | 根主题前缀 | `线架系统` |
| `customer_id` | 客户 ID（租户标识） | `default_customer` |
| `dtu_id` | DTU 唯一标识 | `dtu_001` |
| `panel_id` | 配线架逻辑 ID | `PANEL_{dtu_id}_{address}`（可通过 `panel_id_mapping` 自定义） |

### 1.2 数据格式约定

- 所有载荷均为 UTF-8 JSON 对象；时间戳、轮询时间、运行时长、`sensor_update_time` 均为**毫秒**（Unix ms）。
- `jumper_uid` 类字段（卡号）统一为 **16 位大写十六进制**：
  - 前 4 位 = DTU 前缀（`dtu_config.uid_prefix` 显式配置，否则由本机 MAC CRC16 派生，兜底取 `dtu_id` 末尾数字）；
  - 后 12 位 = 硬件卡号（线架 0x03/0x10 固定 6 字节，12 位 hex）。
  - 例：`65C3A145751F5301`（DTU 前缀 `65C3` + 卡号 `A145751F5301`）。
- 平台下发期望卡号（`SYNC_*`、`jumper_uid`）**兼容 12 位或 16 位**：
  - 16 位：DTU 自动剥掉前 4 位只用后 12 位；
  - 12 位：原样当作硬件卡号；
  - `null` / 空字符串：表示清除该端口期望卡号；
  - 其他长度或非十六进制：参数错误（`error_code=1006`，批量同步为 `1007`）。
- `panel_uid`：线架自身硬件 UID，**24 位小写十六进制**（换架后会变）。
- 端口号 `port_id`：**1–24**。
- `address`：线架 Modbus 从机地址（1–247）。
- 状态/消息中的 `null` 是合法值，平台需按可选字段处理。

### 1.3 统一消息信封

所有 MQTT 业务消息（LWT 除外）使用统一信封：

```json
{
  "msg_id": "hbt_1798017812166_d35413",
  "timestamp": 1798017812166,
  "dtu_id": "dtu_001",
  "type": "REGISTER|STATUS|EVENT|ALARM|CONTROL|RESPONSE|DISCOVER|CONFIG",
  "payload": {}
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `msg_id` | string | 发送方生成的唯一消息 ID，用于去重与关联响应 |
| `timestamp` | long | 发送方时间，Unix 毫秒 |
| `dtu_id` | string | 本机 DTU ID；平台下发广播消息时固定填 `"PLATFORM"` |
| `type` | string | 消息类型，与主题语义一致 |
| `payload` | object | 业务载荷 |
| `original_msg_id` | string | **可选，仅出现在“对平台控制指令的响应”中**（见 1.4） |

### 1.4 `original_msg_id`（控制指令回传 msg_id）【重要】

平台通过 `dtu/{dtu_id}/control` 下发控制指令时，DTU 在所有返回消息中回传该指令信封的 `msg_id`：

- **位置：同时写入消息顶层 `original_msg_id` 与 `payload.original_msg_id`**（两处值相同，平台从任一位置读取均可）。
- **覆盖范围**：
  - 所有在 `dtu/{dtu_id}/response` 上返回的 `RESPONSE`（`SET_PORT_LED`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`REBOOT`、`OTA_UPGRADE` 初始响应/错误响应、`OTA_CANCEL`、未知指令等）；
  - 查询类指令返回的状态消息：`QUERY_DTU_STATUS` → `dtu/{dtu_id}/status`；`QUERY_JUMPER_STATUS` → `jumper/{dtu_id}/status`；`QUERY_ENV_SENSOR` → `env/{dtu_id}/sensor`；
  - `READ_PANEL_STATUS` → 发到 `patchpanel/{dtu_id}/{panel_id}/status` 的 `RESPONSE`；
  - 广播批量配置 `BROADCAST_CONFIG` 的响应（`original_msg_id` 为广播 CONFIG 指令的 `msg_id`，缺省时回退 `cfg_{config_version}`）。
- **不带 `original_msg_id` 的消息**（硬件主动上报）：周期心跳 `dtu/status`、周期/事件触发的 `patchpanel/.../status`、端口 `event`、非法 `alarm`、周期环境数据 `env/sensor`、OTA 进度消息 `ota_status` 等。
- **平台判定规则**：收到消息若存在 `original_msg_id` 且等于平台下发过的控制指令 `msg_id`，即为对该指令的响应；否则为硬件主动上报。
- 一次查询可能同时伴随周期上报（例如查询 DTU 状态后 30 秒内又收到一次周期心跳）；周期心跳不带 `original_msg_id`，平台按 `msg_id` 去重即可。

> 示例（`SET_PORT_LED` 响应）：
> ```json
> {
>   "msg_id": "rsp_1798017812406_15de59",
>   "timestamp": 1798017812407,
>   "dtu_id": "dtu_001",
>   "type": "RESPONSE",
>   "original_msg_id": "plat_led_005",
>   "payload": {
>     "original_msg_id": "plat_led_005",
>     "command": "SET_PORT_LED",
>     "success": false,
>     "result": {},
>     "error_code": 1003,
>     "error_message": "端口号非法: 999"
>   }
> }
> ```

---

## 2. 主题与 QoS 总表

以默认 `topic_prefix=线架系统`、`customer_id=default_customer`、`dtu_id=dtu_001` 为例：

| 消息 | 主题 | 方向 | QoS | Retain |
| --- | --- | --- | --- | --- |
| 注册 `REGISTER` | `线架系统/{customer_id}/dtu/{dtu_id}/register` | DTU → 平台 | 1 | false |
| DTU 状态/心跳 `STATUS` | `线架系统/{customer_id}/dtu/{dtu_id}/status` | DTU → 平台 | 1 | false |
| 控制指令 `CONTROL` | `线架系统/{customer_id}/dtu/{dtu_id}/control` | 平台 → DTU | 1 | false |
| 指令响应 `RESPONSE` | `线架系统/{customer_id}/dtu/{dtu_id}/response` | DTU → 平台 | 1 | false |
| 端口事件 `EVENT` | `线架系统/{customer_id}/patchpanel/{dtu_id}/{panel_id}/event` | DTU → 平台 | 1 | false |
| 非法告警 `ALARM` | `线架系统/{customer_id}/patchpanel/{dtu_id}/{panel_id}/alarm` | DTU → 平台 | 1 | false |
| 配线架状态 `STATUS` | `线架系统/{customer_id}/patchpanel/{dtu_id}/{panel_id}/status` | DTU → 平台 | 0 | false |
| 跳线状态汇总 `STATUS` | `线架系统/{customer_id}/jumper/{dtu_id}/status` | DTU → 平台 | 0 | false |
| 环境传感器 `STATUS` | `线架系统/{customer_id}/env/{dtu_id}/sensor` | DTU → 平台 | 0 | false |
| 发现广播 `DISCOVER` | `{topic_prefix}/broadcast/dtu/discover` | 平台 → 所有 DTU | 1 | false |
| 批量配置广播 `CONFIG` | `{topic_prefix}/broadcast/dtu/config` | 平台 → 所有 DTU | 1 | false |
| LWT 遗嘱 `STATUS` | `线架系统/{customer_id}/dtu/{dtu_id}/status` | Broker → 平台 | 1 | false |

**DTU 订阅的主题**（连接成功后自动订阅，重连后自动重订阅）：
- `{topic_prefix}/{customer_id}/dtu/{dtu_id}/control`（QoS 1）
- `{topic_prefix}/broadcast/dtu/discover`（QoS 1）
- `{topic_prefix}/broadcast/dtu/config`（QoS 1）
- 可选：Web 端配置的 MQTT 订阅主题列表（默认 `serial_gateway/in`，属串口网关转发功能，非业务协议）

**LWT 遗嘱消息**（连接时注册到 Broker，异常断线时 Broker 代发）：

```json
{
  "dtu_id": "dtu_001",
  "type": "STATUS",
  "payload": {"online": false, "reason": "CONNECTION_LOST"}
}
```
（LWT 固定载荷无 `msg_id`/`timestamp`；Topic 与 QoS 1 / retain false 见上表。平台收到此消息应把 DTU 判为离线。）

**在线判定**：平台以 `dtu/{dtu_id}/status` 心跳为准，超过 **180 秒**未收到心跳视为 DTU 离线（心跳默认间隔 60s，可配置；现场常见配置为 30s）。
正常的心跳/状态消息**不包含** `online: true` 字段；只有 LWT 遗嘱带 `payload.online=false`。

**重连行为**：DTU 与 Broker 重连后自动重订阅上述主题并重新发送一次 `REGISTER`，随后恢复心跳；断线期间暂存的端口事件会在重连后补发（QoS 1，可能产生重复，平台按 `msg_id`/`event_id` 去重）。

---

## 3. 上行消息

### 3.1 DTU 注册 `REGISTER`

- 主题：`{topic_prefix}/{customer_id}/dtu/{dtu_id}/register`
- QoS 1
- 触发时机：MQTT 连接成功（及每次重连）并完成订阅后；新线架注册/换架接管后；收到 `DISCOVER` 广播响应；平台 `QUERY_...` 之外的手动注册（Web 端「手动注册」）。

```json
{
  "msg_id": "reg_1798017812111_a1b2c3",
  "timestamp": 1798017812111,
  "dtu_id": "dtu_001",
  "type": "REGISTER",
  "payload": {
    "firmware_version": "v1.0.4",
    "hardware_version": "v1.0",
    "panel_count": 2,
    "network_type": "ethernet",
    "signal_strength": null,
    "uptime": 94862250,
    "panels": [
      {"panel_id": "PANEL_dtu_001_3", "address": 3, "position": 1, "panel_uid": "590012001100004c30313356"},
      {"panel_id": "PANEL_dtu_001_5", "address": 5, "position": 2, "panel_uid": "220016001100004c30313356"}
    ],
    "discovery_request_id": null
  }
}
```

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `firmware_version` | string | 是 | DTU 固件版本 |
| `hardware_version` | string | 是 | DTU 硬件版本（默认 `v1.0`） |
| `panel_count` | int | 是 | 已绑定线架数量，与 `panels` 长度一致 |
| `network_type` | string | 是 | `ethernet` / `wifi` / `cellular` |
| `signal_strength` | int/null | 否 | 无线信号强度 dBm；以太网为 `null` |
| `uptime` | long | 是 | 设备运行时长（整机 uptime，来自 `/proc/uptime`），毫秒 |
| `panels` | array | 是 | 已绑定线架列表 |
| `panels[].panel_id` | string | 是 | 线架逻辑 ID（默认 `PANEL_{dtu_id}_{address}` 或自定义映射） |
| `panels[].address` | int | 是 | Modbus 从机地址 |
| `panels[].position` | int | 是 | 注册列表顺序（1..N） |
| `panels[].panel_uid` | string | 是 | 线架硬件 UID（24 位小写十六进制） |
| `discovery_request_id` | string/null | 是 | 响应 `DISCOVER` 时回传该广播的 `request_id`；主动注册为 `null` |

### 3.2 DTU 状态/心跳 `STATUS`

- 主题：`{topic_prefix}/{customer_id}/dtu/{dtu_id}/status`
- QoS 1
- 触发时机：
  - 周期心跳（`heartbeat_interval`，默认 60s；现场常配 30s）；
  - 每轮线架地址段扫描结束后（`force` 立即上报）；
  - 发送端口事件 / 非法告警之后（`force`）；
  - 响应 `DISCOVER` 广播；
  - 平台 `QUERY_DTU_STATUS` 查询（此时带 `original_msg_id`）。
- 该主题同时承载 **OTA 进度消息**（见 4.9，类型同为 `STATUS`，但 `payload` 为 OTA 字段，平台按 `payload.ota_status` 是否存在区分）。

```json
{
  "msg_id": "hbt_1798017812166_d35413",
  "timestamp": 1798017812166,
  "dtu_id": "dtu_001",
  "type": "STATUS",
  "original_msg_id": "plat_dtu_001",
  "payload": {
    "cpu_usage": 28.0,
    "memory_usage": 44.0,
    "temperature": 34.9,
    "network_status": "online",
    "panel_online": 2,
    "panel_offline": 0,
    "uptime": 94862250,
    "screen_connected": true,
    "mqtt_connected": true,
    "rs485_status": "normal",
    "original_msg_id": "plat_dtu_001"
  }
}
```
> 周期心跳/事件触发的状态消息不带 `original_msg_id`（顶层与 payload 均无）；仅 `QUERY_DTU_STATUS` 查询响应会带上。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `cpu_usage` | float/null | CPU 使用率 % |
| `memory_usage` | float/null | 内存使用率 % |
| `temperature` | float/null | DTU 主板温度 ℃ |
| `network_status` | string | `online` / `weak`（仅无线且信号弱）/ `offline` |
| `panel_online` | int | 最近 60s 内 24 路端口均成功读卡的线架数量 |
| `panel_offline` | int | `len(panel_config) - panel_online` |
| `uptime` | long | 整机运行时长（ms） |
| `screen_connected` | bool | 串口屏是否连接 |
| `mqtt_connected` | bool | MQTT 当前是否连接（冗余自检） |
| `rs485_status` | string | `normal` / `error` |
| `original_msg_id` | string? | 仅查询响应时出现 |

### 3.3 端口事件 `EVENT`

- 主题：`{topic_prefix}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/event`
- QoS 1
- 触发时机：物理状态变化时（每轮读卡对比上一次记录）。

```json
{
  "msg_id": "evt_1798017812500",
  "timestamp": 1798017812500,
  "dtu_id": "dtu_001",
  "type": "EVENT",
  "payload": {
    "panel_id": "PANEL_dtu_001_5",
    "port_id": 13,
    "event_type": "DISCONNECT",
    "event_id": "evt_a1b2c3d4",
    "jumper_uid": null,
    "previous_jumper_uid": "65C3839B75215301"
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `panel_id` | string | 配线架逻辑 ID |
| `port_id` | int | 端口 1–24 |
| `event_type` | string | `CONNECT` / `DISCONNECT` / `MOVE` |
| `event_id` | string | 事件唯一 ID（`evt_` + 8 位随机 hex） |
| `jumper_uid` | string/null | 当前读到的 UID（16 位）；拔出为 `null` |
| `previous_jumper_uid` | string/null | 变化前的 UID（16 位）；`CONNECT` 为 `null`，`MOVE`/`DISCONNECT` 为旧 UID |

事件判定：

| 当前 uid | 上次 uid | event_type |
| --- | --- | --- |
| 有效 UID | `null` | `CONNECT` |
| `null` | 有效 UID | `DISCONNECT` |
| 有效 UID A | 有效 UID B（A≠B） | `MOVE` |
| 不变 / 相同 | — | 不上报 |

> 发送失败（MQTT 断线瞬间）时 DTU 会暂存事件，重连后补发。

### 3.4 非法告警 `ALARM`

- 主题：`{topic_prefix}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/alarm`
- QoS 1
- 触发条件（严格按代码实现整理）：
  - **仅当该端口已配置期望卡号**（通过 `SYNC_PORT_MAPPING` / `SYNC_ALL_MAPPING` 同步过非空 `expected`）且当前轮询结果与之不符；
  - 当前读到有效卡但 `uid != expected` → `ILLEGAL_CONNECT`；
  - 当前未读到卡（期望有卡） → `ILLEGAL_DISCONNECT`；
  - **未配置期望卡号的端口读到卡（非法插入）不上报告警**，只在配线架/跳线状态里体现为 `status=ILLEGAL`（红灯）；平台可据此区分：`ILLEGAL` + `jumper_uid != null` = 非法插入（红）；`ILLEGAL` + `jumper_uid == null` = 非法拔出（蓝，配合 `expected_jumper_uid`/`previous_jumper_uid`）。
  - `dtu_config.alarm_enabled=false` 时不上报告警。
- **去重与升级规则（防止刷屏）**：
  - 同一端口同一告警类型首次产生：上报 1 条 `WARNING`；
  - 连续第 3 个轮询周期仍未恢复（且类型未变）：上报 1 条 `CRITICAL`；
  - 之后持续异常**不再重复上报**；
  - 恢复正常（实际卡号等于期望，或无卡且无期望）后内部计数清零；再次异常重新从 `WARNING` 开始；
  - 告警类型在 `ILLEGAL_CONNECT` 与 `ILLEGAL_DISCONNECT` 间切换时视为新告警，从 `WARNING` 重新上报。

```json
{
  "msg_id": "alm_1798017813412",
  "timestamp": 1798017813412,
  "dtu_id": "dtu_001",
  "type": "ALARM",
  "payload": {
    "panel_id": "PANEL_dtu_001_5",
    "port_id": 13,
    "alarm_type": "ILLEGAL_DISCONNECT",
    "severity": "CRITICAL",
    "expected_jumper_uid": "65C3839B75215301",
    "actual_jumper_uid": null,
    "description": "端口13期望跳线65C3839B75215301，实际未读到"
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `panel_id` | string | 配线架逻辑 ID |
| `port_id` | int | 端口 1–24 |
| `alarm_type` | string | `ILLEGAL_CONNECT` / `ILLEGAL_DISCONNECT` |
| `severity` | string | `WARNING`（首次）/ `CRITICAL`（连续 3 轮未恢复） |
| `expected_jumper_uid` | string | 期望 UID（16 位，必填非空） |
| `actual_jumper_uid` | string/null | 实际 UID（16 位）；未读到为 `null` |
| `description` | string | 中文描述 |

### 3.5 配线架状态 `STATUS`

- 主题：`{topic_prefix}/{customer_id}/patchpanel/{dtu_id}/{panel_id}/status`
- QoS 0
- 触发时机：
  - 每次该线架成功读卡后（每个地址段轮询周期，约每 5s 一轮，视 `poll_interval_ms` 与轮询耗时）；
  - 线架被判定离线时立即发布一次（`online=false`，所有端口 `UNKNOWN`）；
  - 平台解除绑定（unbind）时发布一次（`online=false`）。
- **平台主动查询 `READ_PANEL_STATUS`** 的 `RESPONSE` 也发到这个主题（但消息 `type=RESPONSE`，结构见 4.6，与周期 `STATUS` 不同）。

```json
{
  "msg_id": "pst_1797997571182",
  "timestamp": 1797997571182,
  "dtu_id": "dtu_001",
  "type": "STATUS",
  "payload": {
    "panel_id": "PANEL_dtu_001_5",
    "position": 5,
    "address": 5,
    "panel_uid": "220016001100004c30313356",
    "online": true,
    "last_poll_time": 1797997571182,
    "ports": [
      {"port_id": 3, "status": "CONNECTED", "jumper_uid": "65C3A245751F5301",
       "expected_jumper_uid": "65C3A245751F5301", "previous_jumper_uid": null},
      {"port_id": 13, "status": "ILLEGAL", "jumper_uid": null,
       "expected_jumper_uid": "65C3839B75215301", "previous_jumper_uid": "65C3839B75215301"},
      {"port_id": 14, "status": "ILLEGAL", "jumper_uid": "65C3839B75215301",
       "expected_jumper_uid": null, "previous_jumper_uid": null},
      {"port_id": 1, "status": "DISCONNECTED", "jumper_uid": null,
       "expected_jumper_uid": null, "previous_jumper_uid": null}
    ]
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `panel_id` | string | 配线架逻辑 ID |
| `position` | int | 物理级联顺序（默认等于 `address`） |
| `address` | int | Modbus 地址 |
| `panel_uid` | string/null | 线架硬件 UID（24 位小写 hex）；换架后变化 |
| `online` | bool | 最近一轮是否在线（离线时 `false`） |
| `last_poll_time` | long | 最近一次成功读卡时间（ms） |
| `ports` | array | 24 路端口状态数组（离线时为全 `UNKNOWN`） |

SPP 接收兼容说明：允许 `last_poll_time` 比消息 `timestamp` 晚 1 ms，采用原始读卡时间。超出该偏差或时间无效时，不使用本帧更新端口物理观测或完成状态核验。设备上报字段和单位不变。

`ports[]` 字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `port_id` | int | 端口号 1–24 |
| `status` | string | `CONNECTED` / `DISCONNECTED` / `ILLEGAL` / `UNKNOWN` |
| `jumper_uid` | string/null | 当前读到的卡号（16 位）；无卡/拔出为 `null` |
| `expected_jumper_uid` | string/null | 该口配置的期望卡号（16 位，来自 `SYNC_*` 持久化）；无配置为 `null` |
| `previous_jumper_uid` | string/null | 该口上一次变化前记录到的卡号（16 位）；无记录/重启后为 `null` |

**端口状态判定（`dtu_publish_panel_status` / 周期状态与跳线汇总共用）**：

| 条件 | `status` | 平台显示语义 |
| --- | --- | --- |
| 无 `last_polled_at` | `UNKNOWN` | 未知 |
| `jumper_uid == null` 且 `expected_jumper_uid == null` | `DISCONNECTED` | 空闲（灰） |
| `jumper_uid == null` 且 `expected_jumper_uid != null` | `ILLEGAL` | 非法拔出（蓝） |
| `jumper_uid != null` 且 `expected_jumper_uid != null` 且两者相等 | `CONNECTED` | 已连接（绿） |
| `jumper_uid != null` 且（`expected_jumper_uid == null` 或两者不等） | `ILLEGAL` | 非法插入（红） |

> 离线状态消息（`online=false`）中 `ports[]` 每项仅含 `port_id`、`status="UNKNOWN"`、`jumper_uid=null`（不含 expected/previous 字段）。
>
> `previous_jumper_uid` 仅在 DTU 在线运行期间观察到该端口发生变化时有效（记录变化前的 UID）；DTU 重启后为 `null`，此时平台可用 `expected_jumper_uid` 识别拔出。
>
> 平台展示建议：
> - `status=ILLEGAL` 且 `jumper_uid != null` → 非法插入（红）
> - `status=ILLEGAL` 且 `jumper_uid == null` 且 `expected_jumper_uid`（或 `previous_jumper_uid`）非空 → 非法拔出（蓝），并显示原 UID
> - 其余按 `CONNECTED`（绿）/`DISCONNECTED`（灰）/`UNKNOWN`（未知）渲染

### 3.6 跳线状态汇总 `STATUS`

- 主题：`{topic_prefix}/{customer_id}/jumper/{dtu_id}/status`
- QoS 0
- 触发时机：仅响应平台 `QUERY_JUMPER_STATUS` 查询（无周期上报）。
- 查询响应时顶层与 `payload` 内带 `original_msg_id`。

```json
{
  "msg_id": "jmp_1798017812169",
  "timestamp": 1798017812169,
  "dtu_id": "dtu_001",
  "type": "STATUS",
  "original_msg_id": "plat_jmp_002",
  "payload": {
    "original_msg_id": "plat_jmp_002",
    "panels": [
      {
        "panel_id": "PANEL_dtu_001_5",
        "position": 5,
        "ports": [
          {"port_id": 3, "status": "CONNECTED", "jumper_uid": "65C3A245751F5301",
           "expected_jumper_uid": "65C3A245751F5301", "previous_jumper_uid": null},
          {"port_id": 13, "status": "ILLEGAL", "jumper_uid": null,
           "expected_jumper_uid": "65C3839B75215301", "previous_jumper_uid": "65C3839B75215301"}
        ]
      }
    ]
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `panels` | array | DTU 下所有已知面板 |
| `panels[].panel_id` | string | 配线架逻辑 ID |
| `panels[].position` | int | 物理级联顺序 |
| `panels[].ports[]` | array | 24 路端口，字段同 3.5 `ports[]`（`port_id`/`status`/`jumper_uid`/`expected_jumper_uid`/`previous_jumper_uid`） |

### 3.7 环境传感器 `STATUS`

- 主题：`{topic_prefix}/{customer_id}/env/{dtu_id}/sensor`
- QoS 0
- 触发时机：
  - 周期：每 2 个心跳周期上报一次（默认约 120s，随 `heartbeat_interval` 变化）；
  - 本地 DHT11 每次采样成功后立即上报（启用 DHT11 时约 5s 一次）；
  - 平台 `QUERY_ENV_SENSOR` 查询（带 `original_msg_id`）。

```json
{
  "msg_id": "sen_1798017812172",
  "timestamp": 1798017812172,
  "dtu_id": "dtu_001",
  "type": "STATUS",
  "original_msg_id": "plat_env_003",
  "payload": {
    "original_msg_id": "plat_env_003",
    "temperature": 20.0,
    "humidity": 32.0,
    "sensor_update_time": 1798017811000
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `temperature` | float/null | 环境温度 ℃ |
| `humidity` | float/null | 环境湿度 % |
| `sensor_update_time` | long/null | 传感器最近一次采样时间（ms，不是发送时间） |
| `original_msg_id` | string? | 仅查询响应时出现 |

### 3.8 指令响应 `RESPONSE`

见第 4 章各指令的“响应”小节；通用结构：

```json
{
  "msg_id": "rsp_1798017812406_15de59",
  "timestamp": 1798017812407,
  "dtu_id": "dtu_001",
  "type": "RESPONSE",
  "original_msg_id": "plat_xxx",
  "payload": {
    "original_msg_id": "plat_xxx",
    "command": "SET_PORT_LED",
    "success": true,
    "result": {},
    "error_code": 0,
    "error_message": null
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `original_msg_id` | string | 对应下行 CONTROL 指令信封的 `msg_id`（顶层与 payload 各一份） |
| `command` | string | 指令名；广播配置响应为 `BROADCAST_CONFIG` |
| `success` | bool | 是否成功 |
| `result` | object/null | 结果数据；失败时可为 `null` 或 `{}` |
| `error_code` | int | 0 成功；非 0 见第 6 章 |
| `error_message` | string/null | 错误描述 |

---

## 4. 平台下发控制指令 `CONTROL`

- 主题：`{topic_prefix}/{customer_id}/dtu/{dtu_id}/control`（DTU 已订阅，QoS 1）
- 信封：

```json
{
  "msg_id": "ctrl_001",
  "timestamp": 1798017812000,
  "dtu_id": "dtu_001",
  "type": "CONTROL",
  "payload": {
    "command": "SET_PORT_LED",
    "target": "PANEL_dtu_001_5",
    "params": {"port_id": 5, "led_mode": "BLINK_RED"}
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `command` | string | 指令名，见下表 |
| `target` | string | 目标对象（各指令不同） |
| `params` | object | 指令参数（可缺省为 `{}`） |

### 4.1 指令总表

| command | 功能 | target | params | 响应方式 |
| --- | --- | --- | --- | --- |
| `SET_PORT_LED` | 设置端口 LED | `panel_id` | `port_id`, `led_mode` | `dtu/{dtu_id}/response` |
| `QUERY_DTU_STATUS` | 查询 DTU 状态 | `dtu`（忽略） | 无 | `dtu/{dtu_id}/status`（STATUS，带 `original_msg_id`） |
| `QUERY_JUMPER_STATUS` | 查询跳线汇总 | `all`（忽略） | 无 | `jumper/{dtu_id}/status`（STATUS，带 `original_msg_id`） |
| `QUERY_ENV_SENSOR` | 查询环境数据 | `all`（忽略） | 无 | `env/{dtu_id}/sensor`（STATUS，带 `original_msg_id`） |
| `READ_PANEL_STATUS` | 查询配线架状态 | `panel_id` 或 `all` | 无 | `patchpanel/{dtu_id}/{panel_id}/status`（RESPONSE，带 `original_msg_id`） |
| `SYNC_PORT_MAPPING` | 同步单端口期望卡号 | `panel_id`（亦可用 `params.panel_id`） | `port_id`, `jumper_uid` | `dtu/{dtu_id}/response` |
| `SYNC_ALL_MAPPING` | 批量同步期望卡号 | `all`（忽略） | `mappings` 数组 | `dtu/{dtu_id}/response` |
| `REBOOT` | 重启 DTU 系统 | `dtu`（忽略） | 无 | `dtu/{dtu_id}/response` |
| `OTA_UPGRADE` | 远程固件升级 | `dtu`（忽略） | 见 4.9 | `dtu/{dtu_id}/response` + 进度 STATUS |
| `OTA_CANCEL` | 取消 OTA | `panel_id`（默认按地址 1） | 无 | `dtu/{dtu_id}/response` |
| 其他 | 未知指令 | — | — | `dtu/{dtu_id}/response`（`error_code=1001`） |

> 所有指令的响应都会把 CONTROL 的 `msg_id` 写入顶层 `original_msg_id` 与 `payload.original_msg_id`。

### 4.2 `SET_PORT_LED`

- `target`：`panel_id`（如 `PANEL_dtu_001_5`，找到其 Modbus 地址；未匹配时回退地址 1）。
- `params.port_id`：1–24，否则 `error_code=1003`。
- `params.led_mode`：`OFF`(0) / `BLINK_RED`(1) / `BLINK_GREEN`(2) / `BLINK_BLUE`(3)，其他值 `error_code=1004`。
- 执行：通过 Modbus 写该端口 LED；失败 `success=false`，`error_code=1005`，`error_message` 为 Modbus 错误。
- `result`：Modbus 写操作返回对象（如成功为包含写入结果的字典）。

### 4.3 `QUERY_DTU_STATUS`

- 不返回 `dtu/response`；而是立即向 `dtu/{dtu_id}/status` 发一条 `STATUS`（字段见 3.2），**带 `original_msg_id`**（顶层 + payload）。

### 4.4 `QUERY_JUMPER_STATUS`

- 不返回 `dtu/response`；而是立即向 `jumper/{dtu_id}/status` 发一条 `STATUS`（字段见 3.6），**带 `original_msg_id`**。

### 4.5 `QUERY_ENV_SENSOR`

- 不返回 `dtu/response`；而是立即向 `env/{dtu_id}/sensor` 发一条 `STATUS`（字段见 3.7），**带 `original_msg_id`**。

### 4.6 `READ_PANEL_STATUS`

- 读取指定线架状态寄存器与 24 路在场信息：
  - `status_result = read_holding_registers(addr, 0x0000, 2)`；
  - `bulk_result = read_all_antenna_cards(addr)` → `antenna_status[24]`（1=有卡，0=无卡）。
- `result`：

```json
{
  "device_address": 5,
  "run_status": 0,
  "led_control": 0,
  "antenna_status": [0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  "raw_registers": [0, 0]
}
```

- 响应消息发布位置：`patchpanel/{dtu_id}/{panel_id}/status`，**`type=RESPONSE`**（不是 3.5 的周期 STATUS），QoS 0，`payload.command="READ_PANEL_STATUS"`，带 `original_msg_id`（顶层 + payload）。
- `target="all"` 时：对 `panel_config` 中每个面板各发布一条，每条使用独立的外层 `msg_id`（`rsp_<ms>_<6hex>`）；注意当前实现对 `all` 按默认地址 1 读一次并将同一 `result` 发到每个面板主题——**建议平台按具体 `panel_id` 逐台查询**。
- 若 Modbus 读取失败：`success=false`（`error_code` 可能为 0/未填充，平台以 `success` 为准）。

### 4.7 `SYNC_PORT_MAPPING`（单端口同步期望卡号）

- `target` 或 `params.panel_id`：面板 ID（支持完整 `panel_id`；也兼容数字地址，如 `5` 会解析为 `PANEL_*` 中以 `_5` 结尾或地址为 5 的面板）。两处都提供时 `params.panel_id` 优先。面板不存在 → `error_code=1002`。
- `params.port_id`：缺失 → `error_code=1006`。
- `params.jumper_uid`：16 位/12 位 hex 或 `null`/空字符串（清除该口期望）；非法 → `error_code=1006`。
- 行为：
  1. 更新内存 `port_state[panel][port].expected_uid`；
  2. 持久化到 `dtu_config.port_mappings`（清除时删除该端口键，不写 null）；
  3. 把该面板**全部 24 路**下发到硬件（0x10）：以本机持久化期望映射为权威，本次目标端口覆盖，其余未配置端口下发全 `0xFF`（无卡）；
  4. 硬件下发失败：`success=false`，`error_code=1008`，`error_message="卡号下发硬件失败: ..."`；
  5. 成功：`result = {"hardware": <Modbus 写卡返回对象>}`。

### 4.8 `SYNC_ALL_MAPPING`（批量同步期望卡号）

- `params.mappings`：数组，元素 `{panel_id, port_id, jumper_uid}`；非数组 → `error_code=1006`。
- 逐个校验/写入（`_resolve_panel_id` 规则同上；`jumper_uid` 规则同上；面板不存在或参数非法 → 抛错，`success=false`，`error_code=1007`，`error_message="同步映射失败: ..."`，之前已处理的项可能已写入内存）。
- 全部成功后一次性持久化 `dtu_config.port_mappings`。
- 对涉及的每个面板下发**全 24 路**映射到硬件（同 4.7 规则）；返回：
  - 成功：`success=true`，`result = {"hardware": {"success": {"<panel_id>": "ok"}, "errors": {}}}`
  - 部分失败：`success=false`，`error_code=1008`，`error_message="部分面板卡号下发失败: {...}"`，`result` 同上（含 `errors`）。

### 4.9 `OTA_UPGRADE`

- `params`：
  - `firmware_url`（必填）：固件包下载 URL（`.tar.gz`，内含 `firmware/firmware.json`、`backend/**`、`frontend/dist/**`）；支持 HTTPS 自签证书（校验失败时退回不校验）。
  - `firmware_version`（必填）：目标版本（如 `v1.0.4`）。
  - `file_size`（必填）：固件包字节数（下载后允许 ±1024 误差）。
  - `checksum`（必填）：校验和（hex）。
  - `checksum_type`（必填）：`MD5` / `SHA1` / `SHA256` 等 hashlib 支持的算法名。
  - `force_upgrade`（可选，默认 false）：为 true 时允许同版本强制升级。
- 前置校验：若 `firmware_version == 当前 dtu_config.firmware_version` 且非强制 → 立即返回 `RESPONSE`：`success=false`，`error_code=1021`，`error_message="已是目标版本: vX"`。
- 立即响应（QoS 1，`dtu/{dtu_id}/response`）：

```json
{
  "msg_id": "rsp_1798017813000_abcdef",
  "timestamp": 1798017813000,
  "dtu_id": "dtu_001",
  "type": "RESPONSE",
  "original_msg_id": "plat_ota_001",
  "payload": {
    "original_msg_id": "plat_ota_001",
    "command": "OTA_UPGRADE",
    "success": true,
    "result": {
      "firmware_version": "v1.0.4",
      "ota_status": "DOWNLOADING",
      "restart_required": false
    },
    "error_code": 0,
    "error_message": null
  }
}
```
- 后台升级流程：下载 → 校验大小/`file_size` → 校验和 → 校验 `firmware.json`（非强制的同版本检查）→ 覆盖写入应用目录并同步前端 dist 到 `/var/www/html` → 写入 `firmware_version` → 成功后约 10 秒退出进程，由 systemd 重启服务（重启后重新连接 MQTT 并发送 `REGISTER`）。
- 升级进度通过 **`dtu/{dtu_id}/status`** 主题上报（QoS 1，`type=STATUS`，**不带 `original_msg_id`**）：

```json
{
  "msg_id": "ota_status_1798017813500",
  "timestamp": 1798017813500,
  "dtu_id": "dtu_001",
  "type": "STATUS",
  "payload": {
    "ota_status": "DOWNLOADING",
    "ota_progress": 30,
    "firmware_version": "v1.0.4",
    "error_code": 0,
    "error_message": null
  }
}
```

  - `ota_status`：`IDLE` / `DOWNLOADING` / `VERIFYING` / `FLASHING` / `SUCCESS` / `FAILED`；
  - 下载中按进度节流上报（每 10% 或每 5 秒一次）；`SUCCESS` 时 `ota_progress=100`；
  - 失败时上报 `FAILED`（带 `error_code`/`error_message`），并额外发送一条 `RESPONSE` 到 `dtu/{dtu_id}/response`（`command="OTA_UPGRADE"`, `success=false`, `error_code` 1021–1025/9999，带 `original_msg_id`）。

### 4.10 `OTA_CANCEL`

- 向 `target` 对应面板（目标未匹配面板时地址回退 1）写 Modbus 寄存器 `0x0300 = 0x0000`。
- 响应 `RESPONSE`（`dtu/{dtu_id}/response`）：`success` 取决于写寄存器结果，`result = {"message": "OTA upgrade cancelled"/"Failed to cancel OTA", "raw_result": <Modbus 返回>}`。

### 4.11 `REBOOT`

- 1 秒后执行系统 `reboot`；立即响应 `RESPONSE`：`success=true`，`result={"message": "Reboot scheduled in 1s"}`。
- 重启期间 MQTT 断开（可能触发 Broker 的 LWT `online:false`）；重启后 DTU 自动重连并重新 `REGISTER`。

### 4.12 未知指令

- 返回 `RESPONSE`：`success=false`，`error_code=1001`，`error_message="未知命令: <command>"`。

---

## 5. 广播消息

### 5.1 发现广播 `DISCOVER`（平台 → 所有 DTU）

- 主题：`{topic_prefix}/broadcast/dtu/discover`（DTU 已订阅，QoS 1）
- `dtu_id` 固定 `"PLATFORM"`；`type="DISCOVER"`。

```json
{
  "msg_id": "dsc_001",
  "timestamp": 1798017810000,
  "dtu_id": "PLATFORM",
  "type": "DISCOVER",
  "payload": {
    "request_id": "dsc_001",
    "customer_id": "default_customer"
  }
}
```

DTU 处理规则：
1. `payload.customer_id` 为空字符串或等于本机 `customer_id` 才响应，否则忽略；
2. 同一 `request_id` 60 秒内只响应一次；
3. 随机延时 `[0, 3000] ms` 后向 `register` 主题发送一条 `REGISTER`，其中 `payload.discovery_request_id = request_id`；
4. 随后再发送一次 `dtu/{dtu_id}/status` 心跳。

### 5.2 批量配置广播 `CONFIG`（平台 → 所有 DTU）

- 主题：`{topic_prefix}/broadcast/dtu/config`（DTU 已订阅，QoS 1）
- `dtu_id` 固定 `"PLATFORM"`；`type="CONFIG"`。

```json
{
  "msg_id": "cfg_001",
  "timestamp": 1798017810000,
  "dtu_id": "PLATFORM",
  "type": "CONFIG",
  "payload": {
    "customer_id": "default_customer",
    "config_version": "2026122401",
    "force_apply": false,
    "items": {
      "heartbeat_interval": 30,
      "poll_interval_ms": 2000,
      "alarm_enabled": true
    }
  }
}
```

- 过滤：`customer_id` 为空或等于本机才处理。
- 幂等：`config_version == 本机 dtu_config.config_version` 且 `force_apply=false` → 跳过应用，响应 `success=true`、`error_code=1011`（`result.applied_items=[]`）。
- `items` 支持项与取值：

| 配置项 | 类型 | 取值范围 | 生效说明 |
| --- | --- | --- | --- |
| `heartbeat_interval` | int | 10–3600（秒） | 下一次心跳周期起生效 |
| `poll_interval_ms` | int | 100–10000（ms） | 下一轮地址段扫描起生效 |
| `alarm_enabled` | bool | true/false | 立即生效（false 时不再产生/上报 ALARM） |
| `mqtt_keepalive` | int | 10–300（秒） | 仅保存到配置（当前版本不重连生效） |
| `modbus_timeout_ms` | int | 200–5000（ms） | 仅保存到配置（当前版本保留项） |
| `event_debounce_ms` | int | 0–5000（ms） | 仅保存到配置（当前版本保留项） |

- 校验失败：任一配置项越界 → `success=false`, `error_code=1012`；不支持的配置项 → `success=false`, `error_code=1013`；持久化失败 → `success=false`, `error_code=1014`。校验失败时前面已处理的项可能已写入内存（未持久化）。
- 响应：随机延时 `[0, 2000] ms` 后发布到 `dtu/{dtu_id}/response`，QoS 1，`type=RESPONSE`，`payload.command="BROADCAST_CONFIG"`，`original_msg_id` 为 CONFIG 信封的 `msg_id`（顶层与 payload 均带）：

```json
{
  "msg_id": "rsp_cfg_1798017812000",
  "timestamp": 1798017812000,
  "dtu_id": "dtu_001",
  "type": "RESPONSE",
  "original_msg_id": "cfg_001",
  "payload": {
    "original_msg_id": "cfg_001",
    "command": "BROADCAST_CONFIG",
    "success": true,
    "result": {
      "applied_version": "2026122401",
      "applied_items": ["heartbeat_interval", "poll_interval_ms", "alarm_enabled"],
      "restart_required": false
    },
    "error_code": 0,
    "error_message": null
  }
}
```

---

## 6. 错误码

| error_code | 含义 | 典型出现场景 |
| --- | --- | --- |
| `0` | 成功 | 所有响应 |
| `1001` | 未知命令 | `command` 不在支持列表 |
| `1002` | 目标面板不存在/离线 | `SET_PORT_LED` 找不到 target 面板（实际仅地址回退）、`SYNC_PORT_MAPPING` 面板不在 `panel_config` |
| `1003` | 端口号非法 | `SET_PORT_LED` 的 `port_id` 不在 1–24 |
| `1004` | LED 模式非法 | `SET_PORT_LED` 的 `led_mode` 非法 |
| `1005` | MODBUS 通信失败 | `SET_PORT_LED` 写 LED 失败 |
| `1006` | 参数缺失或格式错误 | `SYNC_PORT_MAPPING` 缺 `port_id` / `jumper_uid` 格式错；`SYNC_ALL_MAPPING` 的 `mappings` 非数组 |
| `1007` | 同步映射失败 | `SYNC_ALL_MAPPING` 任一映射非法（面板不存在/卡号非法） |
| `1008` | 卡号下发硬件失败 | `SYNC_PORT_MAPPING` / `SYNC_ALL_MAPPING` 0x10 写卡失败 |
| `1011` | 配置版本已存在且未强制应用 | `BROADCAST_CONFIG`（此时 `success=true`、`applied_items=[]`） |
| `1012` | 配置项取值越界 | `BROADCAST_CONFIG` |
| `1013` | 配置项不支持 | `BROADCAST_CONFIG` |
| `1014` | 配置写入持久化失败 | `BROADCAST_CONFIG` |
| `1021` | 已是目标版本 | `OTA_UPGRADE` |
| `1022` | 固件校验失败（校验和/包结构） | OTA 失败响应 |
| `1023` | 固件下载失败 | OTA 失败响应 |
| `1024` | 固件写入失败 | OTA 失败响应 |
| `1025` | 存储空间不足 | OTA 失败响应 |
| `9999` | 系统内部错误/未知错误 | 兜底 |

---

## 7. 典型交互时序

### 7.1 端口移位（13 → 14，已配置 13 期望卡号、14 未配置）

1. **事件**（每端口各 1 条，QoS 1）：
   - 端口 13：`EVENT` `DISCONNECT`，`jumper_uid=null`，`previous_jumper_uid=<原13口UID>`
   - 端口 14：`EVENT` `CONNECT`，`jumper_uid=<该卡UID>`，`previous_jumper_uid=null`
2. **告警**（仅 13 口已配置期望）：
   - 首轮 `ALARM` `ILLEGAL_DISCONNECT`，`severity=WARNING`，`expected_jumper_uid=<原UID>`，`actual_jumper_uid=null`；
   - 若持续 3 轮未恢复 → 再发 1 条 `severity=CRITICAL`；之后不再重复；
   - 端口 14 未配置期望 → **不发 ALARM**。
3. **配线架状态**（周期状态，QoS 0，每轮 ~5s）：
   - 13 口：`status=ILLEGAL`，`jumper_uid=null`，`expected_jumper_uid=<原UID>`，`previous_jumper_uid=<原UID>`
   - 14 口：`status=ILLEGAL`，`jumper_uid=<该卡UID>`，`expected_jumper_uid=null`
   - 其余正常端口：`status=CONNECTED/DISCONNECTED` + 对应 UID 字段。
4. 每次事件/告警后 DTU 还会立即上报一次 `dtu/{dtu_id}/status`（不带 `original_msg_id`）。

### 7.2 平台查询（带 `original_msg_id`）

```
平台 → dtu/{dtu_id}/control:
  {"msg_id":"plat_jmp_002", "type":"CONTROL",
   "payload":{"command":"QUERY_JUMPER_STATUS","target":"all","params":{}}}

DTU → jumper/{dtu_id}/status:
  {"msg_id":"jmp_...", "type":"STATUS",
   "original_msg_id":"plat_jmp_002",
   "payload":{"original_msg_id":"plat_jmp_002", "panels":[...]}}
```

平台判定：`original_msg_id == "plat_jmp_002"` → 这是对查询的响应，不是周期主动上报（周期消息无此字段）。

### 7.3 OTA 升级

1. 平台下发 `OTA_UPGRADE`（带 `msg_id`）→ DTU 立即响应 `RESPONSE`（`result.ota_status=DOWNLOADING`，带 `original_msg_id`）。
2. DTU 在 `dtu/{dtu_id}/status` 上发若干 `STATUS`（`payload.ota_status`/`ota_progress`，不带 `original_msg_id`）。
3. 成功：`ota_status=SUCCESS`, `ota_progress=100` → 约 10s 后服务重启 → 重新 `REGISTER`（`firmware_version` 为新版本）。
4. 失败：`ota_status=FAILED`（带 `error_code`）且 `dtu/{dtu_id}/response` 上再发一条 `RESPONSE`（`success=false`，带 `original_msg_id`）。

---

## 8. 实现备注与兼容性说明

1. **QoS 1 去重**：注册、心跳、事件、告警、响应均为 QoS 1（至少一次），MQTT 重连可能导致重复投递；平台应按 `msg_id`（事件可按 `event_id`）去重。
2. **注册重发**：MQTT 每次重连后 DTU 都会重发 `REGISTER`，平台应幂等更新设备信息，不应把重复注册当作新设备。
3. **字段扩展兼容**：
   - 响应消息的顶层 `original_msg_id` 是为兼容平台从顶层取字段而增加（同时保留 `payload.original_msg_id`）；
   - `ports[]` 中的 `expected_jumper_uid`、`previous_jumper_uid` 是后加字段（用于识别非法拔出与展示原 UID）；平台应允许未知/新增字段。
4. **`dtu/status` 主题复用**：OTA 进度消息与普通心跳同主题，靠 `payload.ota_status` 区分；普通心跳不含该字段。
5. **`READ_PANEL_STATUS` 响应与周期状态同主题**：查询响应 `type=RESPONSE`，周期状态 `type=STATUS`；平台按 `type` 与 `payload.command` 区分。
6. **端口状态异常/拔出的区分**：
   - `ILLEGAL` + `jumper_uid != null` → 非法插入（红）；
   - `ILLEGAL` + `jumper_uid == null` 且 `expected_jumper_uid`/`previous_jumper_uid` 非空 → 非法拔出（蓝），并显示原 UID；
   - 未配置期望卡号的端口插卡：状态 `ILLEGAL`（红），但**不产生 ALARM**（见 3.4：`expected_jumper_uid` 必填非空、未同步期望不告警）。
7. **告警上报节奏**：同一端口同一类型只报 `WARNING` 一次 + 升级 `CRITICAL` 一次，持续异常不重复；平台不要依赖告警条数计算持续时间，可用 `dtu/status`、`patchpanel/status` 判断实时状态。
8. **`previous_jumper_uid` 的有效性**：仅当 DTU 在线观察到了该端口的变化（拔出/移位）时才有值；DTU 重启后为 `null`，此时 `expected_jumper_uid`（持久化映射）仍可用。
9. **Legacy/非业务协议主题**：DTU Web 端可选配置的 `serial_gateway/in` / `serial_gateway/out` 为串口↔MQTT 转发网关功能，不属于本文档的 DTU↔SPP 业务协议。
10. **`position` 字段**：`REGISTER.payload.panels[].position` 为注册列表中从 1 开始的顺序号；`patchpanel/status`、`jumper/status` 中的 `position` 取本机面板配置（默认等于 `address`）。
11. **`panel_online` 计算**：`dtu/status` 中 `panel_online` 统计「最近 60 秒内 24 路端口全部成功读卡」的线架数量；`panel_offline = len(panel_config) - panel_online`。
12. **LWT 与心跳**：平台收到 `dtu/{dtu_id}/status` 的 `payload.online=false`（LWT）应判离线；否则以 180s 心跳超时判断。正常心跳 payload 中无 `online` 字段。
13. **默认值参考**：`topic_prefix=线架系统`，`customer_id=default_customer`，`dtu_id=dtu_001`，`heartbeat_interval=60s`（可配置，现场常用 30s），`poll_interval_ms=5000`（现场常用 2000），`alarm_enabled=true`。
