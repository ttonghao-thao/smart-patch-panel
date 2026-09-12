# 项目基线重建与最小文档入口

- 日期：2026-09-09
- Issue / Pull Request：未创建
- 状态：第四阶段文档及静态验证完成；`fcbc82d`已在main，用户于2026-09-11确认第四阶段。后续复查与实施批准边界见[复查记录](2026-09-11-baseline-review-and-remediation.md)，不代表生产部署已验收。

## 背景与问题

长期开发留下多个时期的模型、接口和计划说明，旧入口要求阅读大量资料且有过期定义。用户分阶段确认了系统盘点、一致性分析和Current State，授权第四阶段从当前状态生成最小文档集。

## 最终行为

[PROJECT_CORE](../PROJECT_CORE.md)负责系统范围；[ARCHITECTURE](../ARCHITECTURE.md)负责模块及数据流；[DOMAIN_MODEL](../DOMAIN_MODEL.md)负责对象关系；[INTERFACES](../INTERFACES.md)负责协议、REST入口和导入配置；[DECISIONS](../DECISIONS.md)负责有效决定及Superseded关系；[TASK_BOARD](../TASK_BOARD.md)只保留NOW/NEXT/BLOCKED/KNOWN ISSUES。根[AGENTS](../../AGENTS.md)只作工作入口，先读两份，再选1～3份相关文档。

## 反复修改点与原因

基于已确认[CURRENT_STATE](../archive/baseline-2026-09-12/reports/CURRENT_STATE.md)分工组织，未复制旧任务历史。第四阶段源码复核另发现遗留DTU heartbeat REST动作直接写入在线/心跳及告警，补记S04-01作为C04/C07/C08同类例外；没有调用该接口，没有将它推定为最终设计。前三阶段内容保持快照语义，已确认状态由本记录说明。

## 影响范围

七份核心文档、四份重写前快照及[归档说明](../archive/README.md)、本记录。第一、二阶段审计只重定位被覆盖旧文档的证据链接，保留原行号。CURRENT_STATE、PLANNED、旧README和协议源/发布副本保持原样。

## 数据库与兼容性

没有业务源码、Schema、Migration、配置或协议修改。PROJECT_CORE保留治理脚本用于解析协议源的路径。旧资料未删除，归档副本记录原始/归档哈希和可逆链接调整；后续归档仅提出建议。

## 权限和操作结果

文档重建时未执行真实设备命令、HTTP写入或部署；随后按用户指令提交并进入main，当前状态见头部。原有权限、租户、凭据和事务缺口保留在任务板，不因文档更新而宣称修复。

## 自动测试与人工验收

- 15份交付/证据文档的795个本地链接、锚点及行号引用检查通过；核心Markdown表格列数和空白检查通过。
- INTERFACES覆盖controller目录全部46个Java处理器；TASK_BOARD仅含规定的四类条目。
- 四份归档副本哈希及逆向重建通过，与HEAD原始文件逐字节一致，行数不变。
- CURRENT_STATE、PLANNED、旧README、MQTT协议源及前端副本与重写前哈希一致。
- 治理脚本的7项必需路径存在；新PROJECT_CORE仍可解析出正确协议源。静态比较确认源/副本只差APPLY_DTU_CONFIG一行；实际final-schema的16个迁移版本无重复。
- git diff --check通过；修改范围只有Markdown及归档manifest，未触碰.zcode或用户Windows设计草稿。

业务测试未重跑，前三阶段测试及外部验收边界见CURRENT_STATE第22节。本机无pwsh，未运行原生PowerShell治理脚本；协议副本的既有APPLY_DTU_CONFIG差异仍会触发其失败条件，迁移检查仍指向历史目录。

## 风险、回滚和后续事项

第四阶段结果已获用户确认。旧文档仍有过期段落，当前入口已绕开；C01～C28与S04-01的最新分类及关闭范围见[复查清单](../archive/baseline-2026-09-12/reports/BASELINE_REVIEW_AND_REMEDIATION.md)，不能把文档补齐等同于代码修复。回退文档可依据归档manifest逆向还原四份原件；新增文档保留交付证据，不覆盖用户资料。后续业务整改需独立确定验收范围。
