# 楼栋管理

## 范围

【资源台账 > 楼栋管理】统一维护楼栋、楼层、房间、楼层底图和地图标记。楼层底图仅支持 JPG/JPEG/PNG。

## 核心规则

- 房间类型只能是普通房间或配线间。
- 标记上下文只来自资源树当前选中的房间，不再二次选择房间。
- 一个房间最多有一个房间类型标记，但可以有多个信息点标记。
- 普通房间、配线间和信息点图标均可拖动，坐标按比例持久化。
- 替换或删除底图不得删除楼层、房间、信息点、链路或原坐标。
- 配线间无需关联 DTU 位置；双击配线间标记进入机柜管理。

## 操作

- 创建和维护楼栋、楼层、房间。
- 上传、切换和删除楼层底图。
- 选择房间后标记房间类型或连续新增信息点。
- 拖动标记并保存坐标；双击信息点编辑，双击配线间进入该房间的机柜列表。

## 权限与数据

写操作必须通过前端角色判断和后端管理员权限双重校验。房间标记唯一性、房间类型和坐标范围由后端及数据库约束兜底。

主要入口：`frontend/src/pages/BuildingWorkbenchPage.vue`，后端 `BuildingController`、`FloorController`、`RoomController`、`MapController`、`InfoPointController`。

## 相关记录

- [系统资源管理集中交付](../changes/2026-07-23-system-resource-management.md)
- [楼栋与信息点回归](../regression/building-information-point.md)
