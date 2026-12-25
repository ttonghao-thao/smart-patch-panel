# 架构决策记录

- [ADR-031：确认设备身份、集中运维、DTU配置与CAD规则边界](ADR-031-confirmed-baseline-domain-and-cad-rules.md)
- [ADR-032：导入预览、报表口径与多层MQTT根路径](ADR-032-import-report-and-mqtt-root-contracts.md)
- [ADR-033：项目重新开局并合并为单一最终Schema](ADR-033-reset-to-single-final-schema.md)

当前裁决及互相替代的范围见 [DECISIONS](../DECISIONS.md)。例如 ADR-016 的联合核验部分已由 ADR-034 替代。

ADR（Architecture Decision Record）记录长期有效、会影响后续实现的决定。文件一经接受不重写历史；决定被替代时新增 ADR，并在旧 ADR 标记“已被替代”。

编号为三位递增数字，模板见 `docs/templates/adr.md`。

## 已接受

- [ADR-037 CAD 复核批量操作与分级确认](ADR-037-cad-batch-review-and-tiered-confirmation.md)
- [ADR-036 按 MQTT 协议 v3 适配平台](ADR-036-mqtt-protocol-v3.md)
- [ADR-035 楼栋 CAD 候选生命周期](ADR-035-cad-candidate-lifecycle.md)

- [ADR-001：GitHub 多人多终端协作](ADR-001-github-multi-terminal-workflow.md)
- [ADR-002：项目知识四层事实源](ADR-002-documentation-sources-of-truth.md)
- [ADR-003：DTU 来源与可编辑性](ADR-003-dtu-record-source-and-editability.md)（Superseded 部分）
- [ADR-004：MQTT 入站可靠性与身份一致性](ADR-004-mqtt-inbound-reliability-and-identity.md)
- [ADR-005：MQTT Gateway 永久装配且运行时只启用一条 Broker 配置](ADR-005-single-active-mqtt-runtime.md)
- [ADR-006：认证用户详情采用短缓存并在用户写入后主动失效](ADR-006-short-lived-auth-user-cache.md)
- [ADR-007：Compose 服务统一运行时区但协议时间戳保持 UTC](ADR-007-compose-runtime-timezone.md)
- [ADR-008：设备型号与上架设备实例分离并稳定绑定端口](ADR-008-device-model-rack-instance-boundary.md)
- [ADR-009：统一设备/端口业务身份并限定机柜规划链路](ADR-009-unified-device-port-identity-and-rack-planning.md)（Superseded 部分）
- [ADR-010：MQTT 管理 DTU/配线架设备资产](ADR-010-mqtt-managed-device-assets.md)
- [ADR-011：全新环境使用最终数据库基线](ADR-011-final-schema-baseline.md)
- [ADR-012：DTU 配线架统一型号策略与双视图设备管理](ADR-012-dtu-panel-model-policy-and-device-views.md)
- [ADR-013：MQTT状态查询闭环与实际链路协调](ADR-013-mqtt-status-query-and-actual-link-reconciliation.md)（Superseded 部分）
- [ADR-014：手动规划可选信息点与静态实际链路边界](ADR-014-manual-planning-static-actual-boundary.md)（Superseded 部分）
- [ADR-015：端口实例总览与受控 LED 操作](ADR-015-port-instance-overview-and-controlled-led.md)（Superseded 部分）
- [ADR-016：RFID + SNMP 规划链路联合核验](ADR-016-rfid-snmp-planned-link-verification.md)
- [ADR-017：设备型号与型号端口原子配置](ADR-017-device-model-port-atomic-configuration.md)
- [ADR-018：侧栏使用业务主入口并在页面内承接模块操作](ADR-018-sidebar-business-navigation-consolidation.md)
- [ADR-022：移除遗留批量运维入口并保留正式导出能力](ADR-022-remove-legacy-batch-operations.md)
- [ADR-023：7.15 广播配置按已注册租户直接发布](ADR-023-dtu-broadcast-config-tenant-scope.md)
- [ADR-024：服务中心生产指令查询与控制接口测试边界](ADR-024-service-command-query-and-test-command-boundary.md)
- [ADR-025：VCT 采用受控 CLI/SSH 厂商适配器执行](ADR-025-vct-cli-ssh-execution.md)
- [ADR-026：设备样张高度、标准化和运维配置边界](ADR-026-device-panel-sample-height-and-operator-boundary.md)
- [ADR-027：交换机配置端口与 SNMP 观测接口边界](ADR-027-switch-configured-observed-port-boundary.md)

- [ADR-029：理线架作为无端口机柜占位资产](ADR-029-cable-manager-passive-rack-asset.md)
- [ADR-030：限制兼容入口并认证实时连接](ADR-030-constrain-compatibility-and-authenticate-realtime.md)

- [ADR-034 配线架 RFID 核验与交换机端口诊断](ADR-034-panel-rfid-ledger.md)
