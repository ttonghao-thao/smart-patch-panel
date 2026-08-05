# 7.10 控制接口测试入口

- 日期：2026-08-05
- Issue：无
- Pull Request：https://github.com/ttonghao-thao/thao/pull/8
- 状态：实施完成，待部署验收

## 背景与目标

协议 7.10 已定义九种下行控制命令，但 Web 门户缺少面向运维人员的统一测试入口。`OTA_UPGRADE` 已有独立固件升级闭环，本次只为其余八种命令提供受控测试能力，并要求 DTU、配线架和端口全部来自现场真实数据。

## 最终行为

- 【系统】新增【控制接口测试】菜单和 `/system/control-interface-test` 页面。
- 支持 `SET_PORT_LED`、`READ_PANEL_STATUS`、`QUERY_JUMPER_STATUS`、`QUERY_ENV_SENSOR`、`SYNC_PORT_MAPPING`、`SYNC_ALL_MAPPING`、`QUERY_DTU_STATUS`、`REBOOT`。
- `OTA_UPGRADE` 不出现在命令列表，继续由【固件升级】处理。
- DTU 来自未归档 `dtu_controllers`；配线架来自所选 DTU 的活动 `dtu_panels`；端口只合并统一 `ports`、`dtu_port_states` 和 `nms_patch_panel_ports` 的真实记录，不生成模拟端口。
- 后端按命令重建规范 target/params，并再次验证 panel_id、port_id 与 DTU 的真实归属，不能通过篡改前端请求绕过。
- 页面预览实际根 Topic 下的控制主题和 Payload；发布后展示真实 commandNo、mqttMsgId、Topic 和运行状态，并提示等待 response/status 确认。
- `REBOOT` 增加二次确认；每次发布结果写入 `commands`、`command_logs` 和 `nms_operation_logs`。

## 权限与兼容性

- 菜单、路由和后端接口只允许 `SUPER_ADMIN/ADMIN/OPERATOR`；前后端分别校验。
- 复用 `NmsCommandDispatchService` 与 `CommandMqttService`，不修改 MQTT 协议、不建立第二套命令发布链路。
- 原【自动化 > 指令管理】、DTU监控刷新、DTU查询接口和固件升级行为保持不变。

## 影响范围

- 前端系统菜单、路由、控制测试页面和系统管理契约测试。
- 后端 `ControlInterfaceTestController`、`ControlInterfaceTestService` 及其测试。
- 系统管理、DTU/OTA、项目核心、决策摘要、README 和回归文档。

## 验证

- `mvn test`：267 项通过，覆盖非 OTA 命令列表、真实 DTU/配线架/端口合并、端口归属拒绝、批量映射规范化、权限和操作审计。
- `npm test`：11 个测试文件、79 项通过，覆盖系统菜单、路由权限、真实数据 API 和页面命令契约。
- `npm run build`、`vue-tsc --noEmit`：通过；仅保留现有 Rollup PURE 注释和大包体积警告。
- 协议源文件与前端帮助副本一致，Flyway V1-V43 版本唯一，`git diff --check` 通过。macOS 无 `pwsh`，仓库治理脚本待 GitHub CI 执行。

## 风险与部署验收

- 无真实 REGISTER DTU、配线架或端口时，下拉列表允许为空，不使用默认或模拟数据补齐。
- MQTT 发布成功只代表 Broker 接受消息；现场验收仍需逐项核对 response/status 上报和 DTU 实际动作，尤其是 LED、映射同步和重启。
