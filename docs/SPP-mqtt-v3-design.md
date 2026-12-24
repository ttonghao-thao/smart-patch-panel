# SPP MQTT 协议 v3 适配方案

> 仓库：https://github.com/ttonghao-thao/smart-patch-panel\
> 目标分支：`fix/spp-v3`，基于 `fix/cad-recognition-audit`\
> 协议依据：[线架系统功能需求与MQTT协议设计v3](线架系统功能需求与MQTT协议设计v3.md)（v3.0，按 DTU 当前代码整理）\
> 版本：v1.0 · 2026-12-24\
> 状态：已实施，本地自动化验证通过，现场设备验收待完成。

现行契约以 [INTERFACES](INTERFACES.md#mqtt)、[DOMAIN_MODEL](DOMAIN_MODEL.md#edge) 和 [ARCHITECTURE](ARCHITECTURE.md#mqtt-v3) 为准。本文记录方案取舍和设计依据，不作为第二份契约。决定见 [ADR-036](decisions/ADR-036-mqtt-protocol-v3.md)，验证证据见[变更记录](changes/2026-12-24-mqtt-v3.md)。

## 1. 背景与目标

v3 是 DTU 方按当前固件代码整理的最新规范，取代旧文档的 MQTT 章节。平台的入站校验、端口状态语义、身份、配置任务、OTA 和核心文档仍按 v2。对照源码确认：v3 固件 DTU 接入后，蜂窝网络设备无法注册，多类回包被拒收，指定设备的配置下发和固件升级无法完成。

目标：

- v3 固件 DTU 的注册、状态、事件、告警、回包、配置广播和 OTA 在平台上全链路可用。
- 不改协议，不补猜设备行为。规范字段必须支持，非规范字段继续忽略。
- 不做数据库迁移，历史任务和回包保持可读。
- 协议源、帮助页副本、校验器、处理器、测试和文档保持同步。

不在本次范围：DTU 固件和 Broker；0x10 下发期望卡号的寄存器映射；`READ_PANEL_STATUS` 的 `target=all` 在固件侧的实现；REGISTER 与 STATUS 的 position 口径统一。

## 2. 差距与设计选择

| 编号 | v3 行为 | 适配前 | 设计选择 |
|---|---|---|---|
| G1 | `network_type=cellular` | 白名单没有 cellular | 加入白名单，保留 4g/5g 兼容旧固件 |
| G2 | `error_code=1008`，卡号下发硬件失败 | 白名单没有 1008 | 加入白名单 |
| G3 | 失败回包 `result={}`，`error_code` 缺省或 0 | 要求非 0 错误码和 null result | 以 `success` 为准，失败只要求空结果和非空错误描述 |
| G4 | BROADCAST_CONFIG 幂等跳过为 `success=true` + `1011` | 成功必须 `error_code=0` | 接受为跳过，任务记未知并保留 1011 |
| G5 | READ_PANEL_STATUS 回包发在面板状态主题，`type=RESPONSE` | 该主题只接受 STATUS | 接收并校验 command，只写命令日志 |
| G6 | address 1～247 | 不超过 127 | 校验器、入站冲突判断、监控数量核对三处同步到 247 |
| G7 | 自定义 panel_id | 必须等于 `PANEL_{dtu_id}_{address}` | 只校验主题安全，资产身份不变 |
| G8 | 期望卡号兼容 12 位 | 只接受 16 位 | 新增 JumperUid；下发和录入接受 12 或 16 位，比对取后 12 位 |
| G9 | `ILLEGAL` + 空 UID 是读卡成功的非法拔出 | 视为读数不确定 | 作为可信空采样，告警解除规则不变 |
| G10 | OTA 使用 `.tar.gz` 应用包 | zip 加 `manifest.yml` | 直接上传 `.tar.gz`，平台只读版本并计算校验和 |
| G11 | 没有 `APPLY_DTU_CONFIG` | 指定 DTU 时逐台下发该命令 | 只保留按租户广播；指定下发 400，重试 409 |
| G12 | `checksum_type` 可为 SHA1 | 只接受 MD5/SHA256 | 扩展到 MD5/SHA1/SHA256 |
| G13 | REGISTER 与 STATUS 的 position 口径不同 | 只取 REGISTER | 维持较新样本覆盖，不换算 |

## 3. 设计原则

1. 设备结论以 `success` 为准，平台不替设备推断成败。
2. 可信采样指读卡成功且状态与 UID 不冲突。只有可信采样才能改变物理占用、进入映射预览、触发告警解除。
3. 规范字段全部支持，非规范字段忽略。原报文先独立落库，再处理。
4. 入口收窄但不删实现。v3 不支持的入口返回明确的 400 或 409，内部实现和历史记录保留，固件支持后可以恢复。
5. 固件行为不明确的地方列为待确认，平台不模拟。

## 4. 总体结构

```mermaid
flowchart LR
    DTU[DTU v3固件] -->|REGISTER·STATUS·EVENT·ALARM·RESPONSE| Inbox[入站收件箱]
    Inbox --> Validator[MqttProtocolValidator]
    Validator -->|面板STATUS| Snapshot[端口快照映射]
    Validator -->|面板RESPONSE| Evidence[命令日志证据]
    Validator -->|response主题| Command[命令与配置任务回包]
    Snapshot --> Ledger[dtu_port_states·nms_patch_panel_ports]
    Ledger --> Display[五色展示与告警解除]
    Sync[NmsMappingSyncService] -->|READ_PANEL_STATUS·映射下发| DTU
    Task[DtuConfigTaskService] -->|BROADCAST_CONFIG| DTU
    Firmware[DtuFirmwarePackageService] -->|OTA_UPGRADE| DTU
    Uid[JumperUid] -.-> Snapshot
    Uid -.-> Sync
    Uid -.-> Display
```

校验顺序沿用现有链路：信封、主题路由、载荷分支、身份，最后才是业务投影。任何一步失败都保留原报文，不更新状态。

## 5. 入站校验与回包形态

回包按下表判定，不符合的拒收并保留原报文。

| 回包 | 接受条件 | 平台处理 |
|---|---|---|
| 成功 | `success=true`、`error_code=0`、对象 result、null error_message | 按 command 更新命令或任务结果 |
| 幂等跳过 | `success=true`、`error_code=1011`、command 为 BROADCAST_CONFIG | 尝试记未知，保留 1011，须人工核查 |
| 失败 | `success=false`、result 为 null 或空对象、error_message 非空；error_code 缺省按 0，非 0 时须在白名单内 | 记失败并展示 error_message |
| 面板状态主题上的 RESPONSE | command 为 READ_PANEL_STATUS，其余条件同上 | 写入命令日志，不改端口状态和查询状态 |

两项取舍：

- 失败回包放宽。v3 固件在 Modbus 读取失败时可能不填 `error_code`，`result` 也可能是空对象。平台如果坚持旧的严格形态，就只能等到超时，看不到设备给出的原因。
- READ_PANEL_STATUS 回包只作证据。映射预览要求查询发布之后的新鲜 STATUS 采样。如果让回包完成查询，紧接着的周期上报会被当成旧回包，预览拿不到可用数据。

## 6. 端口状态语义

每个端口独立解析，单口异常不影响同包其他端口。

| 上报 status | jumper_uid | 原始状态 | 物理状态 | 可信采样 | 含义 |
|---|---|---|---|---|---|
| CONNECTED | 16 位有效 | CONNECTED | CONNECTED | 是 | 正常插卡 |
| ILLEGAL | 16 位有效 | ILLEGAL | CONNECTED | 是 | 非法插入 |
| DISCONNECTED | null | DISCONNECTED | DISCONNECTED | 是 | 空闲 |
| ILLEGAL | null | ILLEGAL | DISCONNECTED | 是 | 非法拔出，读卡成功但期望的卡不在 |
| UNKNOWN | null | UNKNOWN | UNKNOWN | 否 | 设备没有读到卡 |
| UNKNOWN 或 DISCONNECTED | 非 null | 原值 | UNKNOWN | 否 | 状态与 UID 冲突 |
| CONNECTED | null 或全零 | 原值 | UNKNOWN | 否 | 读卡失败或无效卡号 |
| 任意 | 格式错误或字段缺失 | 原值 | UNKNOWN | 否 | 无法解释 |
| 任意 | 同包 port_id 重复 | UNKNOWN | UNKNOWN | 否 | 重复编号 |

- `ILLEGAL` 的两种形态都保留原始状态，展示层据此区分红色非法插入和蓝色非法拔出。
- 不可信的端口在端口总览标记 `telemetryKnown=false`，机柜和链路核验显示未知，活动告警保持。
- 告警解除规则不变：实测卡号等于已应用期望才解除，无卡只在无已应用期望时解除。因此非法拔出不会自动消警，期望卡重新插入后才恢复。
- 硬件映射预览仍要求完整可信采样。

## 7. 身份与卡号模型

- 资产身份由 DTU 主键加 RS485 address 决定。DTU 或 address 变化创建新资产，panel_id 只是通信标识。
- panel_id 只要求非空、不超过 128 字符、不含 `/`、`+`、`#` 和空白，前三者会破坏主题层级。同一 DTU 上 panel_id 与 address 的对应关系和建档值不一致时，该条观测不更新状态，原报文留在收件箱。这是既有的身份冲突保护。
- 上报的 jumper_uid 固定为 16 位大写十六进制：前 4 位是 DTU 前缀，后 12 位是硬件卡号。前缀来自 DTU 配置或本机 MAC，同一张卡经不同 DTU 上报会得到不同的 16 位值。
- 期望值录入和下发接受 12 位卡号或 16 位 UID，录入时去空白并转大写。比对统一取后 12 位，台账保留上报的 16 位原值。
- address、position、`panel_count`、`panels` 长度和 `panel_online/offline` 的上限统一为 247。

## 8. 控制命令与完成判据

| 命令 | 完成判据 |
|---|---|
| SET_PORT_LED、SYNC_PORT_MAPPING、SYNC_ALL_MAPPING、REBOOT | response 主题的回包（v3 3.8） |
| QUERY_DTU_STATUS、QUERY_JUMPER_STATUS、QUERY_ENV_SENSOR | 各自状态主题的 STATUS |
| READ_PANEL_STATUS | 面板状态主题的 STATUS 等待集合；回包只作证据 |
| OTA_UPGRADE | 多阶段 response 和进度 STATUS，最终以重启后 REGISTER 的版本确认 |

SYNC 类命令的 jumper_uid 可为 12 位、16 位或 null，null 表示清除期望。v3 没有 `APPLY_DTU_CONFIG`，平台不再创建该命令，历史回包仍可解码。正式测试入口提供除 OTA 外的 8 种命令。

## 9. 配置任务

1. 创建任务时固定租户内满足条件的 DTU 快照，写入任务、目标和尝试，再发布一条 BROADCAST_CONFIG。
2. 回包按 original_msg_id、租户、DTU 和命令类型匹配后，才进入任务证据。
3. 后台按持久化的截止时间处理等待和重启遗留。未发送的过期任务记发布失败，已尝试且没有确定结果的记未知。
4. `scope=SELECTED` 返回 400，重试预览和重试返回 409。历史指定范围的任务和尝试记录照常展示。

`mqtt_keepalive`、`modbus_timeout_ms`、`event_debounce_ms` 在 v3 固件上只保存不生效。平台照常校验取值范围，并在下发前向操作员说明。

## 10. OTA 固件包

1. 上传 `.tar.gz`。平台流式落盘并计算整包 SHA-256，不把整包读进内存。
2. 顺序扫描 tar 条目，找到 `firmware/firmware.json` 后停止，读取 `firmware_version` 或 `version` 作为版本。不解包到磁盘。
3. 防护上限：单包大小取 `APP_FIRMWARE_MAX_FILE_SIZE_BYTES`（默认 64 MiB）；清单 JSON 不超过 64KB；读到清单前累计扫描不超过 256 MiB 或 20000 个条目。
4. 任一步失败都删除已落盘文件并返回 400。
5. OTA_UPGRADE 的 `checksum_type` 支持 MD5、SHA1、SHA256，`file_size` 取 `.tar.gz` 的字节数。
6. 下载、校验、写入和重启由 DTU 完成，平台只跟踪进度和最终 REGISTER 版本。

## 11. 兼容性与数据影响

- 无数据库迁移。V31 起的监控视图不含地址上限，V8 触发器已把 1011 归为未知。
- 旧固件继续可用：`network_type` 仍接受 4g/5g，历史 `APPLY_DTU_CONFIG` 回包仍可解码。
- 升级后不再可用：指定 DTU 配置下发与重试、zip 固件包和 manifest 模板、127 地址上限、panel_id 必须等于默认形式。
- 回滚可部署前一镜像。回滚后 v3 报文重新被拒收，已上传的 `.tar.gz` 仍在 `uploads/firmware/`。

## 12. 接口与页面

| 变化 | 结果 |
|---|---|
| `POST /api/dtu-config/tasks` 的 `scope=SELECTED`，旧 `/api/mqtt/broadcast/config` 同理 | 400，提示当前固件不支持指定设备下发 |
| `retry-preview` 和 `retry` | 409，提示按租户重新下发 |
| `POST /api/dtus/firmware/upload` | 只接受 `.tar.gz`，返回版本、地址、字节数和 SHA-256 |
| `POST /api/dtus/{id}/ota-upgrade` | checksumType 接受 MD5、SHA1、SHA256 |
| 控制测试状态接口的 `responses` | 增加面板状态主题上的 READ_PANEL_STATUS 回包 |
| DTU 参数页 | 下发对象只有“全部 DTU”，并说明三项仅保存不生效 |
| DTU 参数历史页 | 重试入口置灰并有提示 |
| 固件升级页、DTU 管理页 | 上传 `.tar.gz`，不再提供 manifest 模板 |

字段级契约见 [INTERFACES](INTERFACES.md#mqtt)，页面规则见 [FRONTEND_UI](FRONTEND_UI.md#系统配置与基础资料)。

## 13. 验证

自动化验证的范围、计数和修复过程见[变更记录](changes/2026-12-24-mqtt-v3.md)。现场按下表验收，使用 v3 固件的测试 DTU：

| 场景 | 操作 | 预期 |
|---|---|---|
| 注册 | 蜂窝网络 DTU 注册，含 address 247 和自定义 panel_id 的配线架 | 建档成功，资产按 DTU + address 识别 |
| 非法拔出 | 拔出已配置期望的跳线 | 显示非法拔出，告警保持；插回后恢复 |
| 非法插入 | 向未配置期望的端口插卡 | 显示非法插入并保留卡号 |
| 读卡失败 | 制造单口读卡异常 | 该口显示未知，相邻端口不受影响，告警保持 |
| 状态查询 | 发起 READ_PANEL_STATUS | 回包出现在结果区，查询由随后的 STATUS 完成 |
| 映射下发 | 下发 12 位卡号，再制造硬件失败 | 成功回包更新已应用映射；1008 显示为失败并带原因 |
| 配置广播 | 向已应用同版本的租户非强制下发 | 目标记未知并保留 1011 |
| 指定下发 | 调用 `scope=SELECTED` 和重试接口 | 400 和 409，页面入口置灰 |
| OTA | 上传厂商 `.tar.gz` 并下发 | 上传返回包内版本，重启后 REGISTER 确认版本 |

可执行的验收项见[系统设备与 OTA 回归](regression/system-device-and-ota.md)和[已确认基线决策回归](regression/confirmed-baseline-decisions.md)。

## 14. 待确认事项与后续

需 DTU 方确认，不阻塞使用：

1. `firmware/firmware.json` 里版本字段的名字。平台兼容 `firmware_version` 和 `version`。
2. 离线 Panel STATUS 是否带非空 `last_poll_time`。校验器要求该字段存在且非空。
3. REGISTER 与 STATUS 的 position 口径不同时，现场以哪一处为准。
4. 0x10 下发期望卡号的寄存器映射。

需要结合现场决定是否继续调整：

5. v3 固件对 `READ_PANEL_STATUS` 的 `target=all` 只读一次地址 1，并把同一结果发到每个面板主题。平台状态由周期 STATUS 驱动，不受影响，但回包证据对非 1 号面板没有意义。改为按 panel_id 逐台查询会改变等待集合和并发规则。
6. DTU 上自定义 panel_id 改名后，平台不更新该面板状态。是否允许较新样本改名，取决于现场是否存在改名操作。
