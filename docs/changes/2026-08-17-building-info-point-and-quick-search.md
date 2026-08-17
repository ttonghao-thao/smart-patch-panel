# 楼栋信息点删除、类型扩展与快速查询菜单调整

## 变更

- 楼栋管理的“删除选中标记”同时支持信息点标记；确认后调用 `DELETE /api/info-points/{id}`，删除信息点台账数据并刷新楼层地图、资源树和信息点列表。普通房间、配线间仍调用楼层标记删除接口。
- 信息点类型扩展为：数据 `DATA`、语音 `VOICE`、门禁 `ACCESS_CONTROL`、监控 `SURVEILLANCE`、AP `AP`、打印机 `PRINTER`、其他 `OTHER`。后端对新增/编辑接口执行白名单校验；信息点管理、楼栋地图详情和机柜规划列表统一显示中文名称。
- 信息点 Excel 导出新增 `AccessControl/Surveillance/AP/Printer/Other`，导入兼容稳定编码、英文业务值和中文名称，保留既有 `Data/Voice` 格式。
- 侧栏删除“快速查询”菜单；`/search` 和 `/phase2/search` 历史路由暂保留，便于旧书签直达。

## 验证边界

- 已执行：`mvn -q test`（Backend 全量）、前端 16 个测试文件/121 项、`vue-tsc --noEmit`、生产构建、`git diff --check`。
- 待执行：真实 PostgreSQL/Flyway 数据、管理员/无权限账号浏览器操作、删除后跨页面数据刷新、生产浏览器视觉验收；本次不涉及 MQTT 或现场设备行为。
