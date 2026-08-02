# OTA 协议闭环审计与 manifest 模板

## 为什么修改

固件升级页缺少 `manifest.yml` 模板；原实现虽然按 7.16 下发六个 OTA 参数，但 ZIP 解析、最新任务消息关联和最终成功判定仍不够严格，旧 status/response 可能污染新任务，`ota_status=SUCCESS` 也会在 REGISTER 确认前被显示为已完成。

## 最终行为

- 页面提供可直接下载的 `manifest.yml` 模板，上传和升级写操作仍只允许 `SUPER_ADMIN/ADMIN`。
- ZIP 只接受一个标准 manifest 和一个 BIN，限制解压后大小；严格校验 `force_upgrade`、checksum 算法、十六进制位数和实际校验值。
- `OTA_UPGRADE` 继续通过 `{root}/{customer_id}/dtu/{dtu_id}/control` 下发 `firmware_url`、`firmware_version`、`file_size`、`checksum`、`checksum_type` 和 `force_upgrade`。
- OTA response 校验 `success/error_code` 一致性、0/1021~1025 范围及可选结果字段类型。
- 最新状态按命令号、发布时间和目标版本关联；成功 response 仅保持任务运行，REGISTER 上报目标版本后才将命令标记为成功。
- 页面将 SUCCESS 显示为“写入成功，待重启确认”，并为 1021~1025 和缺失错误码的 FAILED 提供明确提示。

## 影响范围

- Backend 固件包解析、OTA 请求校验、MQTT response 处理、REGISTER 闭环和监控列表查询。
- Frontend 固件升级页面、状态映射、错误提示和模板静态文件。
- OTA 功能说明、回归清单、README 和任务板。

## 验证

- OTA/MQTT 后端定向测试。
- 固件前端工具测试和 TypeScript 检查。
- 后端、前端全量测试、前端生产构建及仓库治理检查。
