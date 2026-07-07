# Task Board

## Done

- 2026-07-07: 新增【系统 > 综合运维大屏】菜单和页面。
- 2026-07-07: 综合运维大屏支持选择 DTU，设备标识统一显示 `DTU ID`，不使用 SN 码。
- 2026-07-07: 大屏展示 DTU 注册信息、心跳状态、RS-485 状态、配线架在线/离线数量、CPU、内存、硬件温度、环境温度、环境湿度。
- 2026-07-07: 新增大屏刷新接口，下发 `QUERY_DTU_STATUS` 和 `QUERY_ENV_SENSOR` 到 `线架系统/{customer_id}/dtu/{dtu_id}/control`。
- 2026-07-07: 新增 DTU 硬件状态指标历史表，DTU 状态报文中的 CPU、内存和硬件温度会写入历史记录。
- 2026-07-07: 增加 DTU 状态指标和环境传感器记录的 7 天自动老化任务。
- 2026-07-07: 增加后端和前端测试覆盖综合运维大屏接口、指标入库、菜单路由和 DTU ID 显示约束。
- 2026-07-07: 修复综合运维大屏趋势接口 SQL 拼接缺少空格导致 PostgreSQL `selectdate_trunc` 语法错误的问题，并增加回归测试。

## Verified

- `mvn test`
- `npm test`
- `npm run build`
- `mvn -Dtest=OpsMonitorControllerTest test`
