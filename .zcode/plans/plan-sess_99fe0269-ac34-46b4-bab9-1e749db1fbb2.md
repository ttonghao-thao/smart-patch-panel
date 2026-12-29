# 按 MQTT 协议 v3 适配系统

## Context

v3（`docs/线架系统功能需求与MQTT协议设计v3.md`，尚未入 Git）是最新规范，取代旧文档的 MQTT 章节。当前协议源、帮助页副本、后端校验、DTU 配置任务、OTA 和各核心文档仍按 v2，已核实 v3 DTU 的多类报文会被平台拒收或执行失败。

已确认的取舍：

- 下线“指定 DTU 下发”和“重试”（v3 无 `APPLY_DTU_CONFIG`）。
- `ILLEGAL` + 空 UID 按 v3 采纳为可信空采样。
- address 1–247、自定义 panel_id、按 12 位卡号比对 UID 全部纳入。
- 级联位置维持“较新样本覆盖”，只补文档说明。
- OTA 改为直接上传 `.tar.gz`。
- v3 成为唯一 MQTT 协议源，旧文档只留设备与 Modbus 章节。

不提交、不推送，除非你另行要求；分支保持 `fix/cad-recognition-audit`。预计没有数据库迁移。

## 里程碑

### M1 协议源切换（MQTT-V3-01）

1. v3 文件 `chmod u+w` 后纳入 Git。
2. `docs/线架系统功能需求与MQTT协议设计.md` 只保留第 0–6 章：第 7–9 章移除，原位留一节指向 v3。
   - 第 1、4 章里与 v3 冲突的术语按 v3 修正：jumper_uid 组成、panel_uid 小写、address 上限 247。
   - 第 6 章功能码表加一行说明 0x10 用于下发期望卡号，不补 v3 没写的寄存器地址。
   - `## 6. DTU 与配线架间协议（MODBUS-RTU）` 标题不动，INTERFACES:195 的锚点依赖它。
3. 引用改指 v3：`PROJECT_CORE.md:7`（v3 必须是该行唯一反引号包裹的 `docs/…MQTT….md` 路径，治理脚本取第一个匹配）、`README.md:7`、`CONTRIBUTING.md:30`、`TASK_BOARD.md:218`、`INTERFACES.md:159/186`。
4. `frontend/public/docs/mqtt-protocol.md` 替换为 v3 全文，LF 换行、逐字节一致。
5. 修正 v3 内 3 处残留旧编号（`:280`、`:847` 的 7.6 改 3.4；`:470` 的“第 5 章”改“第 4 章”），不改语义。

### M2 入站校验与回包形态（MQTT-V3-02）

主要改 `MqttProtocolValidator.java` 和 `MqttMessageProcessor.java`。

- `network_type` 增加 `cellular`，保留 4g/5g 兼容旧固件；`frontend/src/utils/opsMonitor.ts` 补标签。
- 错误码白名单加 1008。
- 失败回包放宽：`result` 允许 `{}`（按 null 处理），`error_code` 允许缺省或 0。
- BROADCAST_CONFIG 幂等跳过：接受 `success=true` + `error_code=1011`。V8 触发器会把它判为 UNKNOWN 并记下 1011，无需迁移。
- READ_PANEL_STATUS 回包：`patchpanel/.../status` 主题允许 `type=RESPONSE`，且 `command` 必须是 READ_PANEL_STATUS。
  - 新增处理分支：落 `mqtt_messages`，按 `original_msg_id` + 租户 + DTU 关联命令并写一条 `command_logs` 证据。
  - 命令完成判据不变，仍由 STATUS 驱动；不改端口状态和面板在线状态。原因是映射预览要求查询之后的新鲜 STATUS，若让回包提前完成命令会判成旧回包。
  - 控制测试页的回包列表补充展示这条回包。
- 出站 `COMMANDS` 移除 `APPLY_DTU_CONFIG`；`RESPONSE_COMMANDS` 保留，用于解码历史回包。
- 更新 `MqttStatusCommandTracker.java:12-15` 的注释（v3 查询回包带 `original_msg_id`，平台仍不靠它关联）。
- OTA 的 `checksum_type` 扩展到 MD5/SHA1/SHA256（`NmsDtuPortalController.java:285-298`、校验器 `:39`）；`frontend/src/utils/dtuFirmware.ts` 错误文案补 9999。
- 测试：`MqttMessageProcessorTest` 补 cellular、1008、失败回包形态、1011、面板主题 RESPONSE；`DtuConfigTaskPostgresTest` 补 1011 用例并提高下限。

### M3 端口状态语义（MQTT-V3-03）

- `portSnapshot`：`ILLEGAL` + 空 UID 映射为物理 `DISCONNECTED`，原始状态保留 `ILLEGAL`；`CONNECTED` + 空 UID 仍为 UNKNOWN。
- 五色沿用 `PortLinkStatusService.display` 现有逻辑得出非法拔出或空闲，不改。
- 告警解除规则不变：`recoverAlarmIfCompliant` 仍要求实测 UID 等于已应用期望，空 UID 不会解除告警。
- `NmsMappingSyncService.java:288-289` 的一致性校验接受“原始 ILLEGAL + 空 UID”。
- 测试：调整 `unresolvedReadNeverSuppliesCurrentUid`、`mixedSnapshotPreservesAlarmUntilReliableRecovery`，新增 ILLEGAL + 空 UID 用例。

### M4 身份放宽（MQTT-V3-04）

- address 1–247，三处同步：校验器（address、`panel_count`/`panels` 长度/`panel_online`/`panel_offline` 上限、position 上限）、`MqttMessageProcessor.conflicts`（`:826`）、`PanelMonitoring.checkPositions`（`:78`）。现行监控视图 V31 没有 127 条件，不需要迁移。
- 自定义 panel_id：不再要求等于 `PANEL_{dtu_id}_{address}`，改为非空、不超过 128 字符、不含 `/ + #` 和空白；资产编号仍由 `panelAssetId` 按 DTU + 地址生成，保证唯一。
- 按 12 位卡号比对：新增 `JumperUid` 工具（12/16 位有效性、取后 12 位、等价比较、录入归一化），替换这些比较点：
  - `PortLinkStatusService`、`PlannedLinkVerificationService.decide`
  - `MqttMessageProcessor.recoverAlarmIfCompliant` 和 `hasAppliedMapping`（SQL 改为比较后 12 位）
  - `NmsMappingSyncService.normalizeUid`（`:624-636`、`:33`），录入同时接受 12 位
  - 出站 SYNC_* 校验（12 或 16 位）
- 实施时检索其余比较点（RackController、LinkEventCorrelationService、PortOverviewService、PortTopologyService，以及 `V1__final_schema.sql:1560` 的旧视图），仍在用的才改。台账仍按上报的 16 位记录。
- 测试：`MonitoringPostgresTest.registrationChecksAddressAndProtocolIdentity` 改为 247 接受、248 拒绝、自定义 panel_id 接受；新增“前缀不同但卡号相同判匹配”用例；控制测试页 UID 提示改为 12 或 16 位。

### M5 配置任务收窄（MQTT-V3-05）

- `DtuConfigTaskService`：
  - `input()` 拒绝 `scope=SELECTED`，返回 400。
  - `createLegacy` 的非 ALL 分支同样拒绝。
  - `retryPreview` 和 `retry` 返回 409，文案说明当前固件不支持定向下发。
  - 内部定向发布方法保留不删，固件支持后可恢复；不改表结构，历史任务照常展示。
- 前端：`DtuConfigPage.vue` 去掉“指定 DTU”选项；`DtuConfigHistory.vue` 重试入口置灰并提示原因。
- 测试：`DtuConfigTaskPostgresTest`（SELECTED 与重试被拒、ALL 流程不变）、`deviceCatalog.test.ts:183-190`。

### M6 OTA 固件包（MQTT-V3-06）

- 重写 `DtuFirmwarePackageService`：
  - 只接受 `.tar.gz`。
  - 流式落盘并计算 SHA-256，不把整包读进内存。
  - 用 commons-compress 读取包内 `firmware/firmware.json` 取版本（接受 `firmware_version` 或 `version`），不解包到磁盘。
  - JSON 不超过 64KB，限制累计解压字节数和条目数，读到即停；失败时删除已落盘文件。
  - `file_size` 取 `.tar.gz` 字节数。移除 zip + manifest 路径。
- 依赖：commons-compress 已由 poi-ooxml 5.3.0 传递引入，pom 显式声明，实施时用 `mvn dependency:tree` 核对版本。
- 新增固件包独立上限 `app.storage.firmware-max-file-size-bytes`（`APP_FIRMWARE_MAX_FILE_SIZE_BYTES`，默认 64 MiB）。
- 前端：`FirmwareUpgradePage.vue`、`DtuManagePage.vue` 的上传改为 `.tar.gz` 并更新文案；移除 manifest 模板下载和 `frontend/public/templates/manifest.yml`。
- 测试：`DtuFirmwarePackageServiceTest` 重写（正常包、缺 firmware.json、JSON 超限、扩展名错误、解压超限）；`NmsDtuPortalControllerTest` 补 SHA1；`dtuFirmware.test.ts`。

### M7 文档、章节号与基线（MQTT-V3-07）

- INTERFACES 的 MQTT 章节按 v3 重写：主题表、载荷分支、命令表、配置任务契约、OTA 包格式、1011、三项配置“仅保存不生效”的说明、固件上传上限。同步 `DOMAIN_MODEL.md:85-86`。
- 新增 ADR-036 记录 v3 适配；DECISIONS 新增一行，并修订受影响的行：MQTT 端口快照、DTU配置范围、DTU-29 地址范围、已确认基线业务边界（DTU 配置仅全部）、MQTT上行新增字段兼容。
- 章节号改指 v3 编号，范围限现行文档（INTERFACES、DECISIONS、FRONTEND_UI、TASK_BOARD、regression）和代码、前端里的字符串。对照：7.5→3.3、7.6→3.4、7.7→3.5、7.8→3.6、7.10→4、7.11→3.8、7.14→5.1、7.15→5.2、7.16→4.9。
- `docs/changes`、`docs/decisions` 的历史正文不重写，对照表放进新变更记录。
- 新增 `docs/changes/2026-12-24-mqtt-v3.md` 及索引；TASK_BOARD 加 MQTT-V3-01～07、恢复检查点，更新 DTU-01、DTU-02 的剩余风险；FRONTEND_UI、CONFIGURATION、系统操作手册按影响更新。
- 按实际测试总数更新 `.github/workflows/ci.yml`、`AGENTS.md` 和 `scripts/check-backend-tests.py` 的基线与下限。

## 需 DTU 方确认（写入变更记录，不阻塞实施）

- `firmware/firmware.json` 里版本字段的名字。
- 离线 Panel STATUS 是否带非空 `last_poll_time`。校验器要求它存在且非空，否则这条离线报文会被拒收。
- REGISTER 与 STATUS 的 position 口径不一致。地址不连续时位置会在两套编号间切换，文档会注明。
- 0x10 下发期望卡号的寄存器映射。

## 验证

1. 后端：用独立临时 PostgreSQL 库、按 CI 的环境变量启用全部集成用例，跑 `mvn -B clean test`，要求零失败、零错误、零跳过；再跑 `python3 scripts/check-backend-tests.py --minimum <新基线>`。本机没有可用 PostgreSQL 时，明确标记未全量验证。
2. 前端：`npm test`、`npm run build`。
3. 治理：`cmp` 核对协议源与副本逐字节一致；本机有 pwsh 时跑 `scripts/check-repository-governance.ps1`；`git diff --check`。
4. 浏览器（本地栈可用时）：DTU 参数页只剩“全部 DTU”、历史页重试置灰且有提示、固件页上传 `.tar.gz` 的成功与失败反馈、控制测试页 12 位 UID 下发。不可用时标记未验证。
5. 现场：v3 固件 DTU 的注册、状态、回包，以及 OTA 下载和重启后的 REGISTER 确认，列为现场待验，不在本地宣称通过。