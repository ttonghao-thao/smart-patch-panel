# TASK_BOARD

## NOW

- CAD复核辅助已完成本地编码：匹配建议、批量分配/确认、显式层数调整和使用帮助；自动化及隔离浏览器交互验证通过，真实服务器发布仍待验收。见[变更记录](changes/2026-09-10-cad-review-assistance.md)。

- 复核第四阶段最小文档集及历史引用保护；七份核心文件已生成，等待用户确认本阶段结果。
- 已确认MinIO未接入运行调用链并清理其占位类、Compose服务、配置和部署说明；文件存储继续只使用LocalStorageService。
- 没有修改Schema、Migration或协议，也没有执行真实设备操作。

## NEXT

以下是后续工作建议顺序，尚未实施；每项先确定具体验收范围。

1. 收敛兼容入口：C03～C08及S04-01，覆盖租户/角色/凭据返回、协议台账写权限、审计来源和多SQL事务；不能只隐藏前端菜单。
2. 治理与输入契约：C01/C02协议意图及副本、C12运行迁移目录检查、C26根Topic、C27转换器CI覆盖。
3. 功能正确性：C22报表筛选/统计，C23类型可空、C25导入预览边界；结合部署方案决定具体修复。
4. 按相关回归清单验收数据库、浏览器、Broker和设备闭环。未来能力独立见[Planned](PLANNED.md)，不把历史需求自动排期。

<a id="blocked"></a>
## BLOCKED

- 业务意图待裁决：APPLY_DTU_CONFIG专用入口定位、panel_id生成方、设备全局唯一要求、用户租户授权范围、旧NMS关系保留定位、CAD单位/符号映射要求。
- 外部验收缺证据：真实PostgreSQL/Flyway、Docker整栈/备份恢复、远端浏览器与角色操作、SMTP、Broker故障恢复、DTU/配线架/OTA，以及交换机SNMP/SSH/VCT机型；自动化测试不能替代。
- 本机未发现pwsh；未运行原生PowerShell治理脚本。静态复核已确认当前协议源/发布副本差异，原脚本按此条件会失败；不能宣称治理或CI全绿。

## KNOWN ISSUES

C编号链接到[一致性报告](CODE_DOCUMENTATION_CONSISTENCY.md)，保持原审计证据；新核心描述准确不等于代码缺口已修复。旧文档中仍有过期段落，不作为当前默认入口。

| 编号 | 当前问题/处理状态 |
|---|---|
| C01/C02 | 协议副本缺APPLY命令；校验/专用入口/产品说明不一致，未修复 |
| C03 | 通用commands/run缺正式命令准备与部分租户校验，未修复 |
| C04/C05 | 通用CRUD可写协议台账及读出MQTT/SMTP凭据列，未修复 |
| C06/C07/C08 | WebSocket身份、动作角色/操作者、多SQL事务覆盖缺口，未修复 |
| S04-01 | 遗留POST /api/dtus/{id}/heartbeat直接写在线/心跳并可能告警，只要求登录；数据不是MQTT接收证据。[DtuActionController.java](../backend/src/main/java/com/smartpatch/panel/controller/DtuActionController.java)；属于C04/C07/C08同类补充，未修复 |
| C09/C10/C11 | 新DOMAIN_MODEL按实际身份范围描述；原全局唯一、panel_id生成方和广义租户授权要求仍未裁决 |
| C12/C13 | 新规则明确final-schema V1～V16；旧CONTRIBUTING/治理脚本仍指历史目录，需后续改动 |
| C14/C15/C17 | 新核心排除退役功能并标明ADR替代范围；旧README/API清单/ADR正文保留历史文字，未全量修订 |
| C16 | 旧NMS关系仍有运行分支，定位未裁决 |
| C18/C19 | 旧附件不是当前模板；新INTERFACES指定正式下载及校验契约，附件未删除 |
| C20/C21 | CAD单位确认门、项目符号映射重识别链未完整实现，要求有效性待裁决 |
| C22 | reports日期未进SQL、部分keyword无效、patch-port-usage统计范围过宽，未修复 |
| C23/C24 | SQL null与TS可选字段不完全一致，遗留视图枚举比领域更宽，未修复 |
| C25/C26/C27 | Excel预览仅进程内、多层根Topic失败、CI遗漏converter，未修复 |
| C28 | 历史工作簿不是当前承诺或排期；逐行判定留在一致性报告 |
| 构建/验收 | 前端大chunk警告仍在；现存测试结果与未验收范围见[基线验证](CURRENT_STATE.md#22-测试与验证)，本阶段未重跑业务测试 |
