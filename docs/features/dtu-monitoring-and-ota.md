# DTU 监控与固件升级

## 身份与数据源

DTU 身份固定为 `customer_id + dtu_id`。DTU监控大屏和【系统 > 固件升级】共同读取 `/api/ops-monitor/dtus`，不得创建另一套设备编号或使用前端模拟数据。

## 监控

- 展示注册、心跳、RS-485、配线架在线数、CPU、内存、硬件温度、环境温湿度和 7 天趋势。
- 刷新通过后端下发 `QUERY_DTU_STATUS` 与 `QUERY_ENV_SENSOR`，并展示真实命令号。
- MQTT 历史和状态查询按 `customer_id + dtu_id` 隔离。

## OTA

- 上传包含 `manifest.yml/.yaml` 与 `.bin` 的 ZIP，后端校验文件大小及 MD5/SHA256。
- `firmware_url` 必须是 DTU 可访问且在授权域名范围内的 HTTP/HTTPS 地址，不能使用浏览器 `blob:` URL。
- 支持单台/批量 `OTA_UPGRADE`、强制升级、进度、响应、重启标识和错误码 1021~1025。
- 接口返回已下发不代表升级成功；最终结果由 response/status 以及重启后 register 的新版本闭环确认。

## 权限

固件上传与升级仅 `SUPER_ADMIN/ADMIN` 可执行，前端控制按钮可见性，后端 `@PreAuthorize` 兜底。

## 主要入口

`frontend/src/pages/OpsMonitorPage.vue`、`FirmwareUpgradePage.vue`；后端 `OpsMonitorController`、`NmsDtuPortalController`、MQTT 指令与消息处理服务。

## 相关记录

- [系统资源管理集中交付](../changes/2026-07-23-system-resource-management.md)
- [系统设备与 OTA 回归](../regression/system-device-and-ota.md)
