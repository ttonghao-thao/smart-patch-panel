## 需求与结果

- Issue：
- 用户可见的最终行为：

## 实现范围

- 前端：
- 后端：
- 数据库：
- MQTT / 部署：

## 权限与真实操作结果

- [ ] 不涉及菜单、页面或写操作按钮
- [ ] 已验证登录、角色和前端按钮可见性
- [ ] 已验证后端 `@PreAuthorize` 或等效权限
- [ ] 已验证成功、失败、冲突及事务回滚，未用模拟成功代替真实结果

## 资料

- [ ] 已新增/更新 `docs/changes/`
- [ ] 已更新唯一负责的核心文档；操作/验收变化更新现有手册或回归，或本次无需更新
- [ ] 已更新 `docs/regression/`，或本次不是高风险/反复修改点
- [ ] 已新增 ADR 并更新决策摘要，或本次没有新长期决定
- [ ] 协议、README、`.env.example` 和发布副本已按影响同步

## 验证

- [ ] `powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/check-repository-governance.ps1`（Windows）或 `pwsh -NoProfile -File scripts/check-repository-governance.ps1`
- [ ] `python3 -m unittest discover -s cad-converter -p 'test_*.py'`
- [ ] `git diff --check`
- [ ] 后端测试（填写命令和结果）：
- [ ] 前端测试（填写命令和结果）：
- [ ] 前端构建（填写命令和结果）：
- [ ] 人工回归（填写清单和结果）：

## 风险与回滚

- 兼容性/剩余风险：
- 回滚方法：
