# 信息点管理

## 当前模型

信息点以全局唯一的“信息点ID”为业务标识，只允许英文字母、数字和短横线。系统不存在“信息点名称”属性，主机名称是独立可选资料。

每个信息点必须关联既有楼栋、楼层和房间；房间类型由房间数据确定。IP、MAC、主机名称、部门、联系人、电话、类型和重要程度允许为空。

## 创建方式

1. 信息点管理页面新增：信息点ID必填，楼栋/楼层/房间必选。
2. 模板导入：支持 `.xlsx/.xls`，逐行校验位置信息。
3. 楼栋地图标记：选中资源树房间后，只输入信息点ID即可落点，同一房间可连续创建多个信息点。

## 查询与编辑

- 列表组合展示楼栋名称、楼层名称、楼层号、房间名称、房间号和房间类型。
- 楼层地图与底部图例中的信息点统一使用蓝色定位图标，鼠标悬停地图标记显示基本信息。
- 双击标记打开编辑弹窗；上部仅根据静态链路展示交换机—配线架—信息点。没有静态链路时只显示通用设备标识，不推测 ID 或端口。

## 主要入口

前端 `InfoPointManagePage.vue`、`BuildingWorkbenchPage.vue`；后端 `InfoPointController`、`TemplateExcelImportService`。

## 相关记录

- [设备型号与机柜设备实例边界](../changes/2026-08-02-device-model-rack-instance-port-alignment.md)
- [系统资源管理集中交付](../changes/2026-07-23-system-resource-management.md)
- [楼栋与信息点回归](../regression/building-information-point.md)
