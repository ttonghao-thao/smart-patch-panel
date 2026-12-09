# ADR-033：项目重新开局并合并为单一最终Schema

> 2026-12-09 版本定位。本 ADR 中的空库重建和旧库升级限制指当时切换到合并 V1 的操作。现行最终迁移链在 V1 后追加增量版本。 [当前基线](../DECISIONS.md) · [部署与升级](../DEPLOYMENT.md)


## 状态

已接受，2026-09-12。替代ADR-011中“当前V1不含演进语句”及后续V2～V17作为运行迁移的部分；空库基线、历史链隔离和不支持旧库升级仍有效。

## 背景

当前项目将重新构建和部署，不存在需要升级或保留的运行数据库。运行目录在ADR-011建立V1后又积累V2～V17；继续保留17个版本会让新环境重复表达已确认的同一最终状态。

## 决定

- `backend/src/main/resources/db/final-schema`当前只保留`V1__final_schema.sql`。
- 原V1～V17按原执行顺序折叠进单一V1，保持表、约束、清理、系统配置和设备型号初始化逻辑不变；折叠段保留来源注释以便审计。
- 该基线只用于空PostgreSQL。项目不提供从旧Flyway历史或旧业务数据升级到新V1的路径。
- 本次V1随代码推送后视为已发布。后续Schema变化从V2起追加，不再重写V1。
- 历史`db/migration`继续只作取证，不参与运行。

## 结果

新部署只有一个运行迁移入口，版本检查和建库路径更简单。单一V1仍包含为保持原执行语义而折叠的部分`ALTER/DROP/UPDATE`段；它是空库执行脚本，不应被误用为旧库升级脚本。

## 相关变更

- `backend/src/main/resources/db/final-schema/V1__final_schema.sql`
- `backend/src/test/java/com/smartpatch/panel/config/FinalSchemaBaselineTest.java`
- `docs/changes/2026-09-12-optimization-and-schema-reset.md`
