# 技术债与验收风险

DOC-03 基线 14a649a。P0 为发布前置，P1 为下次相关变更优先，P2 为维护改进。已修正的文档偏差见[治理报告](changes/2026-12-27-governance.md)。此处记录问题依据和关闭条件，进度归[台账](TASK_BOARD.md)。

## 已确认

| 优先级与范围 | 证据、成因和影响 | 整改与关闭判据 |
|---|---|---|
| P0 · CI-01 分支覆盖 | [工作流](../.github/workflows/ci.yml)的 push 仅含 main 和 fix/cad-recognition-audit，pull_request 面向 main。fix/spp-v3 直接推送不匹配，交付可能没有同 SHA 五项结果 | 单独决定候选分支及工作流覆盖，核对实际运行 SHA 与五项结果。不能用另一提交或仅本地结果结项 |
| P0 · AUTH-01 升级 | [V37](../backend/src/main/resources/db/final-schema/V37__account_menus.sql) 将旧 OPERATOR 转为 ADMIN，并给存量非超级账号初始全菜单。旧权限不会原样保留，直接开放可能扩权 | 按[升级步骤](DEPLOYMENT.md#schema-与-spp-运维升级)在限制访问期间逐账号复核，留存授权清单和越权拒绝结果。禁止重写已发布迁移 |
| P1 · AUTH-02 多处维护菜单 | [前端](../frontend/src/utils/menuAccess.ts)、[后端](../backend/src/main/java/com/smartpatch/panel/security/MenuAccess.java)各持有授权集合，V37 另存迁移时快照。GIS 新增侧栏入口却继承 CAD。菜单个数不能代替权限集合 | 本次三处 16 个键一致。新增入口时做集合、子路由归属、共享只读、直达和写入拒绝契约测试。历史迁移仅作升级预期 |
| P1 · DETAIL-01 同对象多入口 | 机柜、端口、楼栋和运维分别组合规划、实测、旧样本及告警；[RackLinkDetail](../frontend/src/components/rack/RackLinkDetail.vue) 对直连仍呈现不适用页签，[设备详情](../frontend/src/pages/DeviceManagePage.vue)重复位置 | 按[详情方案](详情优化任务.md)用相同对象跨页对照。先统一显示含义和条件，不移动后端判定。以权限、旧样本和直连回归关闭 |
| P2 · DTU-01 关闭功能残留 | [DtuConfigHistory](../frontend/src/pages/DtuConfigHistory.vue) 中 showRetry 无调用，按钮禁用，预览框和提交方法仍在。v3 仅广播，[服务](../backend/src/main/java/com/smartpatch/panel/service/DtuConfigTaskService.java)拒绝定向重试。维护者可能误开入口 | 单独评估清理不可达 UI，保留历史 SELECTED 读取及 409 契约。验证旧链接、尝试记录和租户重新下发。不能据前端残留恢复硬件能力 |
| P2 · DOC-03 历史重号 | [资源](TASK_BOARD.md#assets)与[现场](TASK_BOARD.md#operations)分别用 LINK-01 跟踪协同运维和 RFID 现场复验。仅按编号查找会错接验收 | 旧号附主题引用，新号分配前查现行及归档。待全部历史依赖映射后再决定是否迁号 |

## 疑似问题

| 优先级 | 判断依据与风险 | 验证再决定 |
|---|---|---|
| P1 · CAD 变更耦合 | [CadImportPage](../frontend/src/pages/CadImportPage.vue)同时组织任务、候选和发布，[CadImportService](../backend/src/main/java/com/smartpatch/panel/service/CadImportService.java)承载任务锁、读取和发布。页面选择、草稿版本与事务相互依赖，尚无证据证明发生串写 | 以两次打开、并发发布、取消后返回、旧响应晚到复核对象与版本。出现可复现冲突再划分职责，保留单次发布事务 |
| P1 · 多入口状态解释 | [SwitchPortPlan](../frontend/src/components/SwitchPortPlan.vue)、机柜链路、LinkHealth 有各自的展示分支，时间窗口和事件版本可能不同。不能仅凭文案差异认定后端重复判定 | 固定 linkId、规划版本和采样时间对照 REST 与页面。先排除历史快照及权限差异，再决定是否复用展示组件 |

## 待验证

- **P0 DEP-01 / CAD-03～05**。本地测试无法证明云端运行版本、资源配额、识别质量或回退能力。按[云端验收](DEPLOYMENT.md#云端验收)登记 SHA、镜像、Flyway、脱敏配置、同点备份恢复及真实图纸盲测。
- **P0 MQTT-V3 / DTU-02**。协议对 REGISTER 和 Panel STATUS 的 position 描述不同。按 [DTU-35](changes/2026-12-19-status-position.md) 记录同一资产的时间和来源，核对真实级联、单口读卡失败、映射下发与应用。实机未核对前不推定物理顺序。
- **P1 SPP-02 / OPS-01**。实机 SNMP、Trap、CLI、SMTP 与工单闭环需要独立证据。按[现场台账](TASK_BOARD.md#operations)记录来源、阶段、失败原因和恢复。无回包不归因线缆。
- **扩容前置**。Excel 预览和 WebSocket 票据依赖进程状态，不能据 Redis 存在宣称可任意跨实例。若启动多副本计划，先验证跨实例兑换、重启和一次性消费，另立 ADR。
