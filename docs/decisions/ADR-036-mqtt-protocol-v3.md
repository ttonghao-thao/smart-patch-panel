# ADR-036 按 MQTT 协议 v3 适配平台

已接受，2026-12-24。部分替代 [ADR-031](ADR-031-confirmed-baseline-domain-and-cad-rules.md) 第 1 条“选择一台或多台 DTU 逐台下发 APPLY_DTU_CONFIG”和第 19 条的 panel_id 身份说明；[ADR-023](ADR-023-dtu-broadcast-config-tenant-scope.md) 的按已注册租户广播继续有效。替代 MQTT-PORT-01 对 `ILLEGAL + 空 UID` 的处理。

## 背景与选择

v3（`docs/线架系统功能需求与MQTT协议设计v3.md`）按 DTU 当前代码整理，是最新规范。原协议源、帮助页副本、后端校验、配置任务、OTA 和核心文档仍按 v2。核对后确认：v3 DTU 的 `cellular` 注册、`error_code=1008`、失败回包 `result={}` 或缺省 `error_code`、`success=true + 1011` 的幂等跳过，以及发在面板状态主题上的 `READ_PANEL_STATUS` 回包，都会被平台拒收或执行失败。v3 还放宽了 address、panel_id 和卡号长度，并改用 `.tar.gz` 应用包。

## 决定

- v3 是唯一 MQTT 协议源。旧文档只保留配线架功能需求与 DTU↔配线架 MODBUS-RTU 协议，原 MQTT 章节位置留一节指向 v3。帮助页副本与 v3 逐字节一致。
- 身份按 v3 放宽：address 1～247；panel_id 可由 DTU 自定义，平台只校验非空、长度不超过 128、不含 `/ + #` 和空白，资产身份仍按 DTU + address；UID 比对取后 12 位硬件卡号，下发和录入接受 12 位或 16 位。
- `ILLEGAL` 按 v3 分两种：带 UID 是非法插入，保留卡号并判已连接；空 UID 是读卡成功的非法拔出，判物理断开并作为可信采样。读数不确定的其它组合仍为未知。告警解除规则不变。
- `READ_PANEL_STATUS` 回包落在面板状态主题、`type=RESPONSE`。平台只把它记为命令证据，端口状态和查询完成仍由其后的 STATUS 采样驱动，避免把周期上报误判成查询结果。
- v3 没有 `APPLY_DTU_CONFIG`。配置下发只保留按租户广播；指定 DTU 下发返回 400，定向重试返回 409。实现、历史任务和表结构保留。
- `BROADCAST_CONFIG` 的 `success=true + error_code=1011` 按 v3 接受为幂等跳过，任务记未知并保留 1011。`mqtt_keepalive`、`modbus_timeout_ms`、`event_debounce_ms` 在 v3 固件上仅保存不生效。
- OTA 固件包直接上传 `.tar.gz`。平台流式落盘并计算 SHA-256，只读取包内 `firmware/firmware.json` 的版本，不解包；不再提供 zip 加 manifest 的打包方式。
- 级联位置维持“较新样本覆盖”。v3 中 REGISTER 的 position 是列表顺序、Panel STATUS 默认等于 address，平台不换算。

## 结果

v2 时代依赖的行为随之失效：指定 DTU 配置与重试、zip 固件包和 manifest 模板、`panel_id` 必须等于 `PANEL_{dtu_id}_{address}`、127 地址上限。没有数据库迁移：V31 起的监控视图不含地址上限，V8 触发器已把 1011 归为未知。

## 验证要求

- 后端全量测试零失败、零错误、零跳过，集成用例下限同步提高；前端测试与构建通过。
- 协议源与帮助页副本逐字节一致。
- v3 固件 DTU 的注册、状态、回包和 OTA 重启后的 REGISTER 确认属于现场验收，不在本地宣称通过。

[变更记录](../changes/2026-12-24-mqtt-v3.md) · [适配方案](../SPP-mqtt-v3-design.md)
