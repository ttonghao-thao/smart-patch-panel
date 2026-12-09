# ADR-011：全新环境使用最终数据库基线

> 2026-12-09 版本定位。本 ADR 中的空库重建和旧库升级限制指当时切换到合并 V1 的操作。现行最终迁移链在 V1 后追加增量版本。 [当前基线](../DECISIONS.md) · [部署与升级](../DEPLOYMENT.md)


## 状态

部分被[ADR-033](ADR-033-reset-to-single-final-schema.md)替代，2026-09-12。空库基线、历史链隔离和不支持旧库升级仍有效；“当前V1不含演进语句”及V2～V17运行链已失效。

## 背景

项目将部署到全新的零数据环境，不存在需要保留的历史数据库。原有 V1～V44 脚本记录了过去多个版本的结构演进、兼容修复和定向清理；每次新环境启动执行整条链会增加部署时间、理解成本和执行风险，也会把已废弃的历史迁移策略带入新交付。

## 备选方案

1. 保持 V1～V44 按顺序执行。
2. 通过一次临时升级生成 Schema dump，并以手工维护的 SQL 替换迁移链。
3. 按现有最终约束重写一个受版本控制、由 Flyway 直接执行的最终 Schema 基线，并将历史链隔离为参考。

## 决定

采用方案 3。

- Spring Flyway 只扫描 `classpath:db/final-schema`；V1 直接创建当前全部表、约束、索引、触发器和视图。
- 运行基线为 `V1__final_schema.sql`，不包含 `ALTER TABLE`、`UPDATE` 或 `DELETE` 等历史演进语句。
- 不提供旧库升级或数据迁移；已有数据库不得直接切换到该基线，应使用新的空 PostgreSQL 数据库。
- 基线不创建任何业务资产。仅保留系统运行必需的邮件配置、角色权限和设备型号模板；管理员和默认 MQTT 配置仍分别在运行期由环境变量创建/同步。
- `db/migration/` 的 V1～V44 保留为历史实现参考，不参与运行。V1 对外发布后不可修改；后续结构变化只在 `db/final-schema/` 追加递增 Flyway 版本。

## 结果

新部署可从当前正确结构直接建库，同时保持关键运行初始化行为和无默认业务资产约束。代价是项目不再支持用同一构件升级已有数据库；该限制与本次零数据部署范围一致。

## 相关变更

- `backend/src/main/resources/application.yml`
- `backend/src/main/resources/db/final-schema/V1__final_schema.sql`
- `docs/changes/2026-08-09-final-database-schema-baseline.md`
