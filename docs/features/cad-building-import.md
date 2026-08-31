# 楼栋 CAD 图纸识别

## 范围

【资源台账 > CAD图纸识别】用于把一个包含整栋多层、每层一张或多张专业图的 ASCII DXF 转换为楼栋资源候选。当前不支持 DWG、二进制 DXF、园区 GIS、光缆或任意 GeoJSON 导入。

## 操作流程

1. 管理员选择系统中已经存在的目标楼栋并上传 DXF，单文件最大 256 MiB。
2. 后端保存原文件和 SHA-256，异步转换器递归展开块参照，识别图层、图框、楼层标题、专业图、房间文字和信息点文字，生成每张图的 SVG 预览。
3. 页面按楼层展示弱电/综合布线和监控/门禁专业图，可缩放、平移查看。
4. 管理员复核每个楼层的新建/关联/跳过、楼层号、主户型图、房间和信息点所属房间。
5. 所有阻断项解决后，任务进入“待发布”。管理员确认后一次发布到楼栋资源台账。

## 识别与发布规则

- 上传和解析不创建任何楼层、房间、底图或信息点。
- 楼层号重复、关联对象不属于目标楼栋/楼层、信息点未关联房间、信息点ID重复时不能发布。
- 主户型图优先选择弱电/综合布线图；监控/门禁图用于补充监控和门禁点位候选。
- CAD 原始点位ID允许在不同楼层重复。系统生成带楼栋、楼层和类型前缀的全局信息点ID，并把原始ID保留在备注及来源绑定中。
- 发布是一个数据库事务；失败全部回滚。已有房间、信息点及人工坐标不会被静默覆盖或删除。
- CAD 底图以 `CAD_SVG` 版本写入 `map_assets`。楼栋管理可直接选择带 `[CAD]` 标识的底图并缩放查看，现有百分比标记继续适用。

## 权限

- 已登录用户可查看任务、候选和预览。
- `SUPER_ADMIN/ADMIN` 可上传、重新解析、保存复核和发布。
- 前端隐藏无权限按钮，后端写接口使用 `@PreAuthorize` 再次校验，并把上传、复核和发布写入操作审计。

## 主要入口

- 前端：`CadImportPage.vue`、`CadDrawingViewer.vue`、`BuildingWorkbenchPage.vue`
- 后端：`CadImportController`、`CadImportService`、`CadImportWorker`
- 转换器：`cad-converter/app.py`
- 数据库：`V14__building_cad_import.sql`

## 相关记录

- [ADR-028](../decisions/ADR-028-building-multi-floor-dxf-review-publish.md)
- [整栋多层 DXF 识别交付](../changes/2026-08-29-building-multi-floor-dxf-import.md)
- [CAD 图纸识别回归](../regression/cad-building-import.md)
