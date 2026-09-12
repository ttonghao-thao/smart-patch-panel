# TASK_BOARD

## NOW

- 四阶段基线结果已确认；整改批次A、B已完成本地编码和自动化验证，待真实PostgreSQL、浏览器、Broker及远端CI验收。[实现记录](changes/2026-09-12-interface-security-and-ci-governance.md)。
- CAD匹配/批量复核及显式层数调整已实现；真实服务器SQL发布、并发与图纸效果仍待验收。[验证边界](changes/2026-09-10-cad-review-assistance.md)。
- D01～D07已确认并完成本地实现：DTU选择下发、设备/配线架身份、集中运维、旧关系清理、CAD相对定位及楼栋识别规则。待真实PostgreSQL、Broker/DTU和浏览器验收。[实现记录](changes/2026-09-12-confirmed-baseline-decisions.md)。
- D08～D10已确认并完成：Excel预览明确采用重启后重新校验；报表按当前存量/期间事件收敛；MQTT支持多层根Topic；C13～C26文档和类型契约已收尾。[ADR-032](decisions/ADR-032-import-report-and-mqtt-root-contracts.md)。

## NEXT

以下仅建议，批次范围与验收条件统一见[复查报告第4节](BASELINE_REVIEW_AND_REMEDIATION.md#4-建议实施批次与验收条件)：

1. 对A、B执行真实PostgreSQL、角色浏览器、WebSocket、Broker与远端CI验收。
2. F：经单独确认的Windows原生部署；未来范围见[Planned](PLANNED.md)。
3. 不把历史需求自动排期；新增范围先记录当前证据与业务决定。

<a id="blocked"></a>
## BLOCKED

- 外部验收缺证据：真实PostgreSQL/Flyway、Docker整栈/备份恢复、远端浏览器与角色操作、SMTP、Broker故障恢复、DTU/配线架/OTA，以及交换机SNMP/SSH/VCT机型；自动化测试不能替代。
- 本机未发现pwsh；未运行原生PowerShell治理脚本。静态比较已确认协议源与发布副本一致，但不能据此宣称PowerShell治理或远端CI全绿。

## KNOWN ISSUES

C编号保留[原审计证据](CODE_DOCUMENTATION_CONSISTENCY.md)，逐项当前判定见[复查报告第3节](BASELINE_REVIEW_AND_REMEDIATION.md#3-原审计项逐项复核)。新核心描述准确不等于代码缺口已修复。

| 编号 | 当前问题/处理状态 |
|---|---|
| C01/C02 | 已修复：协议副本一致；系统配置支持指定一台、多台或当前租户全部DTU下发，逐台命令与失败可见 |
| C03 | 已修复：通用commands/run、cancel返回410；生产控制只走正式受控入口，不再保留缺少准备步骤的旁路 |
| C04/C05 | 已修复：协议事实/任务资源为通用只读；资源按phase分组；MQTT/SMTP密码不在通用响应返回，空值或掩码更新保留原密码 |
| C06/C07/C08 | 已修复：WebSocket使用短期一次性票据；动作按角色限制并以Principal审计；工单状态与日志在同一事务，告警转工单先锁定告警行 |
| S04-01 | 已修复：遗留POST /api/dtus/{id}/heartbeat返回410，只有通过MQTT校验的上报更新设备事实 |
| C09/C10/C11 | 已修复：device_id全局唯一；配线架DTU/address变化视为新资产、U位变化保持原资产；确认集中运维且customer_id不作为用户隔离边界 |
| C12～C19 | 已修复/收尾：运行迁移入口明确；旧README已归档；API清单、ADR和二进制附件均标明历史适用范围；旧关系模型已删除 |
| C20/C21 | 已修复：明确百分比位置只用于房间/信息点相对定位；新增楼栋规则CRUD、页面维护入口和显式重新识别链 |
| C22 | 已修复：当前存量/期间事件口径明确，筛选进入SQL，导出/下钻同集合，配线架端口和端口告警范围已限定 |
| C23/C24 | 已修复：SQL可空字段显式包含null并修正消费点；退役router/server/actual/dynamic-link类型清理为当前领域或unsupported适配 |
| C25 | 已确认方案1：预览保持进程内，页面及400错误明确重启/切换实例后重新校验，已提交数据不受影响 |
| C26/C27 | 已修复：多层根Topic完整支持；CI和源码变更记录检查覆盖cad-converter |
| C28 | 历史工作簿不是当前承诺或排期；逐行判定留在一致性报告 |
| R02 | 已收尾：阶段报告保留历史取证语义，当前入口统一指向核心文档；后续不以旧行号代替内容复核 |
| 构建/验收 | Backend 451项、Frontend 142项、converter 14项及Frontend构建已通过；前端大chunk警告仍在。真实环境未验收范围见[复查验证](BASELINE_REVIEW_AND_REMEDIATION.md#8-复查与实施验证边界) |
