# DTU 批量配置广播租户显示修复

## 问题

租户ID完成选择后，表单中的 `customer_id` 实际仍存在，“发布批量配置”按钮也继续可用；但选择框在点击页面空白处失焦后，选中文字不可见。前次修复误将问题按表单值被清空处理，因此手动受控回填没有解决显示异常。

## 修改

- 租户选择恢复 Element Plus 标准 `v-model`，删除 `lastBroadcastCustomerId` 和手动 `update:model-value` 回填。
- 删除只适用于可筛选多选场景、对当前单选无效的 `reserve-keyword`。
- 为租户表单项设置固定 240px flex 宽度，选择框填满该宽度，避免内联表单中的其他参数将其压缩到只剩下拉箭头。
- 更新前端契约测试和部署环境回归清单，明确同时验证底层值、失焦后的显示文字及按钮可用状态。

## 验证边界

- 自动化验证：`npm test -- --run src/utils/deviceCatalog.test.ts`（10 项通过）、`npx vue-tsc --noEmit`、`npm test`（16 个测试文件、121 项通过）、`npm run build` 和 `git diff --check` 均通过。生产构建仅保留既有的 VueUse PURE 注释及大包体积警告。
- 部署验收：需要在真实浏览器选择一个较长 `customer_id`，点击空白处确认文字仍完整可见，再执行真实 7.15 广播确认接口与 MQTT 闭环。
