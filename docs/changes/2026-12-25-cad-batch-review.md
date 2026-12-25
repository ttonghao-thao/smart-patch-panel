# CAD-10 复核批量操作与分级确认

- 日期：2026-12-25
- Issue：无
- Pull Request：无。交付分支 `fix/spp-v3`，由 `feat/cad-batch-review` 快进合入；开发基于 `fix/spp-v3` @ `f4dfd46`
- 状态：本地验证完成，已推送，CI 由用户离线确认，实图待验
- 决定：[ADR-037](../decisions/ADR-037-cad-batch-review-and-tiered-confirmation.md)

## 背景与问题

运维人员不是 CAD 专业人员。按“减少逐项操作、提高可自动处理的比例”核对复核页现状：

| 现状 | 后果 |
|---|---|
| 候选只能逐行删除，信息点只能逐个勾选 | 清理几十个误识别候选需要逐行确认 |
| 一键确认只接受识别置信度最高档 | 置信度偏低的图纸几乎全部落回人工逐项处理 |
| 人工处理项只有一段文字原因 | 同类疑点（说明文字、墙体碎片）无法成组处理 |
| 批量分配点位要先逐个找到 | 房间内点位多时操作量大 |
| 图层名写法不在词典内时不分类；同层专业图控制点不同时配准失败 | 有效图层和图纸被丢弃，需要人工重识别或三点配准 |

没有独立标注集无法计算准确率（见 [CAD-03](../TASK_BOARD.md#cad)），本次不报告准确率变化。

## 最终行为

- CAD-10-01 批量删除。`POST /api/cad/imports/{id}/candidates/batch-delete/preview` 只读预览，`batch-delete` 在一个事务内执行。两者与单项删除共用依赖规则，阻断项保留并返回原因；只递增一次复核版本并写一条审计。单项删除改用同一套规则，候选项缺失或被阻断时返回 409，不会留下候选。
- CAD-10-02 不采用与恢复。前端把所选候选设为跳过并取消确认，经既有 `review` 保存，可恢复为待复核的新建候选。保存前不隐藏该行。不采用房间时可以连同房内点位。
- CAD-10-03 分级确认。`/assistance` 的 `changes` 每项增加 `tier`（`HIGH`、`SUGGESTED`），`skipped` 每项增加稳定原因码 `code`，响应增加 `suggested`。建议确认只覆盖符号与编号证据齐全的低置信度候选，接受时须勾选抽查说明。文字类、编号冲突、缺编号证据和缺房间边界继续人工处理。
- CAD-10-04 复核页批量操作。两张候选表支持多选、全选当前筛选、按原因成组选中，清单项可定位并在图上高亮。“分配房内点位”按主图坐标下房间边界的包含关系选点，排除孔洞，边界上的点不算在内，再经批量分配预览确认。对话框拆为 `CadBatchDeleteDialog.vue` 和 `CadAssistanceDialog.vue`，几何判断在 `utils/cadReview.ts`。
- CAD-10-05 转换器。图层名同义词补充“房间名、房名”“轴线”“线槽、TRAY”“WLAN”“电话、语音、VOICE、TEL”“RJ45”。同层专业图的图框偏移加入配准候选，须通过与既有方案相同的建筑控制点数量、覆盖率和残差校验；内容不一致时仍报告 `REGISTRATION_UNCERTAIN`。

契约见[现行接口](../INTERFACES.md#cad)，操作步骤见[使用帮助](../../frontend/public/docs/cad-recognition-guide.md)。

## 反复修改点与原因

- 浏览器回归的既有用例“未保存修改阻止删除”暴露：取消“纳入发布”后，该行按草稿被立即隐藏。改为按已保存的结果判断，保存后才隐藏。
- PostgreSQL 用例两次修正期望：受影响点位数只统计可删房间的依赖；执行响应包含全部阻断项。执行响应的 `reviewVersion` 曾返回旧值，已改为返回删除后的版本。
- 本机开启系统 SOCKS 代理后 JDBC 无法连接回环地址，106 项集成用例报 `UnknownHostException`。用探针定位到 pgjdbc 与 JDK 17 对未解析地址的处理，本地运行补回环代理例外后全量通过，见 [LESSONS_LEARNED](../LESSONS_LEARNED.md)。未改动项目配置。

## 影响范围

后端为 `CadImportService`、`CadCandidateRemoval`（新增）、`CadPlanPublication`、`CadReviewAssistance`、`CadImportController` 和 `CadCandidateDeletion`（新增）。前端为 `CadImportPage`、两个新对话框、`CadDrawingViewer` 的高亮、`utils/cadReview.ts`、类型和 `cad-floor-review.pw.ts`。转换器为 `sheets.py`、`registration.py` 和 `test_app.py`。无无关重构。

## 数据库与兼容性

无迁移，沿用 V35。无 MQTT 或协议变化。`/assistance` 只增加字段，新增两个批量删除接口。前后端需一同发布：新前端配旧后端时批量删除会提示失败，清单没有分级和原因分组。

## 权限和操作结果

新接口限 ADMIN、SUPER_ADMIN，限 NEEDS_REVIEW、READY_TO_PUBLISH，与单项删除一致。审计动作为 `CAD_CANDIDATE_DELETE`，批量记录 kind=BATCH、删除清单、阻断项、复核版本和受影响数量。不采用与恢复经既有 `review` 保存，不新增审计动作。

## 自动测试与人工验收

- 后端：`mvn -B clean test`，Surefire 127 个测试类、740 项，失败、错误、跳过均为零；`check-backend-tests.py --minimum 740` 通过。新增 6 项：分级确认 4 项（`CadReviewAssistanceTest`），控制器权限与转发 1 项（`CadImportControllerTest`），真实 PostgreSQL 上的批量删除预览与事务执行 1 项（`CadUploadPostgresTest`，下限由 2 提高到 3）。基线由 734 提高到 740。
- 前端：图标检查、vitest 189 项（31 个文件，新增 `cadReview.test.ts` 4 项）、`vue-tsc` 和生产构建通过。Playwright `cad-floor-review.pw.ts` 在 1920×1080、1440×900、1366×768 共 33 项通过，新增 5 项：批量删除预览与执行、不采用后隐藏与恢复、不采用房间连带点位、分级确认与按原因选中、按房间边界分配点位。浏览器用例使用隔离 API 夹具，未连接真实后端。
- 转换器：35 项通过，新增 3 项：同义词分类、按图框偏移配准、内容不一致时拒绝。
- 环境：JDK 17.0.21、Node 24、PostgreSQL 16.9 临时实例，SPP、RFID、CAD 各用独立测试库，转换器使用锁定依赖的 Python 3.12。未运行其余浏览器用例。

## 风险、回滚和后续事项

- 未在真实图纸上验证图层同义词的命中、图框偏移配准的实际效果和“建议确认”的占比。部署后按[回归清单](../regression/cad-building-import.md#2026-12-25-批量复核回归)核对。
- 建议确认减少的是点击次数，不代表系统验证了现场位置。准确率仍待 CAD-03 的独立标注集。
- 同层专业图内容差异较大时，图框偏移候选被控制点校验拒绝，结果与改动前一致。
- 回退代码不恢复已删除的候选，同 CAD-09。不采用是跳过动作，回退后仍显示为跳过。
- 未实施：忽略清单及图层模板自学习、同编号聚合、向导式待办、符号学习闭环、编号配对、OCR。取舍见 ADR-037。
- 目标云端未部署。CI 工作流只在推送 `main`、`fix/cad-recognition-audit` 或对 `main` 的 PR 时触发，推送 `fix/spp-v3` 同样不触发，需对 `main` 开 PR 后由用户离线确认。
