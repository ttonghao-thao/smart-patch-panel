# DTU 监控趋势窗口导航与 7.4 心跳更新

- 日期：2026-08-07
- Issue：无
- Pull Request：待补充
- 状态：实施完成，待部署验收

## 背景与目标

DTU监控大屏的指标趋势此前只展示"最近 N 时段"，无法前后滚动查看历史窗口；主页面的"最后心跳"只在 DTU 上报在线时才更新，离线状态上报不刷新心跳。本次：

1. 为 1 小时/24 小时趋势补齐时间窗口的前后滚动（7 天不支持滚动），左滚不超过 7 天前。
2. "最后心跳"改为依据 7.4 DTU 状态/心跳（上行）：只要平台收到 DTU 真实上报即算一次心跳并刷新，不依赖 online/offline 等参数。

## 最终行为

### 趋势窗口导航

- 1 小时（分钟桶）每步后退/前进 30 分钟；24 小时（小时桶）每步 24 小时；7 天（小时桶）不支持滚动，仅显示"最近 7 天 · 小时桶"。
- 左滚不得早于 7 天前（数据库仅保留 7 天），右端不得晚于"现在"；前进到最新时禁用 ▶ 并移除"回到最新"。
- 导航控件（◀ 窗口标签 ▶ 回到最新）与 1h/24h/7d 切换器同处趋势标题行（布局 A）。
- 回看历史期间暂停趋势 60 秒自动轮询（快照 5 秒轮询继续）；切换 DTU/范围或点击"回到最新"恢复轮询。

### 最后心跳

- 7.4 `dtu/{dtu_id}/status` 即心跳通道：凡由 DTU 真实上报（信封携带 `timestamp`）均刷新 `heartbeat_time`，无论 online/offline/weak，不解析 payload 业务参数。
- 仅 Broker 代发的 LWT（`{online:false, reason:CONNECTION_LOST}`，无 `timestamp`）不刷新心跳——它是连接丢失通知，不是 DTU 心跳。

## 后端改动

- `OpsMonitorController.trend(...)` 新增可选 `end`（epoch millis）参数；`RangeSpec.of(range, end)` 支持将窗口锚定到指定结束时刻，过滤改为 `[lowerBound, end)` 闭开区间；`end` 缺省时维持原 `now()` 行为（完全向后兼容）。
- `MqttMessageProcessor.handleDtuStatus(...)` 的 `heartbeat_time` 判定从 `online` 改为 `envelope.timestamp() != null`（真实上报即刷新），与 metric 入库判据一致。
- 无新 Flyway migration（所需列在 V3/V12/V42 已具备）。

## 前端改动

- `frontend/src/utils/opsMonitor.ts` 新增 `stepMillis`、`alignEnd`、`clampEndForBackward`、`stepBackward`、`stepForward`、`formatWindowLabel` 纯函数及单测。
- `OpsMonitorPage.vue` 新增 `trendEnd` 状态、`trendStepBack/trendStepForward/trendBackToLatest`、回看时暂停趋势轮询、导航控件 UI 与样式。

## 权限与兼容性

- 趋势接口与心跳处理沿用既有角色与权限注解，未新增写操作，未修改 MQTT 协议和数据库结构。
- `end` 参数可选且缺省回退 `now()`，不破坏既有调用方。

## 影响范围

- 前端：`OpsMonitorPage.vue`、`utils/opsMonitor.ts` 与单测。
- 后端：`OpsMonitorController`、`MqttMessageProcessor` 及其测试。
- 文档：任务板、本次变更记录、DTU 监控功能说明、系统设备与 OTA 回归清单。

## 验证

- `mvn -Dtest=MqttMessageProcessorTest,OpsMonitorControllerTest test`：30 项通过（新增真实离线状态刷新心跳、trend `end` 参数三档、左边界等用例）。
- `mvn test`：275 项通过。
- `npm test -- --run`：12 个测试文件、92 项通过（新增趋势导航工具函数 6 项）。
- `vue-tsc --noEmit`、`npm run build`：通过；保留现有 Rollup PURE 注释和大包体积警告。
- `git diff --check` 通过；无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。

## 风险与部署验收

- 趋势历史窗口依赖数据库近 7 天数据，更早时段查询会返回空桶（`generate_series + left join` 既有机制）。
- 7.4 心跳现场时序、离线 DTU 的心跳表现需结合真实设备验收；LWT 与超时扫描（180 秒）仍会将 DTU 标记为离线。
