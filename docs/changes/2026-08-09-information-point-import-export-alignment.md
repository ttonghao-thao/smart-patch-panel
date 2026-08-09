# 信息点导入导出 15 列对齐

- 日期：2026-08-09
- Issue：未关联
- Pull Request：未关联
- 状态：已完成

## 背景与问题

【信息点管理】已经分别提供“模板”“导入”和“导出”，但模板与导入使用专用 Excel 服务，导出却复用通用数据库 CSV：导出的 21 个内部字段、英文表头和 CSV 格式均无法直接进入严格校验 15 列模板的导入流程。空台账时原导出还不会生成表头。

用户确认以最新附件的 15 列模板为唯一字段基线，要求模板、导出和导入完全对齐。

## 最终行为

- 15 列字段固定为：楼栋名称、楼层名称、楼层号、房间名称、房间号、房间类型、信息点ID、信息点IP、信息点MAC、信息点主机名称、部门、联系人、电话、类型、重要程度。
- “模板”继续下载 Sheet“信息点”的空 XLSX；“导出”保持 `/api/exports/info-points` 路径，但改为下载同一 Sheet 和表头的 `info-points-export.xlsx`。
- 导出直接关联楼栋、楼层、房间和信息点资料表，不再暴露数据库 ID、地图坐标、状态、备注和时间戳等模板外字段。
- 房间类型由 `NORMAL/WIRING` 转为“普通房间/配线间”，类型由 `DATA/VOICE` 转为 `Data/Voice`，重要程度由 `NORMAL/IMPORTANT` 转为 `Common/Important`。
- 空信息点台账仍导出完整表头；有数据时导出文件可原样提交现有导入预校验。

## 反复修改点与原因

没有新增第二套导出字段常量。模板、导出和导入共同使用 `TemplateExcelImportService.INFO_POINT_HEADERS`，避免后续一侧增删列后再次漂移。

保留 `/api/exports/info-points` 既有 URL，只将该模块的响应从 CSV 调整为 XLSX，页面与既有入口无需新增路由。

## 影响范围

- `backend/src/main/java/com/smartpatch/panel/service/TemplateExcelImportService.java`
- `backend/src/main/java/com/smartpatch/panel/controller/ImportExportController.java`
- `frontend/src/pages/InfoPointManagePage.vue`
- 对应后端、前端测试及信息点功能文档、回归清单、任务板

## 数据库与兼容性

不修改数据库结构，不新增 Flyway migration。通用 `/api/exports/{module}` 中除 `info-points` 外的其他模块仍保持 CSV；信息点导出的文件格式从 CSV 变为 XLSX。

模板不包含地图坐标、状态和备注，因此导出后重新导入只覆盖 15 列所代表的业务资料，不改变模板边界。

## 权限和操作结果

没有新增菜单或按钮。“模板”和“导出”仍为只读操作；“导入”继续只对 `SUPER_ADMIN/ADMIN` 显示并由后端 `PreAuthorize` 校验。导出成功继续写入 `export_jobs`，文件名记录为 `info-points-export.xlsx`。

## 自动测试与人工验收

- `mvn -Dtest=TemplateExcelImportServiceTest,ImportExportControllerTest test`：8 项通过。
- `npm test -- --run src/utils/buildingWorkbench.test.ts`：8 项通过。
- `mvn test`：283 项通过。
- `npm test -- --run`：12 个测试文件、96 项通过。
- `npx vue-tsc --noEmit`、`npm run build`、`git diff --check` 通过；构建仅保留既有 Rollup PURE 注释和大包体积警告。
- 已覆盖 15 列表头顺序、空台账表头、普通房间/配线间和类型/重要程度值转换、XLSX 响应头及导出文件重新进入导入预校验。

部署后仍需在浏览器使用真实信息点数据分别点击“模板”“导出”“导入”，核对下载文件名和导入预览。

## 风险、回滚和后续事项

若历史数据库存在不支持的房间类型、信息点类型或重要程度编码，导出会明确失败以避免生成无法重新导入的错误文件；应先修正异常主数据。回滚时可恢复信息点 CSV 分支和前端 `.csv` 文件名，不涉及数据库回滚。
