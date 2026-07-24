# 机柜管理

## 当前模型

- 机柜直接归属于配线间，一个配线间可有多个机柜；普通房间不能创建机柜。
- 支持 22U、37U、42U 和合法自定义高度，展示设备数量与已占 U 位。
- 属性包括归属楼栋、楼层、房间、机柜编号、机柜名称和 U 位容量。
- 机柜设备实例只允许引用设备型号主数据中的交换机、配线架或 DTU设备，U 高度只来自型号。

## 操作与可视化

- 双击配线间标记按 `roomId` 进入机柜页；无机柜时直接提供新增，已有机柜时展示列表并保留编辑功能。
- 点击空 U 位新增设备，双击已有设备编辑；后端校验越界和 U 位冲突。
- 交换机和配线架端口展示状态，端口热区与设备图片使用同一比例坐标。
- 链路线根据当前 DOM 中心点重算，缩放、滚动或模式切换后保持对齐。

## 权限与数据

写按钮需要管理员角色，后端再次校验；房间类型、设备类型、U 高度和占位冲突不能只依赖前端。

主要入口：`frontend/src/pages/RackPage.vue`、`frontend/src/components/rack`，后端 `RackController`、`DevicePlacementService`、`RackTopologyController`。

## 相关记录

- [系统资源管理集中交付](../changes/2026-07-23-system-resource-management.md)
- [机柜与端口链路回归](../regression/rack-and-port-link.md)
