# 控制接口测试展示 DTU 响应结果

- 日期：2026-08-07
- Issue：无
- Pull Request：待补充
- 状态：实施完成，待部署验收

## 背景与目标

【系统 > 控制接口测试】在 2026-08-05 落地，但下发成功后页面只展示“指令已发布”（`status: running`）。DTU 的真实 response（`success/failed` 及 `error_code/error_message`）由 `MqttMessageProcessor.handleResponse` 异步写回 `commands` 与 `command_logs`，前端缺少回读通路，运维人员必须去其他页面或日志确认执行结果。本次为该页面补齐 response 结果展示，使最终执行结果直接回到当前页面。

## 最终行为

- 下发成功后，结果区从静态“已发布”升级为状态化结果卡：
  - 顶部状态徽标按 `success`(成功)、`failed`(失败)、`running/pending`(执行中)、`timeout`(等待响应超时) 着色。
  - 保留命令号、MQTT Msg ID、实际 Topic 和发布状态。
  - 新增 DTU 执行结果（`result_message`）、错误码、错误信息、响应时间和完成时间。
  - 新增 `command_logs` 响应时间线，按时间正序展示每条 `status · message · created_at`。
- 响应结果通过轮询获取：下发成功后每 2 秒查询一次命令状态，直到 `success/failed` 终态或超过 60 秒；到达终态或超时后自动停止轮询。
- 提供「查询结果」按钮支持手动刷新，无需等待轮询。
- 切换命令、切换 DTU、重新提交或离开页面时立即停止轮询并清空上一条结果。
- 保留“下发成功不代表 DTU 已执行成功”的提示，与既有回归约束一致。

## 后端改动

- 新增 `GET /api/system/control-interface-test/commands/{commandId}` 只读接口，复用类级 `@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")`。
- `ControlInterfaceTestService.commandStatus(Long)` 读取 `commands` 行与 `command_logs`，返回 `status/resultMessage/errorCode/errorMessage/publishedAt/respondedAt/finishedAt/terminal/logs`。
- 无新 Flyway migration（所需列在 V3、V12 已具备）。

## 前端改动

- 新增 `frontend/src/utils/controlInterface.ts`，导出 `commandStatusBadge(status)` 纯函数。
- `ControlInterfaceTestPage.vue` 新增 `CommandStatus`/`CommandLogEntry` 类型、轮询常量（`POLL_INTERVAL=2000`、`POLL_TIMEOUT=60000`）、`loadCommandStatus`/`startPolling`/`stopPolling`、`onUnmounted(stopPolling)`，并重写结果区 UI。

## 权限与兼容性

- 只读状态接口沿用控制接口测试既有角色与权限注解，未新增写操作，未修改 MQTT 协议、`commands`/`command_logs` 结构和命令发布链路。
- 与固件升级、运维大屏的轮询风格一致，不引入 WebSocket 端点。

## 影响范围

- 前端：`ControlInterfaceTestPage.vue`、新增 `utils/controlInterface.ts` 与单测。
- 后端：`ControlInterfaceTestController`、`ControlInterfaceTestService` 及其测试。
- 文档：任务板、本次变更记录、系统管理功能说明、系统设备与 OTA 回归清单。

## 验证

- `mvn -Dtest=ControlInterfaceTestServiceTest,ControlInterfaceTestControllerTest test`：12 项通过。
- `mvn test`：271 项通过（覆盖终态判断、运行态、未知命令 404 及既有功能）。
- `npm test -- --run`：12 个测试文件、86 项通过（新增 `controlInterface.test.ts` 7 项，覆盖徽标映射、大小写、超时、轮询常量与结果区渲染）。
- `vue-tsc --noEmit`、`npm run build`：通过；保留现有 Rollup PURE 注释和大包体积警告。
- `git diff --check` 通过；无新 Flyway migration。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。

## 风险与部署验收

- 离线 DTU 不会上报 response，页面会在 60 秒后显示“等待响应超时”，命令仍保留在 `commands` 中，可手动查询或到【指令管理】确认。
- 真实 DTU 响应时序、`error_code/error_message` 与协议 7.10 response 字段的最终核对仍需现场验收。
