# 端口管理初始化 SQL 修复

## 问题

进入【资源台账 > 端口管理】会立即请求筛选选项。机柜选项查询使用 `SELECT DISTINCT`，但按未包含在选择列中的 `rack.display_order` 排序，PostgreSQL 返回 `for SELECT DISTINCT, ORDER BY expressions must appear in select list`，导致页面初始化 500。

## 修复

机柜选项查询改为按返回字段及 `rack.display_order` 分组后排序。接口仍只返回原有机柜字段，同一机柜的多个设备和端口仍聚合为一条，排序继续使用房间、显示顺序和机柜 ID。

## 验证

`PortOverviewServiceTest` 增加机柜选项 SQL 回归，明确要求 PostgreSQL 兼容的 `GROUP BY` 和既有排序，并禁止恢复原错误的 `SELECT DISTINCT rack.id` 结构。
