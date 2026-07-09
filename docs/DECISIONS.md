# Decisions

## Current Decisions Summary

- 核心功能和 MQTT 协议约束以 `docs/线架系统功能需求与MQTT协议设计.md` 为准。
- 综合运维大屏中的设备标识为 MQTT Topic 和信封中的 `dtu_id`，对应数据库 `dtu_controllers.code`；系统不存在 SN 码作为该页面设备标识。
- DTU 环境温度和湿度继续存储在 `dtu_env_readings`。
- DTU 状态报文中的 CPU、内存和硬件温度存储在 `dtu_status_metric_readings`，与环境传感器数据分表保存，避免硬件温度和环境温度语义混淆。
- DTU 状态指标和环境传感器历史数据只保留最近 7 天，由定时老化任务清理。
- 综合运维大屏的刷新动作通过后端发布 `QUERY_DTU_STATUS` 和 `QUERY_ENV_SENSOR`，下发 Topic 为 `线架系统/{customer_id}/dtu/{dtu_id}/control`。
- DTU 固件升级包由后端解析 ZIP 并校验 checksum，固件 `.bin` 存储为 `/uploads/firmware/*.bin` 形式的 HTTP/HTTPS 可下载地址；前端不能把浏览器临时 `blob:` 地址作为 `OTA_UPGRADE.firmware_url` 下发给 DTU。
