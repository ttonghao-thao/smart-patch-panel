# 7.15 DTU 批量配置广播页面对齐

- 日期：2026-08-13
- 状态：已完成

## 背景

系统配置页面包含不属于 7.15 的单台 DTU 验证步骤、可空文本租户输入和过窄的 MQTT 操作列，页面说明也容易把发布与设备应用混为一谈。

## 最终行为

- 页面标题改为“7.15 DTU 批量配置广播（下行/上行）”，删除单台验证和说明文案，直接发布广播配置。
- “目标 customer_id”改为必选“租户ID”下拉，选项来自 DTU REGISTER 上报身份（REGISTER 主题中的 `customer_id`，入库为 `dtu_controllers.customer_id`）且仅保留未归档 MQTT DTU 的非空值；后端拒绝空值及未注册租户。
- `force_apply` 在页面可配置，广播状态继续展示每台 DTU 的 7.11 response 结果。
- MQTT 配置表的测试、编辑、删除固定在同一行，操作列宽度调整为 300px。

## 影响范围

- 前端：`SystemConfigPage.vue`、`CrudPage.vue`、全局操作列样式和 MQTT 资源配置。
- 后端：7.15 广播 Controller/Service、租户选项查询、单台验证接口移除及测试。
- 文档：协议源/发布副本、系统功能、回归清单、API 清单、ADR 和任务板。

## 验证边界

自动化测试覆盖后端广播逻辑和前端类型/构建；真实 MQTT Broker、DTU response、部署数据库数据和浏览器视觉验收需在部署环境执行。
