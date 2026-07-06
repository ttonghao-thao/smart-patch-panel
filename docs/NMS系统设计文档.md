# 智能电子配线架 NMS 系统设计文档


## 1. 设计目标

本系统用于管理智能电子配线架、DTU、交换机、机柜、端口关系、跳线 UID、端侧 MAC 地址和告警事件。

核心目标如下：

1. 接入 DTU 已定义的 MQTT 标准协议，不修改 DTU 对外接口。
2. NMS 系统包含 MQTT Broker，但 Broker 是独立模块，独立部署、独立维护。
3. 运维人员通过 NMS Web 运维门户维护系统；Web 门户只调用 NMS 后台 API 和 WebSocket，不直接连接 DTU、交换机或 MQTT Broker。
4. NMS 通过 SNMP、Syslog、SNMP Trap 与交换机交互，获取端口状态、MAC 地址表、VLAN、LLDP、VCT 等信息。
5. 配线架端口与交换机端口之间的初始关系通过 Excel 导入，支持页面手动单个添加。
6. 支持将交换机 Syslog、SNMP Trap 主动上报作为系统配置项；若设备侧无法开启或未配置，则系统自动退回 SNMP 轮询端口状态。
7. 默认支持华为、华三、中兴、浪潮、锐捷五类厂家 MIB 适配。
8. 支持 DTU、交换机、配线架先纳管再补全空间位置；但通过 NMS Web/API 创建机柜时，机柜必须归属到具体配线间。
9. 支持多个机柜上的配线架接入同一个 DTU 的同一条 RS-485 串联链路。
10. 交换机支持 VCT 时，NMS 支持对连接到交换机的 AP、电脑、服务器等终端链路做检测。
11. 端侧 MAC 地址发生变化时，NMS 需要感知并及时告警。
12. AP 二层转发模式下，系统支持记录 MAC 地址变化；在交换机支持的情况下，支持 MAC 限制能力。
13. DTU、交换机、配线架均占用机柜 1U。
14. 后台使用 Python 实现，Web 门户使用独立前端工程实现，支持容器化和 docker-compose 部署。
15. 支持楼栋、楼层、配线间、信息点、人员、电话、部门、MAC、IP 等基础信息管理和搜索定位。
16. 告警中心支持跳线告警、配线架脱机告警、控制器告警，并支持大图弹窗推送和快速切入实际环境。

---

## 2. 关键边界与结论

### 2.0 生产规模定位

本系统定位为中小型单站点 NMS：

```text
同时登录 Web 门户的运维人员：最多 20 人
DTU 数量：最多 10 台
每台 DTU 接入配线架：最多 128 个
配线架总量：最多 1280 个
按每配线架 24 口估算：最多约 30720 个配线架端口
```

### 2.1 DTU 接口边界

DTU 已有接口视为标准规范，NMS 不做任何字段或协议修改。当前不可修改的上游规范文件为：

```text
docs/线架系统功能需求与MQTT协议设计.md
```

编码前必须以该规范做 MQTT 协议兼容性检查；若 NMS 文档或实现与该规范冲突，只能修正 NMS 文档或 NMS 代码，不能修改 DTU 规范。

NMS 只做以下事情：

1. 订阅 DTU 上行 MQTT 主题。
2. 解析 DTU 注册、心跳、配线架事件、非法告警、配线架状态、跳线汇总、环境传感器等消息。
3. 按标准协议下发控制命令，包括：
   - `SET_PORT_LED`
   - `READ_PANEL_STATUS`
   - `QUERY_JUMPER_STATUS`
   - `QUERY_ENV_SENSOR`
   - `SYNC_PORT_MAPPING`
   - `SYNC_ALL_MAPPING`
   - `QUERY_DTU_STATUS`
   - `OTA_UPGRADE`
   - `REBOOT`
4. 按规范支持全局广播主题：
   - `线架系统/broadcast/dtu/discover`
   - `线架系统/broadcast/dtu/config`
5. 不新增 DTU 命令，不改变 DTU 上报字段，不改变 DTU 的状态机语义。
6. NMS 内部可以增加业务状态和推断事件，但这些内部状态不得反向要求 DTU 修改 MQTT 主题、字段、命令或告警类型。
7. DTU 系统由第三方提供，DTU 自带独立 Web 门户和本地配置能力；本项目不得实现 DTU 本地 Web 配置页面，不得在 NMS Web 门户中暴露 DTU 本地配置功能。

### 2.1.1 NMS 交互链路边界

系统交互链路固定为：

```text
运维人员 -> NMS Web 运维门户 -> NMS 后台
NMS 后台 -> MQTT 标准规范 -> DTU
NMS 后台 -> SNMP / Syslog / SNMP Trap -> 交换机
```

约束：

1. Web 门户是运维人员维护 NMS 的入口，只呈现和操作 NMS 后台已实现的功能。
2. NMS 后台负责协议适配、数据落库、状态关联、告警生成和 WebSocket 推送。

### 2.1.2 数据一致性与断电恢复

为适配突然断电和恢复后大量 DTU 上报，NMS 必须满足：

1. MQTT 上行消息按 `customer_id + dtu_id + msg_id` 去重。
2. MQTT 消息日志和业务落库处于同一个事务中，避免业务已写入但消息未标记处理完成。
3. DTU 状态、配线架状态、端口事件、跳线状态等状态类数据必须进行时间戳保护，旧消息不得覆盖新状态。
4. 同一来源的同类活跃告警必须合并，重复上报只更新 `last_time`、描述和严重级别，不创建多条 ACTIVE 告警。
5. 交换机端口按 `customer_id + switch_id + if_index` 和 `customer_id + switch_id + if_name` 做唯一约束，避免导入任务和 SNMP 采集并发创建重复端口。

### 2.2 DTU 与配线架物理拓扑

最新约束明确如下：

```text
DTU
 │
 │ 仅 1 路 RS-485 接口
 ▼
第 1 个配线架
 │
 │ 通过配线架上的 RS-485 上/下联接口继续串联
 ▼
第 2 个配线架
 │
 ▼
第 3 个配线架
 │
 ▼
更多配线架
```

要点：

1. DTU 只有一路 RS-485 接口。
2. DTU 只直接连接第一个配线架。
3. 后续配线架通过配线架自身的 RS-485 接口串联级联。
4. 多个机柜上的配线架也通过这一条 RS-485 总线串联。
5. 一个 DTU 不直接并联多条 RS-485 总线。
6. DTU 作为 Modbus 主站，配线架作为 Modbus 从站。
7. DTU 通过配线架的 `address` 区分不同从站。
8. `position` 表示配线架在 RS-485 串联链路中的物理顺序，从 1 开始递增。
9. 单 DTU 实际部署上限按 DTU 规范建议为 128 台配线架。

### 2.3 多机柜与一个 DTU 的关系

NMS 需要区分两个概念：

1. **DTU 安装位置**：DTU 本体安装在哪个机柜、哪个 U 位。
2. **DTU 管理链路**：DTU 的一条 RS-485 串联链路上有哪些配线架，这些配线架可能分布在多个机柜。

示例：

```text
DTU_001 安装在 CAB-A / U42

DTU_001 的 RS-485 串联链路：
position=1  CAB-A / PANEL-A01 / U40
position=2  CAB-A / PANEL-A02 / U38
position=3  CAB-B / PANEL-B01 / U40
position=4  CAB-B / PANEL-B02 / U38
position=5  CAB-C / PANEL-C01 / U40
```

因此，系统模型不能把 DTU 与机柜做成强绑定的一对一关系。正确模型是：

```text
DTU 1 -- N RS-485 链路节点
RS-485 链路节点 1 -- 1 配线架
配线架 1 -- 1 机柜
DTU 本体 1 -- 0/1 安装机柜
```

本期 DTU 只有一条 RS-485 链路，因此可以在 DTU 上直接维护 `rs485_bus_no = 1`，为后续扩展多总线设备预留字段，但当前业务只启用一路。

### 2.4 交换机状态获取边界

交换机状态获取采用“SNMP 轮询为主、主动上报为可选增强”的设计。

1. **SNMP 轮询是默认主链路**：用于获取端口 `ifOperStatus`、`ifAdminStatus`、MAC 地址表、VLAN、LLDP 等当前状态。
2. **Syslog / SNMP Trap 是系统配置项**：NMS 支持在系统配置或交换机配置中启用“设备侧主动上报”。如果现场设备已经支持并已配置 Syslog/Trap，上报事件可作为实时触发源。
3. **不强制 NMS 修改交换机配置**：当前不确定交换机是否允许开启 Syslog、Trap 或 SSH 远程配置，因此核心功能不能依赖这些能力。
4. **SSH CLI / NETCONF / RESTCONF 仅作为后续增强**：可用于远程配置、日志补采或私有能力调用，但不是本期必需链路。

状态获取优先级：

```text
Syslog / Trap 已启用且可用：主动上报事件 -> 触发 SNMP 单端口确认
Syslog / Trap 未启用或不可用：仅通过 SNMP 按配置周期轮询
SNMP 轮询周期：系统可配置，默认 30 秒一次
```

---

## 3. 总体架构

```text
┌──────────────────────────────────────────────────────────────────────┐
│                             Web / 大屏 / 移动端                       │
│  资产管理 / 机柜视图 / 端口关系 / 告警中心 / MAC 监控 / VCT 检测       │
└───────────────────────────────┬──────────────────────────────────────┘
                                │ HTTPS / WebSocket
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                              NMS 后台                                 │
│                                                                      │
│  ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ │
│  │ 资产管理      │ │ 端口关系管理  │ │ 状态关联引擎  │ │ 告警规则引擎  │ │
│  └──────────────┘ └──────────────┘ └──────────────┘ └──────────────┘ │
│                                                                      │
│  ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ │
│  │ MQTT 接入服务 │ │ SNMP 采集服务 │ │ MAC 监控服务  │ │ VCT 检测服务  │ │
│  └──────────────┘ └──────────────┘ └──────────────┘ └──────────────┘ │
│                                                                      │
│  ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ │
│  │ MIB 适配服务  │ │ Excel 导入    │ │ 工单服务      │ │ WebSocket 推送│ │
│  └──────────────┘ └──────────────┘ └──────────────┘ └──────────────┘ │
└───────────────┬─────────────────────────────┬────────────────────────┘
                │ MQTT                         │ SNMP
                ▼                              ▼
┌──────────────────────────────┐     ┌────────────────────────────────┐
│      独立 MQTT Broker         │     │              交换机             │
│ EMQX / Mosquitto              │     │ 华为 / 华三 / 中兴 / 浪潮 / 锐捷 │
│ 独立维护，非业务进程内嵌       │     │ 其他厂家按标准 MIB 降级支持       │
└───────────────┬──────────────┘     └────────────────────────────────┘
                │ MQTT
                ▼
┌──────────────────────────────┐
│             DTU               │
│ MQTT Client + Modbus 主站     │
│ 仅一路 RS-485                 │
└───────────────┬──────────────┘
                │ RS-485 串联级联
                ▼
┌──────────────────────────────┐
│ 配线架 #1 position=1          │
└───────────────┬──────────────┘
                │ RS-485 串联
                ▼
┌──────────────────────────────┐
│ 配线架 #2 position=2          │
└───────────────┬──────────────┘
                │ 可跨机柜继续串联
                ▼
┌──────────────────────────────┐
│ 配线架 #N position=N          │
└──────────────────────────────┘
```

---

## 4. 核心模块设计

## 4.1 资产管理模块

管理对象：

```text
客户
大楼
楼层
配线间
机柜
DTU
RS-485 链路节点
配线架
交换机
配线架端口
交换机端口
跳线
终端 MAC
```

大楼、楼层、配线间、DTU 的部分属性可以为空。  
系统允许先纳管 DTU、交换机和配线架，再逐步补全空间位置和机柜位置。机柜本身是空间资源，必须归属到某个配线间。

### 4.1.1 空间模型


设计要求：

1. DTU 可以没有大楼、楼层、配线间信息。
2. 配线架可以先绑定 DTU，再后续补充机柜信息。
3. 交换机可以先通过 SNMP 纳管，再后续补充机柜 U 位。
4. 机柜必须挂到配线间，后端根据配线间自动推导楼栋和楼层，避免空间链路不一致。
5. 机柜高度支持 42U、37U 等。
6. U 位采用统一方向：建议 U1 在底部，U42 在顶部。

---

## 4.2 DTU 与 RS-485 链路管理模块

### 4.2.1 设计原则

DTU 不再建模为“多个管理口”。  
根据最新 DTU 规范，DTU 只有一路 RS-485 接口，因此 NMS 应按以下方式建模：

```text
DTU
 └── RS485 Bus #1
      ├── position=1, address=1, panel_id=PANEL_001
      ├── position=2, address=2, panel_id=PANEL_002
      ├── position=3, address=3, panel_id=PANEL_003
      └── ...
```

### 4.2.2 链路节点字段

每个配线架作为一个 RS-485 链路节点，核心字段：

```text
id
customer_id
dtu_id
bus_no                 默认 1
panel_id
modbus_address
position
panel_uid              可空，地址配置阶段可能有
cabinet_id             可空
u_position             可空
online
last_poll_time
created_at
updated_at
```

说明：

1. `bus_no` 当前固定为 1。
2. `position` 来自 DTU 注册和状态上报。
3. `modbus_address` 来自 DTU 注册上报中的 `address`。
4. `panel_id` 是业务系统侧配线架逻辑 ID。
5. `cabinet_id` 可以与 DTU 安装机柜不同。
6. `position` 用于表达串联顺序，不等于机柜 U 位。

### 4.2.3 RS-485 链路视图

NMS 应提供一个“DTU 串联链路视图”：

```text
DTU_001
  Bus #1
    position 1 | address 1 | CAB-A U40 | PANEL-A01 | online
    position 2 | address 2 | CAB-A U38 | PANEL-A02 | online
    position 3 | address 3 | CAB-B U40 | PANEL-B01 | online
    position 4 | address 4 | CAB-B U38 | PANEL-B02 | offline
```

该视图用于排查：

1. 某个配线架是否离线。
2. RS-485 链路后级是否批量离线。
3. 跨机柜串联关系是否与现场一致。
4. `position` 是否发生变化。

---

## 4.3 MQTT 接入模块


### 4.3.1 订阅主题

NMS 应订阅：

```text
线架系统/+/dtu/+/register
线架系统/+/dtu/+/status
线架系统/+/dtu/+/response
线架系统/+/patchpanel/+/+/event
线架系统/+/patchpanel/+/+/alarm
线架系统/+/patchpanel/+/+/status
线架系统/+/jumper/+/status
线架系统/+/env/+/sensor
```

NMS 作为业务系统，必须能够按 DTU 规范发布或解析以下广播主题：

```text
线架系统/broadcast/dtu/discover
线架系统/broadcast/dtu/config
```

所有 MQTT 消息按 DTU 规范使用统一信封：

```text
msg_id
timestamp
dtu_id
type
payload
```

NMS 处理普通消息时必须先校验信封，再读取内层 `payload`。MQTT 遗言消息例外，允许省略 `msg_id` 和 `timestamp`，但必须包含 `dtu_id`、`type` 和 `payload`。

### 4.3.2 处理逻辑

| 消息类型 | NMS 行为 |
|---|---|
| DTU register | 创建/更新 DTU，创建/更新 RS-485 链路节点，更新 panel_count、position、address |
| DTU status | 更新 DTU 在线状态、RS-485 状态、panel_online、panel_offline |
| patchpanel event | 记录配线架端口 CONNECT/DISCONNECT/MOVE 事件 |
| patchpanel alarm | 记录 ILLEGAL_CONNECT / ILLEGAL_DISCONNECT 告警 |
| patchpanel status | 将 DTU `ports[].status` 保存为 `raw_dtu_status`，并根据 `jumper_uid` 更新 `physical_status` |
| jumper status | 批量更新该 DTU 下所有配线架端口状态 |
| env sensor | 更新 DTU/机柜环境数据 |
| response | 更新下行指令执行状态 |

### 4.3.3 下行命令

NMS 只能使用 DTU 标准命令：

```text
SET_PORT_LED
READ_PANEL_STATUS
QUERY_JUMPER_STATUS
QUERY_ENV_SENSOR
SYNC_PORT_MAPPING
SYNC_ALL_MAPPING
QUERY_DTU_STATUS
OTA_UPGRADE
REBOOT
```

下行控制 payload 必须符合 DTU 规范的统一结构：

```text
command
target
params
```

`SET_PORT_LED` 只能使用 DTU 规范允许的 `led_mode`：

```text
OFF
BLINK_RED
BLINK_GREEN
BLINK_BLUE
```

### 4.3.4 消息去重

推荐去重键：

```text
customer_id + dtu_id + msg_id
```

端口事件额外按：

```text
customer_id + dtu_id + panel_id + port_id + event_id
```



### 4.3.5 DTU 事件与非法告警分离处理

NMS 必须严格理解并实现 DTU 规范中的“事件与非法告警分离”语义。

DTU 在每轮端口轮询中先做**事件判断**，再做**非法告警判断**：

```text
actual_jumper_uid + last_jumper_uid      -> 物理事件 EVENT
actual_jumper_uid + expected_jumper_uid  -> 非法告警 ALARM
```

两者含义不同，NMS 不能混用：

| 类型 | 判断依据 | 表达含义 | NMS 存储位置 |
|---|---|---|---|
| EVENT | `actual_jumper_uid` 与 `last_jumper_uid` 对比 | 端口物理状态是否发生变化 | event_log、patch_panel_port.last_event_type |
| ALARM | `actual_jumper_uid` 与 `expected_jumper_uid` 对比 | 当前实际 UID 是否符合平台期望 | alarm、patch_panel_port.compliance_status |

#### EVENT 只表示物理变化

DTU 端口事件只包括：

```text
CONNECT
DISCONNECT
MOVE
```

含义如下：

| event_type | 含义 | NMS 处理 |
|---|---|---|
| `CONNECT` | 从无 UID 变为有 UID | 更新 `actual_jumper_uid`，`physical_status=CONNECTED` |
| `DISCONNECT` | 从有 UID 变为无 UID | 更新 `actual_jumper_uid=null`，`physical_status=DISCONNECTED` |
| `MOVE` | 单轮检测内从 UID B 变成 UID A | 更新 `actual_jumper_uid=新 UID`，`physical_status=CONNECTED` |

`MOVE` 是物理事件，不代表非法。是否合法必须再看 ALARM。

#### ALARM 只表示是否符合期望

DTU 在事件判断之后，基于 `expected_jumper_uid` 做二元比对：

| actual_jumper_uid | expected_jumper_uid | DTU 告警类型 | NMS 处理 |
|---|---|---|---|
| 有效 UID，且等于 expected | 有效 UID | 无告警 | `compliance_status=NORMAL` |
| `null` | 有效 UID | `ILLEGAL_DISCONNECT` | 创建/更新非法断开告警 |
| 有效 UID，且不等于 expected | 有效 UID | `ILLEGAL_CONNECT` | 创建/更新非法接入告警 |
| 有效 UID A，且 A ≠ expected，无论 last 是什么 | 有效 UID | `ILLEGAL_CONNECT` | 统一按非法接入处理 |
| 任意 | `null` 或未同步 | 无告警 | 不做非法判断 |

NMS 不允许新增或推断 DTU 告警类型 `ILLEGAL_MOVE`。原因是 DTU 只掌握单端口信息，无法判断这根线是“从别的端口移动过来”，还是“误插/新插”。

如果业务上需要识别“疑似移动”，必须由 NMS 在业务层结合以下信息二次推断：

```text
1. 相近时间窗口内多个端口的 CONNECT / DISCONNECT / MOVE 事件
2. 工单任务中的目标端口和目标 UID
3. 同一 jumper_uid 在不同端口的出现/消失轨迹
4. 操作人、任务状态、端口灯控引导记录
```

业务层可以生成 `SUSPECTED_MOVE` 或 `WORK_ORDER_MOVE` 这类 NMS 内部事件，但不得要求 DTU 上报 `ILLEGAL_MOVE`。

#### NMS 实现要求

1. `patchpanel event` 消息只更新物理状态字段，如 `physical_status`、`actual_jumper_uid`、`last_event_type`。
2. `patchpanel alarm` 消息只更新合规状态字段，如 `compliance_status`、`active_alarm_type`、`alarm_active`。
3. NMS 可以用 alarm payload 中的 `actual_jumper_uid` 刷新端口当前观测值，但不得把告警当成事件写入 `last_event_type`。
4. 当同一轮轮询同时收到 `MOVE` 事件和 `ILLEGAL_CONNECT` 告警时，NMS 应同时保存：
   - 物理事件：`MOVE`
   - 非法告警：`ILLEGAL_CONNECT`
   - 综合状态：`PANEL_ILLEGAL_CONNECT` 或业务规则判定的更具体状态
5. 告警恢复以 DTU 后续状态、告警恢复消息或 NMS 查询到 `actual_jumper_uid == expected_jumper_uid` 为准。

---

## 4.4 交换机 SNMP 采集模块

### 4.4.1 标准 MIB

优先使用标准 MIB：

| 能力 | MIB / OID |
|---|---|
| 设备描述 | `SNMPv2-MIB::sysDescr.0` |
| 设备名称 | `SNMPv2-MIB::sysName.0` |
| 运行时间 | `SNMPv2-MIB::sysUpTime.0` |
| 接口名称 | `IF-MIB::ifDescr` / `IF-MIB::ifName` |
| 管理状态 | `IF-MIB::ifAdminStatus` |
| 运行状态 | `IF-MIB::ifOperStatus` |
| 速率 | `IF-MIB::ifSpeed` / `ifHighSpeed` |
| MAC 表 | `BRIDGE-MIB::dot1dTpFdbTable` |
| bridge port 映射 | `BRIDGE-MIB::dot1dBasePortIfIndex` |
| VLAN | `Q-BRIDGE-MIB::dot1qVlanStaticName` / `dot1qPvid` |
| LLDP | `LLDP-MIB::lldpRemTable` |

### 4.4.2 厂商 MIB

默认五个厂家可提供 MIB：

```text
华为
华三
中兴
浪潮
锐捷
```

NMS 建立 `mib_profile` 机制：

```text
vendor
sys_object_id_prefix
port_name_strategy
mac_table_strategy
vlan_strategy
lldp_strategy
vct_supported
vct_oids
mac_limit_supported
mac_limit_oids
cpu_oids
memory_oids
temperature_oids
fan_oids
power_oids
```

如果厂商私有 MIB 不可用，则降级使用标准 MIB。

### 4.4.3 采集周期

SNMP 轮询周期必须支持系统级和设备级配置。默认端口状态轮询周期为 30 秒，可以根据设备规模、交换机性能、网络规模进行调整。

| 任务 | 默认周期 | 说明 |
|---|---:|---|
| 交换机在线检测 | 30 秒 | `sysUpTime.0` |
| 端口状态 | 30 秒 | `ifAdminStatus` / `ifOperStatus`，可配置 |
| MAC 表 | 30~120 秒 | 可配置，规模大时应分批采集 |
| VLAN | 5 分钟 | VLAN 变化不频繁 |
| LLDP | 5 分钟 | 对端设备识别 |
| 全量校准 | 10 分钟 | 修正漏状态 |
| VCT | 手动 / 工单 / 异常触发 | 不建议高频执行 |

---

## 4.5 配线架端口与交换机端口关系管理

### 4.5.1 初始关系来源

支持两种：

1. Excel 批量导入。
2. 页面手动单个添加。

关系表示：

```text
配线架端口  <->  交换机端口
```

示例：

```text
PANEL-A01 / port 1  <->  SW01 / GigabitEthernet1/0/1
PANEL-A01 / port 2  <->  SW01 / GigabitEthernet1/0/2
```

### 4.5.2 Excel 导入建议字段

```text
customer_id
building_name
floor_name
room_name
cabinet_name
cabinet_u_height

dtu_id
dtu_install_cabinet
dtu_u_position

panel_id
panel_position
panel_address
panel_cabinet
panel_u_position
panel_port_id

switch_name
switch_ip
switch_vendor
switch_model
switch_cabinet
switch_u_position
switch_port_name
switch_if_index

expected_jumper_uid
port_role
mac_policy
mac_limit
vlan_id
remark
```

允许为空字段：

```text
building_name
floor_name
room_name
cabinet_name
dtu_install_cabinet
dtu_u_position
panel_cabinet
panel_u_position
switch_cabinet
switch_u_position
expected_jumper_uid
switch_if_index
vlan_id
remark
```

建议必填字段：

```text
customer_id
dtu_id
panel_id
panel_port_id
switch_ip
switch_port_name
```

### 4.5.3 关系校验

导入时需要校验：

1. 同一个 `panel_id + panel_port_id` 不允许绑定多个交换机端口。
2. 同一个 `switch_id + switch_port_name` 不允许绑定多个配线架端口。
3. `panel_position` 必须与 DTU 注册上报的 position 一致；不一致时进入待确认状态。
4. `panel_address` 必须与 DTU 注册上报的 address 一致；不一致时告警或提示修正。
5. `switch_if_index` 可以为空，系统通过 SNMP 端口名称匹配后回填。
6. `expected_jumper_uid` 如果填写，保存后需要通过 `SYNC_PORT_MAPPING` 或 `SYNC_ALL_MAPPING` 下发给 DTU。

---

## 4.6 状态关联引擎

状态关联引擎综合三类信息：

```text
NMS 初始关系
DTU 配线架端口 RFID 状态
交换机 SNMP 当前状态
```

### 4.6.1 状态输入

配线架侧需要拆成两个维度：

```text
physical_status：DISCONNECTED / CONNECTED / UNKNOWN
compliance_status：NORMAL / ILLEGAL_CONNECT / ILLEGAL_DISCONNECT / NOT_SYNCED / UNKNOWN
```

其中 `physical_status` 来自端口事件或当前 `actual_jumper_uid`，`compliance_status` 来自 DTU 非法告警或 `actual_jumper_uid` 与 `expected_jumper_uid` 的比对。

交换机侧状态来自 SNMP：

```text
ifAdminStatus
ifOperStatus
```

MAC 状态来自 SNMP MAC 表：

```text
MAC_NEW
MAC_LOST
MAC_MOVED
MAC_CHANGED
MAC_OVER_LIMIT
MAC_FLAPPING
```

### 4.6.2 综合状态

| NMS 状态 | 判断条件 |
|---|---|
| `UNBOUND` | 未建立配线架端口与交换机端口关系 |
| `PLANNED` | 已建立关系，但尚未完成首次校验 |
| `NORMAL` | 配线架端口有正确 UID，交换机端口 up |
| `PANEL_DISCONNECTED` | DTU 读不到 UID，交换机端口也 down 或未确认 |
| `SWITCH_LINK_DOWN` | DTU 仍读到 UID，但交换机端口 down |
| `PANEL_ILLEGAL_CONNECT` | DTU 上报 `ILLEGAL_CONNECT`，实际 UID 与期望 UID 不一致 |
| `PANEL_ILLEGAL_DISCONNECT` | DTU 上报 `ILLEGAL_DISCONNECT`，期望有 UID 但实际为空 |
| `SWITCH_ADMIN_DOWN` | 交换机端口被 shutdown |
| `MAC_CHANGED` | 端侧 MAC 与基线不一致 |
| `MAC_OVER_LIMIT` | 端口 MAC 数量超过策略阈值 |
| `UNKNOWN` | DTU 或交换机状态不可达 |
| `CONFLICT` | 配线架状态与交换机状态明显冲突 |

### 4.6.3 交换机侧拔线判断

如果交换机侧网线被拔，配线架侧仍插着：

```text
DTU：PANEL_x / port_y physical_status = CONNECTED，actual_jumper_uid 存在
SNMP：SW_x / port_y ifOperStatus = down
NMS：判断为 SWITCH_LINK_DOWN
```

该状态不是 DTU 能直接识别的事件，必须由 NMS 通过 SNMP 与 DTU 状态关联得出。

---

## 4.7 MAC 监控模块

### 4.7.1 采集过程

```text
1. SNMP 采集 dot1dTpFdbTable
2. 解析 MAC -> bridge port
3. 通过 dot1dBasePortIfIndex 映射 bridge port -> ifIndex
4. 通过 ifIndex 映射到 switch_port
5. 形成端口 MAC 快照
6. 与上一轮快照和基线比较
7. 生成 MAC 事件或告警
```

### 4.7.2 MAC 事件

```text
MAC_NEW
MAC_LOST
MAC_MOVED
MAC_CHANGED
MAC_OVER_LIMIT
MAC_FLAPPING
```

### 4.7.3 普通终端口策略

普通电脑、服务器端口通常要求：

```text
允许 MAC 数量 = 1
MAC 与基线不一致即告警
MAC 消失可按策略延迟告警
MAC 迁移立即告警
```

### 4.7.4 AP 二层转发口策略

AP 二层转发时，交换机端口会学习到多个终端 MAC。

端口角色设置为：

```text
AP_BRIDGE
```

策略：

```text
允许多 MAC
记录所有 MAC 历史
支持 MAC 数量阈值
支持黑白名单
支持 MAC 频繁变化告警
支持 MAC 迁移告警
```

如果交换机支持 MAC 限制：

1. 默认提供“建议配置”。
2. 只有在确认设备支持 SNMP SET、SSH 或厂商 API 时，才允许自动下发。
3. 当前阶段因 SSH 不确定，默认不自动下发，只记录能力和策略。

---

## 4.8 VCT 检测模块

### 4.8.1 能力边界

VCT 依赖交换机能力。  
如果交换机支持 VCT，NMS 支持对连接到交换机的终端链路进行检测，包括：

```text
AP
电脑
服务器
摄像头
其他以太网终端
```

### 4.8.2 使用场景

```text
交换机端口 down，但配线架仍读到 UID
端侧设备离线
怀疑网线断路、短路、线序异常
工单排障
人工点击检测
```

### 4.8.3 触发方式

```text
手动触发
工单触发
异常状态触发
```

不建议定期高频触发。

### 4.8.4 VCT 结果

```text
switch_id
switch_port_id
if_index
test_status
pair_a_status
pair_b_status
pair_c_status
pair_d_status
cable_length
fault_distance
raw_result
test_time
```

---

## 4.9 告警模块

### 4.9.1 告警类型

```text
DTU_OFFLINE
DTU_RS485_ERROR
PANEL_OFFLINE
PANEL_CHAIN_BREAK_SUSPECTED
SWITCH_OFFLINE
SNMP_FAILED
PANEL_PORT_DISCONNECT
PANEL_ILLEGAL_CONNECT
PANEL_ILLEGAL_DISCONNECT
SWITCH_LINK_DOWN
SWITCH_ADMIN_DOWN
MAC_CHANGED
MAC_MOVED
MAC_OVER_LIMIT
MAC_FLAPPING
VCT_FAULT
MIB_UNSUPPORTED
```

### 4.9.2 RS-485 串联链路告警

由于配线架是串联级联，某个位置之后的配线架批量离线时，NMS 应判断为链路异常疑似点。

示例：

```text
position 1 online
position 2 online
position 3 offline
position 4 offline
position 5 offline
```

可生成：

```text
PANEL_CHAIN_BREAK_SUSPECTED
疑似 position=2 与 position=3 之间 RS-485 链路中断，或 position=3 配线架故障导致后级不可达。
```

注意：这是 NMS 推断，不能替代现场检测。

---

## 5. 数据库设计

推荐 PostgreSQL。

### 5.1 主要表

```text
customer
building
floor
room
cabinet
device
dtu
dtu_rs485_node
patch_panel
patch_panel_port
switch
switch_port
port_relation
jumper
terminal_mac
mac_snapshot
mac_event
alarm
event_log
snmp_profile
mib_profile
vct_test_record
import_task
import_task_detail
operation_log
system_config
info_point
alarm_push_record
```

### 5.2 device

```text
id
customer_id
device_type          DTU / SWITCH / PATCH_PANEL / AP / SERVER / PC
name
vendor
model
serial_no
management_ip
cabinet_id           可空
u_position           可空
u_height             默认 1
status
created_at
updated_at
```

### 5.3 dtu

```text
id
device_id
customer_id
dtu_id
firmware_version
hardware_version
network_type
signal_strength
mqtt_status
rs485_status
panel_online
panel_offline
last_heartbeat_time
install_cabinet_id   可空
install_u_position   可空
created_at
updated_at
```

### 5.4 dtu_rs485_node

用于表达 DTU 单路 RS-485 串联链路上的每个配线架节点。

```text
id
customer_id
dtu_id
bus_no               默认 1
panel_id
modbus_address
position
panel_uid            可空
cabinet_id           可空
u_position           可空
online
last_poll_time
created_at
updated_at
```

唯一约束：

```text
customer_id + dtu_id + bus_no + position
customer_id + dtu_id + bus_no + modbus_address
customer_id + panel_id
```

### 5.5 patch_panel

```text
id
customer_id
panel_id
dtu_id
rs485_node_id
address
position
cabinet_id
u_position
u_height             默认 1
panel_type           NETWORK_24 / FIBER_48
port_count
online
last_poll_time
created_at
updated_at
```

### 5.6 patch_panel_port

端口表必须区分“物理状态”和“合规/非法告警状态”，不能只用一个 `status` 字段承载全部语义。

```text
id
customer_id
panel_id
port_id

# DTU 原始状态，来自 patchpanel status / jumper status
raw_dtu_status             DISCONNECTED / CONNECTED / ILLEGAL / UNKNOWN

# 物理状态，来自 event 或当前 actual_jumper_uid
physical_status            DISCONNECTED / CONNECTED / UNKNOWN
actual_jumper_uid          当前实际读到的 UID，可为 null
expected_jumper_uid        NMS 下发给 DTU 的期望 UID，可为 null

# 事件维度
last_event_type            CONNECT / DISCONNECT / MOVE / null
last_event_uid             当前事件 UID
last_previous_jumper_uid   MOVE/DISCONNECT 时的旧 UID
last_event_time

# 合规/告警维度
compliance_status          NORMAL / ILLEGAL_CONNECT / ILLEGAL_DISCONNECT / NOT_SYNCED / UNKNOWN
active_alarm_type          ILLEGAL_CONNECT / ILLEGAL_DISCONNECT / null
alarm_active               true / false
last_alarm_time
last_alarm_severity        WARNING / CRITICAL / null

created_at
updated_at
```

设计原则：

```text
EVENT 更新 physical_status，不直接代表非法。
ALARM 更新 compliance_status，不直接代表发生了 MOVE。
不存在 DTU 告警类型 ILLEGAL_MOVE。
```

### 5.7 switch

```text
id
customer_id
device_id
name
vendor
model
management_ip
snmp_version
snmp_community
snmp_v3_user
snmp_profile_id
mib_profile_id
sys_object_id
sys_descr
sys_name
sys_uptime
syslog_enabled       默认 false
trap_enabled         默认 false
ssh_enabled          默认 false
vct_supported
mac_limit_supported
last_snmp_time
status
created_at
updated_at
```

### 5.8 switch_port

```text
id
customer_id
switch_id
if_index
if_name
if_descr
port_no
admin_status
oper_status
speed
vlan_id
port_role            NORMAL / AP_BRIDGE / SERVER / UPLINK / UNKNOWN
mac_limit
mac_limit_enabled
last_status_time
created_at
updated_at
```

### 5.9 port_relation

```text
id
customer_id

dtu_id
panel_id
panel_port_id

switch_id
switch_port_id
switch_if_index
switch_port_name

expected_jumper_uid
actual_jumper_uid

panel_status
switch_admin_status
switch_oper_status
relation_status

mac_policy
mac_baseline_mode
mac_baseline_value
mac_last_snapshot_id

created_by
created_at
updated_at
last_check_time
```

唯一约束：

```text
customer_id + panel_id + panel_port_id
customer_id + switch_id + switch_port_id
```

---

## 6. 关键业务流程

## 6.1 DTU 注册流程

```text
1. DTU 连接 MQTT Broker
2. DTU 发布 register 消息
3. NMS 解析 customer_id、dtu_id、panel_count、panels[]
4. NMS 创建或更新 DTU
5. NMS 根据 panels[] 创建或更新 dtu_rs485_node
6. NMS 创建或更新 patch_panel
7. NMS 按 panel_id、address、position 维护串联链路顺序
8. NMS 标记 DTU 在线
9. NMS 可触发 READ_PANEL_STATUS 或 QUERY_JUMPER_STATUS 做初始同步
```

## 6.2 配线架与交换机关系导入流程

```text
1. 用户上传 Excel
2. NMS 解析每行关系
3. 校验 DTU、panel_id、panel_port_id
4. 校验交换机 IP 和端口名
5. 通过 SNMP 获取交换机端口列表
6. 自动匹配 ifIndex
7. 校验端口唯一性
8. 写入 port_relation
9. 若有 expected_jumper_uid，则下发 SYNC_PORT_MAPPING 或批量下发 SYNC_ALL_MAPPING
10. 触发状态关联计算
```

## 6.3 配线架侧拔插识别

```text
1. 跳线在配线架侧插入、拔出或更换
2. DTU 轮询 RFID UID 变化
3. DTU 上报 CONNECT / DISCONNECT / MOVE
4. NMS 更新 patch_panel_port
5. NMS 查找 port_relation
6. NMS 查询或读取最近一次 switch_port 状态
7. NMS 计算 relation_status
8. 页面和告警中心更新
```

## 6.4 交换机侧拔线识别

```text
1. 网线在交换机侧被拔掉
2. DTU 仍能读到配线架侧 jumper_uid
3. SNMP 下一轮采集发现 switch_port.ifOperStatus = down
4. NMS 根据 port_relation 找到对应配线架端口
5. 若 patch_panel_port.physical_status = CONNECTED，则判断 SWITCH_LINK_DOWN
6. NMS 生成告警并展示为交换机侧链路断开
```

## 6.5 MAC 变化识别

```text
1. SNMP 定期采集 MAC 表
2. 映射到 switch_port
3. 生成当前 MAC 快照
4. 与上一轮快照和基线对比
5. 生成 MAC_NEW / MAC_LOST / MAC_MOVED / MAC_CHANGED / MAC_OVER_LIMIT / MAC_FLAPPING
6. 对普通终端口直接告警
7. 对 AP_BRIDGE 端口按多 MAC 策略记录和告警
```

---

## 7. 后台服务拆分

### 7.1 nms-api

职责：

```text
REST API
WebSocket
用户认证
资产管理
机柜视图
端口关系管理
Excel 导入
告警查询
VCT 手动触发
```

### 7.2 nms-mqtt-consumer

职责：

```text
连接独立 MQTT Broker
订阅 DTU 标准主题
解析消息
去重
更新 DTU / 配线架 / 端口状态
投递状态关联任务
```

### 7.3 nms-snmp-worker

职责：

```text
交换机 SNMP 轮询
端口状态采集
MAC 表采集
VLAN / LLDP 采集
VCT 检测
MIB Profile 适配
```

### 7.4 nms-correlation-worker

职责：

```text
计算 port_relation.relation_status
生成告警
恢复告警
推送 WebSocket 更新
```

### 7.5 nms-scheduler

职责：

```text
定时触发 SNMP 采集
定时检查 DTU 心跳
定时检查交换机状态
定时做全量状态校准
```

---

## 8. Python 技术栈

```text
FastAPI
SQLAlchemy 2.x
Alembic
PostgreSQL
Redis
Celery 或 Dramatiq
APScheduler
paho-mqtt 或 gmqtt
pysnmp
openpyxl
pydantic
uvicorn
```

---


## 10.9 告警大图推送与快速定位

告警模块除列表查询外，需要支持运维大屏弹窗推送能力。

### 告警类型

至少支持：

```text
跳线告警
配线架脱机告警
DTU 控制器告警
RS-485 链路异常告警
交换机端口 link down 告警
MAC 变化告警
SNMP 采集失败告警
```

### 告警展示要求

1. 告警产生后，通过 WebSocket 推送前端。
2. 前端支持大图或大弹窗展示数秒钟，提醒运维人员。
3. 弹窗展示内容包括告警级别、告警类型、楼栋、楼层、房间、机柜、设备、端口、时间。
4. 弹窗点击后直接进入告警现场环境。
5. 告警详情页应展示完整定位链路：

```text
客户 -> 楼栋 -> 楼层 -> 房间 -> 机柜 -> DTU -> 配线架 -> 配线架端口 -> 交换机 -> 交换机端口 -> 信息点
```

6. 告警支持确认、忽略、恢复、关闭、历史查询。

## 11. 状态颜色建议

| 颜色 | 状态 |
|---|---|
| 灰色 | 未规划 / 未连接 |
| 绿色 | 正常 |
| 黄色 | 已规划但未完成确认 |
| 橙色 | 状态不一致或交换机侧链路断开 |
| 红色 | 非法接入、非法断开、MAC 异常、严重告警 |
| 蓝色 | 设备离线或状态未知 |

---

## 12. 安全设计

### 12.1 MQTT

```text
Broker 用户名密码
按 customer_id 做 ACL
生产环境启用 TLS
DTU 只能发布/订阅自己的主题
NMS 拥有订阅和控制权限
```


### 12.3 API

```text
JWT
RBAC
操作审计
敏感信息加密
导入文件校验
```

---

## 13. 最终结论

本设计采用以下核心思路：

```text
DTU 负责一条 RS-485 串联链路上的配线架 RFID 状态采集
配线架通过 RS-485 串联，可跨多个机柜
NMS 通过 MQTT 接收 DTU 标准消息，不修改 DTU 接口
NMS 通过 SNMP 轮询交换机，获取端口状态、MAC、VLAN、LLDP、VCT 能力
配线架端口与交换机端口关系由 Excel 或人工维护
NMS 负责最终状态关联、告警、机柜展示和运维闭环
```

当前最关键的状态判断原则：

```text
配线架侧变化：由 DTU 识别
交换机侧链路变化：由 SNMP 识别
端侧 MAC 变化：由 SNMP MAC 表识别
最终原因归类：由 NMS 状态关联引擎完成
```


## 14. DTU 事件与告警实现结论补充

NMS 的设计和开发必须落实以下原则：

```text
DTU EVENT 解决“有没有发生物理变化”。
DTU ALARM 解决“当前实际 UID 是否符合平台期望”。
NMS RELATION_STATUS 解决“结合交换机、DTU、工单、MAC 后业务上如何解释”。
```

因此：

1. `MOVE` 是事件，不是非法告警。
2. `ILLEGAL_CONNECT` 是非法接入/不符合期望，不代表一定是移动。
3. `ILLEGAL_DISCONNECT` 是期望有跳线但实际没有。
4. 不存在 DTU 告警 `ILLEGAL_MOVE`。
5. 若 NMS 需要判断移动，必须在业务层基于多端口事件、同一 UID 轨迹和工单规则生成内部判断，不能修改 DTU 标准协议。


## 15. v1.1 新增需求实现确认清单

| 新增要求 | 当前文档处理结果 |
|---|---|
| 设备侧 Syslog/Trap 主动上报作为系统配置，无法开启则 SNMP 轮询 | 已在 2.4、10.8 中补充 |
| SNMP 轮询频率可配置，默认 30 秒 | 已在 4.4.3、10.8 中补充 |
| 楼栋管理，多栋楼，信息可修改，支持中英文数字 | 已在 10.7.1 中补充 |
| 楼层界面，1F/2F/3F，房间信息维护 | 已在 10.7.2 中补充 |
| 信息点管理，导入、人员、电话、部门、MAC、IP、单个/批量修改、排序、总量 | 已在 10.7.3 中补充 |
| 通过信息点编号、电话、房间搜索并切入实际环境 | 已在 10.7.4 中补充 |
| 告警模块支持跳线、配线架脱机、控制器告警，大图推送，快速定位 | 已在 10.9 中补充 |


## 16. v1.2 Web 运维门户补齐设计

本轮以竞品门户能力为参照，但仍以本项目 NMS 边界为准：运维人员通过 Web 门户操作 NMS 后台；DTU 仍由第三方系统提供，NMS 不实现 DTU 本地 Web 配置。

### 16.1 权限与登录

新增本地用户体系：

```text
User
role: ADMIN / OPERATOR / VIEWER
status: ENABLED / DISABLED
mode: ENGINEERING / COMMAND
```



### 16.4 指令闭环

新增 `dtu_command` 记录所有 Web 或 API 发起的 DTU 控制指令：

```text
PENDING -> ACKED -> SUCCEEDED / FAILED
PENDING -> CANCELLED
```

每条指令保存 `msg_id`、MQTT topic、完整 message、操作员和 DTU response，便于断电恢复后追踪重复上报和现场执行状态。


### 16.6 告警处理流

告警状态扩展为：

```text
ACTIVE / ACKED / PROCESSING / RECOVERED / IGNORED / CLOSED
```

`alarm_action` 记录确认、忽略、恢复、关闭等动作，保存操作人、备注、时间和扩展详情。Web 门户可在告警中心执行定位、确认、忽略、关闭和恢复，WebSocket 仍用于活跃告警弹窗推送。

### 16.7 交换机端口移动与未纳管端口

当关系中存在 MAC 基线，且该 MAC 在其他交换机端口出现时，NMS 将关系状态推导为 `SWITCH_PORT_MOVED` 并生成内部告警。该判断是 NMS 业务层能力，不改变 DTU MQTT 标准中的事件和告警定义。

交换机端口查询支持按绑定状态和 `oper_status` 筛选；报表层提供未纳管但已 up 的交换机端口清单，用于发现绕过配线架或尚未纳管的现场连接。
