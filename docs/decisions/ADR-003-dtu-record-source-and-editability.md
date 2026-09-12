# ADR-003：DTU 来源与可编辑性

> 本决定的 DTU 手工创建与 `CUSTOM/DISCOVERED` 生命周期结论已由 [ADR-010](ADR-010-mqtt-managed-device-assets.md) 替代；历史背景保留。

- 状态：Superseded（部分）；DTU手工来源与生命周期由ADR-010替代
- 日期：2026-07-31

## 背景

【DTU监控大屏】既需要维护人工创建的 DTU 台账，也会接收协议 7.14 发现广播触发的 DTU `REGISTER`。两类数据进入同一张 `dtu_controllers` 表，但生命周期不同：人工台账需要维护，现场发现结果应保持设备上报事实，不能由 Web 随意改写或删除。

## 决定

`dtu_controllers.record_source` 固定使用以下值：

1. `CUSTOM`：Web/API 主动创建以及迁移前已有的 DTU，可在【DTU监控大屏】新增、更新和删除。
2. `DISCOVERED`：`REGISTER.payload.discovery_request_id` 非空，表示该注册由 7.14 发现广播触发；保存 `discovery_request_id` 和首次 `discovered_at`，禁止通过 DTU 台账更新、删除接口修改。

来源升级是单向的：同一 `customer_id + dtu_id` 一旦收到带 `discovery_request_id` 的注册，即保持 `DISCOVERED`；后续普通注册不能把它恢复为 `CUSTOM`。前端负责禁用入口和解释来源，后端以 `409 Conflict` 强制保护，避免绕过页面。

监控刷新、状态查询和控制指令不属于台账编辑，发现同步 DTU 仍可正常参与运维。

## 结果

系统可在一个统一 DTU 身份源中同时支持人工台账和现场发现，且不需要复制设备表。代价是自定义 DTU 一旦以 7.14 发现响应完成注册，就转为设备同步事实，之后不能再通过台账 CRUD 修改或删除。
