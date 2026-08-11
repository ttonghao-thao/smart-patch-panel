# 修复设备管理楼层字段查询

- 日期：2026-08-11
- 状态：已实施

## 问题

设备管理读模型查询了 floors.code，但当前运行的最终数据库基线中 floors 只定义了 name 和 floor_no。打开设备管理页面时 PostgreSQL 因列不存在返回 500。

## 修复

查询改为返回 floor.floor_no as "floorNo" 和既有的 floor.name as "floorName"；不再引用不存在的楼层编码列。新增服务回归测试，锁定该 SQL 只使用最终 Schema 已定义的楼层字段。

## 验证

- mvn -q -Dtest=DeviceManagementServiceTest test
- 打开设备管理页面，确认 GET /api/devices/management-overview 返回成功。
