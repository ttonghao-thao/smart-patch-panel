# 端口管理层级设备导航

## 背景

端口管理原设备导航仅使用“全部/配线架/交换机”页签和扁平设备列表。设备量增加后，用户需要记住设备ID再搜索，无法直接按照现场归属或安装位置逐层查找。

## 变更

- 配线架导航按真实活动 `dtu_panels → dtu_controllers` 归属分组，组名显示 `dtu_id · customer_id`；无有效 DTU 绑定的设备进入独立兜底组。
- 交换机导航固定按 `devices.rack_id` 对应机柜分组，不提供“按规划关联 DTU”导航模式；未上架设备进入独立兜底组。
- “全部”页签先按配线架/交换机分层，再进入各自的 DTU/机柜分组；类型节点和分组节点均可折叠，当前设备祖先默认展开。
- 搜索覆盖设备、型号、位置、配线架 DTU 归属和交换机规划关联 DTU，搜索期间自动展开所有命中路径，清空后保留之前的折叠状态。
- 交换机叶子展示“规划关联：dtu_xxx”辅助摘要。Backend 对当前导航中的交换机执行一次批量聚合，只读取有效 `planned_port_links`、活动 `dtu_panels` 和未归档 `dtu_controllers`，兼容规划端点历史方向；不读取废弃 `actual_port_links`，不把规划关联描述为设备归属或实际链路。
- 保留当前设备 URL `deviceId`、顶部位置/状态筛选、REST 权威快照和 SSE 失效后重读机制；无数据库结构变化。

## 主要代码

- Backend：`PortOverviewService.navigation()` 及规划 DTU 批量聚合。
- Frontend：`PortOverviewPage.vue`、`portNavigation.ts`。
- Tests：`PortOverviewServiceTest`、`portNavigation.test.ts`、`portOverview.test.ts`。

## 验证

- `mvn -Dtest=PortOverviewServiceTest test`：7 项通过。
- `mvn test`：354 项通过。
- `npm test -- --run`：17 个测试文件、125 项通过。
- `npx vue-tsc --noEmit`：通过（由定向检查和生产构建共同执行）。
- `npm run build`：通过，保留既有 Rollup PURE 注释和大包体积警告。
- `git diff --check`：通过。

真实 PostgreSQL 查询计划与数据量、浏览器折叠/滚动/省略视觉、登录 SSE 联调，以及真实 MQTT/SNMP/规划链路变化仍需在部署环境按端口管理回归清单验收。
