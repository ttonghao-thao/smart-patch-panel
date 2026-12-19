# ADR-028：整栋多层 DXF 采用候选复核后发布

## 状态

已接受，2026-08-29。首期格式、调度与复核范围已由 [ADR-035](ADR-035-cad-candidate-lifecycle.md) 替代。下文为原始决定，旧迁移路径仅供追溯。

## 背景

楼栋管理原本只允许在选定楼层后上传 JPG/JPEG/PNG。项目需要接收包含整栋多个楼层、每层多张专业图的 DXF，并识别楼层、房间和信息点。历史通用 GIS/CAD 模块已经随 P2 产品范围收敛删除，不能恢复与当前楼栋资源无关的园区 GIS、光缆或通用 GeoJSON 编辑能力。

## 决定

- 新增【资源台账 > CAD图纸识别】独立入口；楼栋管理只消费已发布成果。
- 上传前必须选择系统中已存在的目标楼栋。首期只支持 ASCII DXF，不支持 DWG、二进制 DXF，也不从图纸自动创建楼栋。
- 转换器是无业务状态的独立进程，只负责递归展开块参照、图框/图签/楼层/专业图识别、SVG 预览和候选提取。Spring Boot 独占认证、任务状态、复核、审计和业务写入。
- 上传和解析只写 `cad_*` 任务及候选表。状态机为 `UPLOADED → PARSING → NEEDS_REVIEW → READY_TO_PUBLISH → PUBLISHING → PUBLISHED`，失败进入 `FAILED`。
- 管理员必须复核楼层的新建/匹配、主户型图、房间的新建/匹配和每个信息点的房间归属。未关联房间、重复楼层号、重复信息点ID或跨楼层匹配会阻止发布。
- 发布使用一个数据库事务创建或关联楼层、房间、版本化 CAD SVG 底图和信息点，并写入来源绑定和操作审计。发布失败不得保留部分业务数据。
- CAD 原始点位ID作为来源证据保留；系统信息点ID按“楼栋编码-楼层编码-类型-原始ID”生成，仍满足全局唯一且只含字母、数字和短横线。
- 已有业务数据和人工拖动坐标不被静默覆盖。CAD 发布新增版本化底图；人工图片上传和替换继续走楼栋管理原接口。
- 登录用户可查看任务和成果；只有 `SUPER_ADMIN/ADMIN` 可上传、复核、重试和发布。前后端同时执行权限控制。
- DXF 上限为 256 MiB；Nginx、Spring multipart 和 CAD 专用校验保持一致，普通图片仍使用原有 20 MiB 业务限制。

## 结果

- 通用 GIS/CAD 历史模块继续保持删除状态，产品只恢复与楼栋资源直接相关的 DXF 识别能力。
- 转换器输出是候选而非现场真值。特别是点位数量异常、房间文字不足或专业图缺失时，必须由管理员修正或跳过。
- 已发布 SVG 可在识别页和楼栋管理页缩放、平移；信息点和房间继续使用现有百分比坐标模型。

## 主要实现

- `cad-converter/app.py`
- `backend/.../service/CadImportService.java`
- `backend/.../service/CadImportWorker.java`
- `backend/.../controller/CadImportController.java`
- `backend/src/main/resources/db/final-schema/V14__building_cad_import.sql`
- `frontend/src/pages/CadImportPage.vue`
- `frontend/src/components/CadDrawingViewer.vue`

## 2026-09-10 复核辅助与层数约束补充

用户确认实施楼层/房间匹配建议、批量分配房间及一键确认符合条件项。匹配与批量规则在后端计算，只读预览展示拟变更与跳过原因，管理员应用到草稿后沿用原版本化复核保存。不同专业图的同名候选不能自动认定同一真实房间，点位不按距离推断归属。

CAD发布取消自动扩大floor_count的行为，与手工楼层数量约束保持一致。容量不足时阻止发布，由管理员明确调整楼栋设置或跳过多余楼层；设置变更带版本、原值校验和审计，正式发布仍是独立事务操作。
