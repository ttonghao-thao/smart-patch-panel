# 机柜设备移除与配线架控制 DTU 选择

- 日期：2026-08-16
- Issue：无
- Pull Request：无
- 状态：已实施

## 背景与问题

机柜详情的删除按钮调用设备资产删除接口，交换机会被真正删除，DTU/配线架又会被 MQTT 资产规则拒绝。配线架上架表单也没有在多 DTU 环境中明确选择控制 DTU 的入口。

## 最终行为

- 交换机、DTU、配线架在机柜页面统一显示“从机柜移除”。操作清空机柜/U位并清理本机柜规划链路，保留 `devices`、`ports`、MQTT 身份和 DTU/配线架资产；移除后可再次上架到本机柜或其他机柜。
- 删除机柜时先卸载设备，不再删除机柜内设备资产和端口。
- 配线架上架/编辑新增控制 DTU 下拉框。候选来自所有真实未归档 MQTT DTU，当前机柜已上架的 DTU 排在前面并作为默认优先项。
- 后端校验 DTU 的真实资产、未归档状态、MQTT 来源和租户一致性，并同步 `dtu_panels`、`nms_patch_panels` 的控制关系。

## 影响范围

- 前端：`frontend/src/pages/RackPage.vue`、机柜工作台回归测试。
- 后端：`DeviceController`、`Device` 瞬态上架字段、`RackController`、`RackVisualizationService`。
- 数据库：不新增表或迁移，复用现有 `devices.rack_id/start_u`、`dtu_panels` 和 NMS 关系字段。

## 权限和操作结果

机柜位置变更、配线架 DTU 绑定和机柜删除继续要求 `SUPER_ADMIN/ADMIN`；查询 DTU 候选要求登录。设备管理的 `DELETE /api/devices/{id}` 语义不变，仅允许真正删除手工交换机。

## 验证与剩余风险

- 已执行后端 `DeviceControllerTest`、`RackControllerTest`，前端机柜工作台测试、`vue-tsc` 和生产构建。
- 尚未执行真实 PostgreSQL/Flyway、浏览器登录操作、MQTT 多 DTU REGISTER/状态重连和现场机柜验收。真实 MQTT 上报可能根据现场事实重新确认配线架归属。
