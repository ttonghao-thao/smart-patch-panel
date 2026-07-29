# 信息点创建后图标不显示修复

- 日期：2026-07-26
- Issue：未关联
- Pull Request：未关联
- 状态：已完成

## 背景与问题

在【楼栋管理】选择房间并点击底图新增信息点后，接口返回成功且页面提示“信息点已新增并标记”，但重新加载的信息点没有可渲染的地图坐标，导致图标未展示、信息点计数仍为 0。原流程使用通用信息点创建接口，前端只判断 POST 是否成功，没有确认底图归属和坐标已真实落库。

浏览器请求的 `favicon.ico`、`apple-touch-icon.png` 404，以及首页统计接口因首次改密返回的 428，与信息点图标渲染链路无直接关系。

## 最终行为

- 新增 `POST /api/info-points/map-marker`，在同一事务中校验楼层、房间、底图和坐标，创建信息点并显式写入 `map_asset_id`、`x_percent`、`y_percent`。
- 坐标写入数量异常时接口失败并回滚，不再返回“已标记”的假成功。
- 新增楼层地图专用的 `GET /api/info-points/map-markers` 读模型，使用显式 SQL 返回 `mapAssetId/xPercent/yPercent`，不再依赖信息点管理分页接口推导地图标记。
- 前端调用创建接口后重新加载地图标记读模型，仅在目标信息点存在有效坐标时关闭弹窗并提示成功。
- 地图中的信息点使用蓝色定位图标展示，与普通房间和配线间图标明确区分。
- 同一房间内已创建但坐标为空的同 ID 信息点，允许再次点击目标位置并输入原 ID 补齐坐标；其他重复 ID 继续拒绝。

## 反复修改点与原因

没有在前端串联“创建信息点”和“更新坐标”两个独立请求，因为第二步失败会留下无坐标的部分数据。专用后端事务保留现有信息点和位置接口边界，同时保证“保存并标记”是一个原子操作。

## 影响范围

- `backend/src/main/java/com/smartpatch/panel/controller/InfoPointController.java`
- `backend/src/test/java/com/smartpatch/panel/controller/InfoPointControllerTest.java`
- `frontend/src/pages/BuildingWorkbenchPage.vue`
- 楼栋管理功能说明与回归清单

## 数据库与兼容性

不新增表或迁移，继续使用 `info_points.map_asset_id/x_percent/y_percent`。原有 `POST /api/info-points` 和 `PUT /api/info-points/{id}/position` 保持兼容。

## 权限和操作结果

新接口与原创建接口一致，仅 `SUPER_ADMIN` 和 `ADMIN` 可调用。前端仍按角色隐藏写操作，后端独立执行权限校验。

## 自动测试与人工验收

- `mvn -Dtest=InfoPointControllerTest,WebPortalCompatibilityControllerTest test`（14 项通过）
- `npm test -- --run src/utils/buildingWorkbench.test.ts`
- `mvn test`（202 项通过）
- `npm test -- --run`（62 项通过）
- `npx vue-tsc --noEmit`
- `npm run build`
- 待部署后在浏览器验证首次新增、同 ID 无坐标重试、刷新后坐标保持。

## 风险、回滚和后续事项

Nginx 在上传较大户型图时记录 `a client request body is buffered to a temporary file`，表示请求体超过内存缓冲后按配置写入临时文件，并非上传失败。当前 `proxy_request_buffering on` 保持不变，以避免不完整 multipart 请求体直接传给后端。

当前线上 `buildVersion` 为 `local`，无法仅凭版本字段确认前后端来自同一提交。部署时应使用带 `.deployment-commit` 的源码包重新构建前后端，并在完成后核对 `/build-info.json` 与 `/api/health`。
